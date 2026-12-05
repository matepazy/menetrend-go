"""Builds app/src/main/assets/offline/mav-stops.tsv, the MÁVPlusz stop index used when compacting offline
timetables: independent city feeds get "Town, " prefixes and MÁVPlusz stop IDs from it.

Reads the MÁV-family GTFS feeds (mav, volan-*) that Transitous republishes; their stops already carry
MÁVPlusz IDs (railway stations "1:…", street stops "hkir:…") and MÁVPlusz names ("Town, stop").
Stdlib only: python scripts/build_mav_stop_index.py [--cache DIR]

Output, one stop per line, sorted by ID: kind<TAB>id<TAB>name<TAB>lat<TAB>lon
kind is R for a railway station (location_type 1 in the mav feed, id "1:…" kept whole) and B for a street
stop (id stored without its "hkir:hkir_" prefix); coordinates are degrees × 1e5 as integers.
"""
import argparse, csv, io, json, re, sys, tempfile, urllib.parse, urllib.request, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CATALOG = ROOT / "app/src/main/assets/offline/hu-feeds.json"
OUTPUT = ROOT / "app/src/main/assets/offline/mav-stops.tsv"
MAV_ID = re.compile(r"^(hkir:hkir_\d+(_\d+)?|1:\d{9})$")


def feed_names():
    sources = json.loads(CATALOG.read_text(encoding="utf-8"))["sources"]
    return [s["name"] for s in sources if s["name"] == "mav" or s["name"].startswith("volan-")]


def fetch(name, cache):
    path = cache / f"hu_{name}.gtfs.zip"
    if not path.exists():
        url = "https://api.transitous.org/gtfs/" + urllib.parse.quote(f"hu_{name}.gtfs.zip")
        request = urllib.request.Request(url, headers={"User-Agent": "MenetrendGO stop index builder"})
        with urllib.request.urlopen(request, timeout=300) as response, path.open("wb") as out:
            while chunk := response.read(1 << 16):
                out.write(chunk)
    return path


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--cache", type=Path, help="keep downloaded feeds in this folder")
    args = parser.parse_args()
    cache = args.cache or Path(tempfile.mkdtemp(prefix="mav-stops-"))
    cache.mkdir(parents=True, exist_ok=True)
    stops = {}
    for name in feed_names():
        try:
            zip_path = fetch(name, cache)
        except Exception as error:  # A feed missing from Transitous is skipped, not fatal.
            print(f"skip {name}: {error}", file=sys.stderr)
            continue
        with zipfile.ZipFile(zip_path) as archive:
            rows = csv.DictReader(io.TextIOWrapper(archive.open("stops.txt"), "utf-8-sig"))
            for row in rows:
                stop_id = row["stop_id"].strip()
                if not MAV_ID.match(stop_id):
                    continue
                location_type = (row.get("location_type") or "0").strip() or "0"
                if stop_id.startswith("1:") and location_type != "1":
                    continue  # Rail platforms are reached through their station.
                kind = "R" if stop_id.startswith("1:") else "B"
                stop_name = " ".join(row["stop_name"].split())
                try:
                    lat, lon = round(float(row["stop_lat"]) * 1e5), round(float(row["stop_lon"]) * 1e5)
                except ValueError:
                    continue
                if not stop_name or not (4_500_000 <= lat <= 4_900_000 and 1_500_000 <= lon <= 2_350_000):
                    continue
                stops.setdefault(stop_id, (kind, stop_name, lat, lon))
        print(f"{name}: {len(stops)} stops so far", file=sys.stderr)
    if not stops:
        sys.exit("No stops read; the index was not written.")
    with OUTPUT.open("w", encoding="utf-8", newline="\n") as out:
        for stop_id in sorted(stops):
            kind, stop_name, lat, lon = stops[stop_id]
            out.write(f"{kind}\t{stop_id.removeprefix('hkir:hkir_')}\t{stop_name}\t{lat}\t{lon}\n")
    print(f"Wrote {len(stops)} stops to {OUTPUT.relative_to(ROOT)}", file=sys.stderr)


if __name__ == "__main__":
    main()
