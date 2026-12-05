"""Generate the Android MÁV Wrapped snapshot from the original reports and observations.

Install pyarrow and beautifulsoup4. Run this script without arguments to refresh
from the published sources (tzdata is needed if the host lacks IANA time zones).
For a reproducible offline replay, pass --offline --through 10 --as-of 2026-12-05.
"""
import argparse
import calendar
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from datetime import date, datetime, timedelta
from fractions import Fraction
import hashlib
import json
from pathlib import Path
import re
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from zoneinfo import ZoneInfo

from bs4 import BeautifulSoup
import pyarrow.compute as pc
from pyarrow import feather


ROOT = Path(__file__).resolve().parents[1]
ASSET = ROOT / "app/src/main/assets/mav-wrapped-2026.json"
REPORTS = "https://menetrendszeruseg.mavcsoport.hu/riportok"
ARCHIVE = "https://www.train-archive.eu/providers/hu-mav"
INDEPENDENT_REPO = "https://github.com/ferenci-tamas/vonat-keses"
INDEPENDENT_FILES = "https://raw.githubusercontent.com/ferenci-tamas/vonat-keses/main/data"
YEAR = 2026
MIN_TRAIN_RUNS = 50
COUNT = r"([0-9][0-9 ]*)"
PERCENT = r"([0-9]+,[0-9]+)%"
DELAY_BANDS = ("0–5 perc", "6–15 perc", "16–30 perc", "31–60 perc", "61–120 perc", "120 perc felett")
HEV_LINES = ("H5", "H6", "H7", "H8/H9")
RAW_COLUMNS = ("Datum", "Vonat", "VonatSzam", "VonatNev", "VonatNem", "Tipus", "KumKeses")
FARE_PRODUCTS = {
    "Országbérlet": "countryPasses",
    "Megyebérlet": "countyPasses",
    "Vasúti helyjegy": "railReservations",
    "IC Prémium helyjegy": "premiumReservations",
    "Kerékpár viszonylati jegy": "bicycleTickets",
    "Kerékpárhelyjegy": "bicycleReservations",
    "Kerékpárbérlet": "bicyclePasses",
    "Magyarország24": "countryDayTickets",
    "Megye24": "countyDayTickets",
}
FORECAST_PRODUCTS = ("countryPasses", "countyPasses", "railReservations", "countryDayTickets", "countyDayTickets")
SALES_BASELINE = (8, 9, 10)


def text(tag):
    return " ".join(tag.get_text(" ", strip=True).split())


def number(value):
    return int(value.replace(" ", ""))


def percent(value):
    return float(value.removesuffix("%").replace(",", "."))


def download(url, path):
    with urlopen(Request(url, headers={"User-Agent": "MenetrendGO Wrapped data builder"}), timeout=65) as response:
        payload = response.read()
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_suffix(path.suffix + ".part")
    temporary.write_bytes(payload)
    temporary.replace(path)


def source(cache, filename, url, offline, refresh=False):
    path = cache / filename
    if not offline and (refresh or not path.is_file()):
        download(url, path)
    return path


def require(condition, message):
    if not condition:
        raise ValueError(message)


def table(document, caption):
    candidate = next((tag for tag in document.find_all("caption") if text(tag).startswith(caption)), None)
    if candidate is None:
        raise ValueError(f"Missing table: {caption}")
    return [[text(cell) for cell in row.select("td, th")] for row in candidate.parent.select("tbody tr")]


def section(document, label):
    heading = next((item for item in document.find_all("h3") if text(item) == label), None)
    if heading is None:
        raise ValueError(f"Missing report section: {label}")
    return text(heading.parent.parent)


def fare_sales(document):
    heading = next((item for item in document.find_all("h2") if text(item) == "Díjtermékek"), None)
    if heading is None:
        raise ValueError("Missing Díjtermékek section.")
    cards = {}
    for item in heading.parent.select("li"):
        match = re.fullmatch(rf"(.+?) {COUNT} db", text(item))
        if match and match[1] in FARE_PRODUCTS:
            key = FARE_PRODUCTS[match[1]]
            require(key not in cards, f"Duplicate fare product: {match[1]}")
            cards[key] = number(match[2])
    require(set(cards) == set(FARE_PRODUCTS.values()), "Missing fare product counts.")
    trend = table(document, "Díjtermékek értékesítése")[-1]
    cross_checks = ("countryPasses", "countyPasses", "railReservations")
    require([cards[key] for key in cross_checks] == [number(value) for value in trend[1:]],
            "Fare product counts disagree with the monthly trend.")
    return cards


def forecast_sales(confirmed, cache, offline):
    remaining = [month for month in (11, 12) if month > len(confirmed)]
    if not remaining or len(confirmed) < SALES_BASELINE[-1]:
        return []
    historical = {}
    for month in (*SALES_BASELINE, *remaining):
        path = source(cache, f"2025-{month:02d}.html", f"{REPORTS}/2025/{month:02d}", offline)
        historical[month] = fare_sales(BeautifulSoup(path.read_bytes(), "html.parser"))
    factors = {}
    for key in FORECAST_PRODUCTS:
        recent = sum(confirmed[month - 1]["fareSales"][key] for month in SALES_BASELINE)
        prior = sum(historical[month][key] for month in SALES_BASELINE)
        require(prior > 0, f"Missing historical sales baseline for {key}.")
        factors[key] = Fraction(recent, prior)
    return [{"month": month, **{key: round(historical[month][key] * factors[key]) for key in FORECAST_PRODUCTS}}
            for month in remaining]


@dataclass(frozen=True)
class ArchiveDay:
    day: date
    trains: int
    stops: int
    late5: int
    late15: int


def read_archive_day(day, cache, offline):
    url = f"{ARCHIVE}/{day}"
    filename = f"archive-{day}.html"
    if offline and not (cache / filename).is_file():
        return None
    try:
        path = source(cache, filename, url, offline)
    except HTTPError as error:
        if error.code == 404:
            return None
        raise
    document = BeautifulSoup(path.read_bytes(), "html.parser")
    canonical = document.select_one('link[rel="canonical"]')
    require(canonical and canonical.get("href") == url, f"{day}: unexpected archive page.")
    heading = next((item for item in document.find_all("h2") if text(item) == "How late the trains were"), None)
    if heading is None:
        return None
    summary = heading.find_next("dl")
    require(summary is not None, f"{day}: missing archive summary.")
    fields = {text(term): text(term.find_next_sibling("dd")) for term in summary.find_all("dt")
              if term.find_next_sibling("dd")}
    notes = next((text(item) for item in document.find_all("p") if text(item).startswith("Recorded from ")), "")
    stops = re.search(r"at each of the ([0-9,]+) stops", notes)
    require(stops is not None and "Trains" in fields and "5 min late or more" in fields and "15 min late or more" in fields,
            f"{day}: incomplete archive summary.")
    if not notes.startswith("Recorded from 00:00 to 23:59."):
        return None
    train_count = int(fields["Trains"].replace(",", ""))
    stop_count = int(stops[1].replace(",", ""))
    late5 = int(groups(r"^([0-9]+)% of stops$", fields["5 min late or more"])[0])
    late15 = int(groups(r"^([0-9]+)% of stops$", fields["15 min late or more"])[0])
    require(0 < train_count <= stop_count and 0 <= late15 <= late5 <= 100, f"{day}: invalid archive summary.")
    return ArchiveDay(day, train_count, stop_count, late5, late15)


def archive_totals(rows):
    return {
        "days": len(rows),
        "trains": sum(row.trains for row in rows),
        "stops": sum(row.stops for row in rows),
        # Retain exact arithmetic on the rounded percentages printed on the HTML pages.
        "late5": sum(row.stops * row.late5 for row in rows),
        "late15": sum(row.stops * row.late15 for row in rows),
    }


def archive_december_forecast(november, december):
    measured = {row.day for row in december}
    missing = [date(YEAR, 12, day) for day in range(1, 32) if date(YEAR, 12, day) not in measured]
    if not missing:
        return None
    weekend = lambda day: day.weekday() >= 5
    historical = {kind: archive_totals([row for row in november if weekend(row.day) == kind])
                  for kind in (False, True)}
    if min(bucket["days"] for bucket in historical.values()) < 2:
        return None
    totals = archive_totals(december)
    observed_late15 = totals["late15"]
    for kind, bucket in historical.items():
        unmeasured = sum(weekend(day) == kind for day in missing)
        for key in ("stops", "late5", "late15"):
            totals[key] += unmeasured * Fraction(bucket[key], bucket["days"])
    return {
        "estimatedDays": len(missing),
        "stops": round(totals["stops"]),
        "late5Rate": round(float(totals["late5"] / totals["stops"]), 2),
        "late15Rate": round(float(totals["late15"] / totals["stops"]), 2),
        "late15Stops": round(Fraction(totals["late15"], 100)),
        "estimatedLate15Stops": round(Fraction(totals["late15"] - observed_late15, 100)),
    }


def late_year_archive(as_of, cache, offline):
    start = date(YEAR, 11, 1)
    end = min(as_of - timedelta(days=1), date(YEAR, 12, 31))
    days = [start + timedelta(days=index) for index in range((end - start).days + 1)]
    with ThreadPoolExecutor(max_workers=3) as executor:
        observed = [row for row in executor.map(lambda day: read_archive_day(day, cache, offline), days) if row]
    if not observed:
        return None
    monthly = {month: [row for row in observed if row.day.month == month] for month in (11, 12)}
    summaries = []
    for month, rows in monthly.items():
        if not rows:
            continue
        totals = archive_totals(rows)
        summaries.append({
            "month": month,
            "days": totals["days"],
            "trains": totals["trains"],
            "stops": totals["stops"],
            "late5Rate": round(totals["late5"] / totals["stops"], 2),
            "late15Rate": round(totals["late15"] / totals["stops"], 2),
        })
    return {
        "through": observed[-1].day.isoformat(),
        "months": summaries,
        "decemberEstimate": archive_december_forecast(monthly[11], monthly[12]),
    }


def groups(pattern, block):
    match = re.search(pattern, block)
    if match is None:
        raise ValueError(f"No match for {pattern} in {block}")
    return match.groups()


def latest_month(cache, offline):
    path = source(cache, "reports.html", f"{REPORTS}?ev={YEAR}&nezet=havi", offline, refresh=True)
    index = BeautifulSoup(path.read_bytes(), "html.parser")
    months = {int(match[1]) for link in index.select("a[href]")
              if (match := re.fullmatch(rf"/riportok/{YEAR}/(0[1-9]|1[0-2])", link["href"]))}
    require(months and months == set(range(1, max(months) + 1)), "Reports must cover consecutive months.")
    latest = max(months)
    # The archive listing can lag behind a published monthly detail page.
    while not offline and latest < 12:
        following = latest + 1
        try:
            path = source(cache, f"{YEAR}-{following:02d}.html",
                          f"{REPORTS}/{YEAR}/{following:02d}", offline, refresh=True)
        except HTTPError as error:
            if error.code == 404:
                break
            raise
        document = BeautifulSoup(path.read_bytes(), "html.parser")
        canonical = document.select_one('link[rel="canonical"]')
        require(canonical and canonical.get("href") == f"{REPORTS}/{YEAR}/{following:02d}",
                f"The report for month {following} did not have its expected canonical URL.")
        latest = following
    return latest


def read_report(month, cache, offline):
    suffix = f"{YEAR}/{month:02d}"
    path = source(cache, f"{YEAR}-{month:02d}.html", f"{REPORTS}/{suffix}", offline, refresh=True)
    document = BeautifulSoup(path.read_bytes(), "html.parser")
    bands = table(document, "Késési megoszlás")
    require(tuple(label for label, _, _ in bands) == DELAY_BANDS, f"{suffix}: delay bands changed.")
    distribution = [number(count) for _, count, _ in bands]
    (rail_total,) = groups(rf"Leközlekedett vonat {COUNT} db", section(document, "Leközlekedett vonat"))
    rail_total = number(rail_total)
    require(sum(distribution) == rail_total, f"{suffix}: delay counts and train count disagree.")
    (rail_late,) = groups(rf"20\+ percet késett vonat {COUNT} db", section(document, "20+ percet késett vonat"))
    lines = {}
    for label, rate in table(document, "Vonalankénti pontosság"):
        code, separator, name = label.partition(": ")
        if separator:
            lines[code] = {"name": name, "rate": percent(rate)}

    coach = section(document, "Autóbuszos közlekedés")
    coach_rate, coach_total = groups(rf"Pontos járatok aránya {PERCENT} {COUNT}", coach)
    _, coach_regional_total, coach_regional_on = groups(
        rf"Regionális \+ országos \(10 percen belül\) {PERCENT} {COUNT} ?db járat [·-] {COUNT} ?db pontos", coach
    )
    _, coach_suburban_total, coach_suburban_on = groups(
        rf"Agglomerációs pontosság {PERCENT} {COUNT} ?db járat [·-] {COUNT} ?db pontos", coach
    )
    (_, coach_late) = groups(rf"20\+ perc késés aránya {PERCENT} {COUNT} ?db járat", coach)
    coach_total, coach_regional_total, coach_regional_on, coach_suburban_total, coach_suburban_on = map(
        number, (coach_total, coach_regional_total, coach_regional_on, coach_suburban_total, coach_suburban_on)
    )
    require(coach_regional_total + coach_suburban_total == coach_total, f"{suffix}: coach counts disagree.")
    require(abs((coach_regional_on + coach_suburban_on) * 100 / coach_total - percent(coach_rate)) < 0.02,
            f"{suffix}: coach punctuality does not agree with the reported counts.")

    hev = section(document, "HÉV közlekedés")
    (hev_rate,) = groups(rf"Pontos menetek aránya {PERCENT}", hev)
    hev_line_trips = [number(groups(rf"{line} menetszám {COUNT} db", hev)[0]) for line in HEV_LINES]
    reported_hev_total = re.search(rf"Pontos menetek aránya {PERCENT} {COUNT} ?db", hev)
    if reported_hev_total:
        require(number(reported_hev_total[2]) == sum(hev_line_trips), f"{suffix}: HÉV counts disagree.")
    hev_trend = table(document, "Menetrendszerűség trend – HÉV")
    require(hev_trend[-1][0].startswith(f"{YEAR} ") and percent(hev_trend[-1][1]) == percent(hev_rate),
            f"{suffix}: HÉV trend does not match the report.")
    return {
        "month": month,
        "railTrips": rail_total,
        "railDelayBands": distribution,
        "railLate20": number(rail_late),
        "coachRegionalTrips": coach_regional_total,
        "coachRegionalOnTime": coach_regional_on,
        "coachSuburbanTrips": coach_suburban_total,
        "coachSuburbanOnTime": coach_suburban_on,
        "coachLate20": number(coach_late),
        "hevTrips": sum(hev_line_trips),
        "hevRate": percent(hev_rate),
        "hevLineTrips": hev_line_trips,
        "hevLineRates": [percent(rate) for rate in hev_trend[-1][2:]],
        "fareSales": fare_sales(document),
    }, lines


def railway_awards(monthly_lines):
    comparable = set.intersection(*(set(lines) for lines in monthly_lines))
    require(len(comparable) >= 2, "Too few lines with a value in every published report.")
    ranked = sorted(
        ({"code": code, "name": monthly_lines[-1][code]["name"],
          "rate": round(sum(lines[code]["rate"] for lines in monthly_lines) / len(monthly_lines), 2)}
         for code in comparable),
        key=lambda line: (-line["rate"], line["code"]),
    )
    return {"count": len(ranked), "best": ranked[0], "worst": min(ranked, key=lambda line: (line["rate"], line["code"]))}


def independent_data(through, cache, offline):
    arrivals = delay_minutes = 0
    days = set()
    fingerprints = []
    train_runs = defaultdict(Counter)
    train_names = defaultdict(Counter)
    for month in range(1, through + 1):
        key = f"{YEAR}{month:02d}"
        path = source(cache, f"{key}.feather", f"{INDEPENDENT_FILES}/RawData{key}.feather",
                      offline, refresh=(month == through))
        hasher = hashlib.sha256()
        with path.open("rb") as file:
            for chunk in iter(lambda: file.read(2**20), b""):
                hasher.update(chunk)
        fingerprints.append({"month": month, "sha256": hasher.hexdigest()})
        data = feather.read_table(path, columns=RAW_COLUMNS)
        observations = data.filter(pc.and_(
            pc.equal(pc.cast(data["Tipus"], "string"), "VegAllomas"),
            pc.and_(pc.is_finite(data["KumKeses"]), pc.not_equal(pc.cast(data["VonatNem"], "string"), "Vonatpótló autóbusz")),
        ))
        seen = set()
        for row in observations.to_pylist():
            day, run, delay = row["Datum"], row["Vonat"], row["KumKeses"]
            require(day.year == YEAR and day.month == month, f"{key}: observation outside the service month.")
            require((day, run) not in seen and delay == int(delay) and abs(delay) <= 720,
                    f"{key}: duplicate terminal or invalid delay for {day} / {run}.")
            seen.add((day, run))
            days.add(day)
            arrivals += 1
            delay_minutes += max(0, int(delay))
            train_number = row["VonatSzam"]
            if train_number is None or not train_number > 0:
                continue
            train_number = int(train_number)
            train_runs[train_number]["arrivals"] += 1
            train_runs[train_number]["punctual"] += delay <= 5
            name = re.sub(r"^\d+\s*", "", (row["VonatNev"] or "").split(" (")[0]).strip()
            if name:
                train_names[train_number][name] += 1
    require({day.month for day in days} == set(range(1, through + 1)),
            "The independent sample must contain observations in every published month.")
    eligible = [train for train, stats in train_runs.items() if stats["arrivals"] >= MIN_TRAIN_RUNS]
    require(len(eligible) >= 2, "Too few eligible trains for the awards.")

    def rate(train):
        return Fraction(train_runs[train]["punctual"], train_runs[train]["arrivals"])

    def award(train):
        labels = train_names[train]
        return {
            "number": train,
            "name": min(labels, key=lambda name: (-labels[name], name)) if labels else "",
            **train_runs[train],
        }

    return {
        "observedDays": len(days),
        "observedThrough": max(days).isoformat(),
        "arrivals": arrivals,
        "delayMinutes": delay_minutes,
        "minTrainRuns": MIN_TRAIN_RUNS,
        "bestTrain": award(min(eligible, key=lambda train: (-rate(train), -train_runs[train]["arrivals"], train))),
        "worstTrain": award(min(eligible, key=lambda train: (rate(train), -train_runs[train]["arrivals"], train))),
        "files": fingerprints,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--through", type=int, choices=range(1, 13), help="last confirmed 2026 report month")
    parser.add_argument("--cache", type=Path, default=ROOT / ".gradle/wrapped-source")
    parser.add_argument("--offline", action="store_true", help="read source files from the cache")
    parser.add_argument("--output", type=Path, default=ASSET)
    parser.add_argument("--as-of", type=date.fromisoformat, help="Budapest date; archive pages are read through the previous day")
    parser.add_argument("--previous", type=Path, help="reuse official inputs from a snapshot when the report cutoff is unchanged")
    parser.add_argument("--if-newer-than", type=date.fromisoformat, help="skip generation if the report cutoff has not advanced")
    args = parser.parse_args()
    through = args.through or latest_month(args.cache, args.offline)
    cutoff = date(YEAR, through, calendar.monthrange(YEAR, through)[1])
    if args.if_newer_than and cutoff <= args.if_newer_than:
        print(f"No new report after {args.if_newer_than}.")
        return
    previous = json.loads(args.previous.read_text(encoding="utf-8")) if args.previous else {}
    require(cutoff.isoformat() >= previous.get("through", ""), "Official report cutoff moved backwards.")
    if previous.get("through") == cutoff.isoformat() and all("fareSales" in month for month in previous["months"]):
        snapshot = {key: previous[key] for key in ("schemaVersion", "through", "months", "lines", "independent")}
    else:
        official, lines = zip(*(read_report(month, args.cache, args.offline) for month in range(1, through + 1)))
        snapshot = {
            "schemaVersion": 1,
            "through": cutoff.isoformat(),
            "months": official,
            "lines": railway_awards(lines),
            "independent": independent_data(through, args.cache, args.offline),
        }
    as_of = args.as_of or datetime.now(ZoneInfo("Europe/Budapest")).date()
    archive = late_year_archive(as_of, args.cache, args.offline)
    previous_archive = previous.get("archive")
    if previous_archive:
        new_coverage = {row["month"]: row["days"] for row in archive["months"]} if archive else {}
        require(archive and archive["through"] >= previous_archive["through"] and
                all(new_coverage.get(row["month"], 0) >= row["days"] for row in previous_archive["months"]),
                "Archive coverage moved backwards.")
    if archive:
        snapshot["archive"] = archive
    snapshot["fareForecast"] = forecast_sales(snapshot["months"], args.cache, args.offline)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    temporary = args.output.with_suffix(args.output.suffix + ".part")
    with temporary.open("w", encoding="utf-8", newline="\n") as file:
        json.dump(snapshot, file, ensure_ascii=False, indent=2)
        file.write("\n")
    temporary.replace(args.output)
    print(f"{args.output} | reports through {snapshot['through']} | archive through {archive['through'] if archive else 'unavailable'}")


if __name__ == "__main__":
    main()

