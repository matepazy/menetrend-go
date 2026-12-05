package hu.matepazy.menetrendgo

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

internal const val WrappedTitle = "MÁV Wrapped 2026"
internal const val WrappedWebAddress = "menetrendgo.hu/wrapped26"
internal const val WrappedMavSource = "https://menetrendszeruseg.mavcsoport.hu"
internal const val WrappedDelaySource = "https://github.com/ferenci-tamas/vonat-keses"
internal const val WrappedArchiveSource = "https://www.train-archive.eu/providers/hu-mav"
internal const val WrappedTariffSource = "https://www.mavcsoport.hu/sites/default/files/upload/page/4985_2026_helykozi_menetdijtablazat_1._kiad_ervenyes_2026_02_01.pdf#page=3"
internal const val WrappedMinutesPerYear = 365 * 24 * 60
internal val wrappedMonths = listOf(
    "január", "február", "március", "április", "május", "június",
    "július", "augusztus", "szeptember", "október", "november", "december",
)
internal val wrappedHevLines = listOf("H5", "H6", "H7", "H8/H9")
internal val wrappedDelayBands = listOf("0–5 perc", "6–15 perc", "16–30 perc", "31–60 perc", "61–120 perc", "120 perc felett")
private val wrappedLocale = Locale.forLanguageTag("hu-HU")
private val wrappedStart = LocalDate.of(2026, 1, 1)

internal fun wrappedBannerInSeason(day: LocalDate) =
    day >= LocalDate.of(2026, 12, 1) && day < LocalDate.of(2027, 2, 1)

internal fun wrappedNumber(value: Number, decimals: Int = 0): String =
    NumberFormat.getNumberInstance(wrappedLocale).apply {
        minimumFractionDigits = decimals
        maximumFractionDigits = decimals
    }.format(value)

internal fun wrappedPercent(value: Double, decimals: Int = 2) = "${wrappedNumber(value, decimals)}%"
internal fun wrappedRate(onTime: Int, total: Int) = 100.0 * onTime / total
internal fun wrappedDate(date: LocalDate) = date.format(DateTimeFormatter.ofPattern("yyyy. MM. dd."))
internal fun wrappedBillions(forints: Long) = wrappedNumber(forints / 1_000_000_000.0, 1)
internal fun wrappedCount(count: Int, estimated: Boolean): String =
    if (estimated) "≈ ${wrappedNumber((count / 1_000.0).roundToInt() * 1_000)}" else wrappedNumber(count)

internal object WrappedTariffs {
    const val CountyDay = 999L
    const val CountryDay = 4_999L
    const val CountyPass = 9_450L
    const val ReducedCountyPass = 945L
    const val CountryPass = 18_900L
    const val ReducedCountryPass = 1_890L
}

internal data class WrappedFareSales(
    val countryPasses: Int,
    val countyPasses: Int,
    val railReservations: Int,
    val premiumReservations: Int,
    val bicycleTickets: Int,
    val bicycleReservations: Int,
    val bicyclePasses: Int,
    val countryDayTickets: Int,
    val countyDayTickets: Int,
) {
    val passes = countryPasses + countyPasses
    val dayTickets = countryDayTickets + countyDayTickets
    val dayTicketListValue = countryDayTickets * WrappedTariffs.CountryDay + countyDayTickets * WrappedTariffs.CountyDay
    val fullPassListValue = countryPasses * WrappedTariffs.CountryPass + countyPasses * WrappedTariffs.CountyPass
    val reducedPassListValue = countryPasses * WrappedTariffs.ReducedCountryPass + countyPasses * WrappedTariffs.ReducedCountyPass

    companion object {
        fun total(rows: List<WrappedFareSales>) = WrappedFareSales(
            rows.sumOf { it.countryPasses }, rows.sumOf { it.countyPasses },
            rows.sumOf { it.railReservations }, rows.sumOf { it.premiumReservations },
            rows.sumOf { it.bicycleTickets }, rows.sumOf { it.bicycleReservations },
            rows.sumOf { it.bicyclePasses }, rows.sumOf { it.countryDayTickets },
            rows.sumOf { it.countyDayTickets },
        )
    }
}

internal data class WrappedMonth(
    val month: Int,
    val railTrips: Int,
    val railDelayBands: List<Int>,
    val railLate20: Int,
    val coachRegionalTrips: Int,
    val coachRegionalOnTime: Int,
    val coachSuburbanTrips: Int,
    val coachSuburbanOnTime: Int,
    val coachLate20: Int,
    val hevTrips: Int,
    val hevRate: Double,
    val hevLineTrips: List<Int>,
    val hevLineRates: List<Double>,
    val fareSales: WrappedFareSales?,
) {
    val railRate get() = wrappedRate(railDelayBands.first(), railTrips)
    val coachTrips get() = coachRegionalTrips + coachSuburbanTrips
    val coachLateRate get() = wrappedRate(coachLate20, coachTrips)
    val name get() = wrappedMonths[month - 1]
}

internal data class WrappedLine(val code: String, val name: String, val rate: Double)

internal data class WrappedTrain(val number: Int, val name: String, val arrivals: Int, val punctual: Int) {
    val rate get() = wrappedRate(punctual, arrivals)
    val label get() = "$number $name".trim()
}

internal data class WrappedObservations(
    val observedDays: Int,
    val observedThrough: LocalDate,
    val arrivals: Int,
    val delayMinutes: Int,
    val minTrainRuns: Int,
    val bestTrain: WrappedTrain,
    val worstTrain: WrappedTrain,
) {
    val delayYears get() = delayMinutes.toDouble() / WrappedMinutesPerYear
}

internal data class WrappedArchiveMonth(
    val month: Int,
    val days: Int,
    val trains: Int,
    val stops: Int,
    val late5Rate: Double,
    val late15Rate: Double,
)

internal data class WrappedDecemberEstimate(
    val estimatedDays: Int,
    val stops: Int,
    val late5Rate: Double,
    val late15Rate: Double,
    val late15Stops: Int,
    val estimatedLate15Stops: Int,
)

internal data class WrappedArchive(
    val through: LocalDate,
    val months: List<WrappedArchiveMonth>,
    val decemberEstimate: WrappedDecemberEstimate?,
) {
    val estimated get() = decemberEstimate != null
    val period get() = when {
        estimated || months.size == 2 && months.last().days == 31 -> "2026. november–december"
        else -> "2026. november – ${wrappedDate(through)}"
    }
    val stops: Int
    val late15Stops: Int
    val late5Rate: Double
    val late15Rate: Double

    init {
        val observed = if (estimated) months.filter { it.month != 12 } else months
        stops = observed.sumOf { it.stops } + (decemberEstimate?.stops ?: 0)
        late5Rate = (observed.sumOf { it.late5Rate * it.stops } +
            (decemberEstimate?.let { it.late5Rate * it.stops } ?: 0.0)) / stops
        val estimatedLateStops = observed.sumOf { it.late15Rate * it.stops / 100 } +
            (decemberEstimate?.late15Stops ?: 0)
        late15Rate = 100.0 * estimatedLateStops / stops
        late15Stops = estimatedLateStops.roundToInt()
    }
}

internal data class WrappedFareForecastMonth(
    val countryPasses: Int,
    val countyPasses: Int,
    val countryDayTickets: Int,
    val countyDayTickets: Int,
    val railReservations: Int,
)

internal data class MavWrappedSnapshot(
    val through: LocalDate,
    val months: List<WrappedMonth>,
    val lineCount: Int,
    val bestLine: WrappedLine,
    val worstLine: WrappedLine,
    val observations: WrappedObservations,
    val archive: WrappedArchive? = null,
    val projectedFares: List<WrappedFareForecastMonth> = emptyList(),
) {
    val period get() = if (months.size == 1) "2026. január" else "2026. január–${months.last().name}"
    val calendarDays get() = ChronoUnit.DAYS.between(wrappedStart, through).toInt() + 1
    val officialReport get() = "$WrappedMavSource/riportok/2026/${through.monthValue.toString().padStart(2, '0')}"
    val railTrips = months.sumOf { it.railTrips }
    val railBands = wrappedDelayBands.indices.map { band -> months.sumOf { it.railDelayBands[band] } }
    val railRate = wrappedRate(railBands.first(), railTrips)
    val railLate20 = months.sumOf { it.railLate20 }
    val railBestMonth = months.maxBy { it.railRate }
    val railWorstMonth = months.minBy { it.railRate }
    val coachTrips = months.sumOf { it.coachTrips }
    val coachRate = wrappedRate(months.sumOf { it.coachRegionalOnTime + it.coachSuburbanOnTime }, coachTrips)
    val coachRegionalRate = wrappedRate(months.sumOf { it.coachRegionalOnTime }, months.sumOf { it.coachRegionalTrips })
    val coachSuburbanRate = wrappedRate(months.sumOf { it.coachSuburbanOnTime }, months.sumOf { it.coachSuburbanTrips })
    val coachLate20 = months.sumOf { it.coachLate20 }
    val coachWorstMonth = months.maxBy { it.coachLateRate }
    val fareSales = months.mapNotNull { it.fareSales }.takeIf { it.size == months.size }?.let { WrappedFareSales.total(it) }
    val salesEstimated = projectedFares.isNotEmpty()
    val salesPeriod get() = if (salesEstimated) "2026 · becsült éves összesítés" else period
    val storyFareSales = fareSales?.let { reported ->
        reported.copy(
            countryPasses = reported.countryPasses + projectedFares.sumOf { it.countryPasses },
            countyPasses = reported.countyPasses + projectedFares.sumOf { it.countyPasses },
            countryDayTickets = reported.countryDayTickets + projectedFares.sumOf { it.countryDayTickets },
            countyDayTickets = reported.countyDayTickets + projectedFares.sumOf { it.countyDayTickets },
            railReservations = reported.railReservations + projectedFares.sumOf { it.railReservations },
        )
    }
    val hevTrips = months.sumOf { it.hevTrips }
    val hevRate = months.sumOf { it.hevRate * it.hevTrips } / hevTrips
    val hevLines = wrappedHevLines.indices.map { line ->
        wrappedHevLines[line] to months.sumOf { it.hevLineRates[line] * it.hevLineTrips[line] } /
            months.sumOf { it.hevLineTrips[line] }
    }

    companion object {
        fun parse(source: String): MavWrappedSnapshot {
            val root = JSONObject(source)
            require(root.getInt("schemaVersion") == 1)
            val through = LocalDate.parse(root.getString("through"))
            require(through.year == 2026 && through.dayOfMonth == through.lengthOfMonth())
            val rows = root.getJSONArray("months")
            require(rows.length() == through.monthValue)
            val months = rows.objects { index, row ->
                val month = row.getInt("month")
                require(month == index + 1)
                val railTrips = row.count("railTrips", 1, 500_000)
                val bands = row.getJSONArray("railDelayBands").ints(6, 0..railTrips)
                require(bands.sum() == railTrips)
                val regionalTrips = row.count("coachRegionalTrips", 1, 5_000_000)
                val suburbanTrips = row.count("coachSuburbanTrips", 1, 5_000_000)
                val hevTrips = row.count("hevTrips", 1, 100_000)
                val hevLineTrips = row.getJSONArray("hevLineTrips").ints(4, 1..hevTrips)
                require(hevLineTrips.sum() == hevTrips)
                val hevRates = row.getJSONArray("hevLineRates")
                require(hevRates.length() == 4)
                WrappedMonth(
                    month, railTrips, bands, row.count("railLate20", 0, railTrips - bands[0]),
                    regionalTrips, row.count("coachRegionalOnTime", 0, regionalTrips), suburbanTrips,
                    row.count("coachSuburbanOnTime", 0, suburbanTrips),
                    row.count("coachLate20", 0, regionalTrips + suburbanTrips), hevTrips, row.rate("hevRate"),
                    hevLineTrips, List(4) { hevRates.getDouble(it).validRate() }, row.optJSONObject("fareSales")?.fareSales(),
                )
            }
            val lines = root.getJSONObject("lines")
            val bestLine = lines.getJSONObject("best").line()
            val worstLine = lines.getJSONObject("worst").line()
            val independent = root.getJSONObject("independent")
            val arrivals = independent.count("arrivals", 1, 5_000_000)
            val minTrainRuns = independent.count("minTrainRuns", 1, 366)
            val bestTrain = independent.getJSONObject("bestTrain").train(minTrainRuns)
            val worstTrain = independent.getJSONObject("worstTrain").train(minTrainRuns)
            val calendarDays = ChronoUnit.DAYS.between(wrappedStart, through).toInt() + 1
            val observedThrough = LocalDate.parse(independent.getString("observedThrough"))
            require(observedThrough in through.withDayOfMonth(1)..through)
            require(bestLine.rate >= worstLine.rate && bestTrain.rate >= worstTrain.rate)
            return MavWrappedSnapshot(
                through, months, lines.count("count", 2, 100), bestLine, worstLine,
                WrappedObservations(
                    independent.count("observedDays", 1, calendarDays), observedThrough, arrivals,
                    independent.count("delayMinutes", 0, Int.MAX_VALUE), minTrainRuns, bestTrain, worstTrain,
                ),
                root.optJSONObject("archive")?.archive(),
                root.optJSONArray("fareForecast")?.objects { index, row ->
                    val month = row.count("month", 11, 12)
                    require(month == through.monthValue + index + 1)
                    WrappedFareForecastMonth(
                        row.count("countryPasses", 0, 5_000_000), row.count("countyPasses", 0, 5_000_000),
                        row.count("countryDayTickets", 0, 5_000_000), row.count("countyDayTickets", 0, 5_000_000),
                        row.count("railReservations", 0, 10_000_000),
                    )
                }.orEmpty().also {
                    if (it.isNotEmpty()) require(it.size == 12 - through.monthValue && months.all { month -> month.fareSales != null })
                },
            )
        }
    }
}

private fun <T> JSONArray.objects(read: (Int, JSONObject) -> T) = List(length()) { read(it, getJSONObject(it)) }

private fun JSONArray.ints(size: Int, range: IntRange): List<Int> {
    require(length() == size)
    return List(size) { index -> getInt(index).also { require(it in range) } }
}

private fun JSONObject.count(key: String, min: Int, max: Int) =
    getInt(key).also { require(it in min..max) }

private fun Double.validRate() = also { require(it in 0.0..100.0) }
private fun JSONObject.rate(key: String) = getDouble(key).validRate()
private fun JSONObject.label(key: String, length: Int) = getString(key).also {
    require(it.length <= length && it.none(Char::isISOControl))
}
private fun JSONObject.line() = WrappedLine(label("code", 8).also { require(it.isNotBlank()) },
    label("name", 100).also { require(it.isNotBlank()) }, rate("rate"))
private fun JSONObject.train(minRuns: Int): WrappedTrain {
    val arrivals = count("arrivals", minRuns, 10_000)
    return WrappedTrain(count("number", 1, 999_999), label("name", 80), arrivals, count("punctual", 0, arrivals))
}

private fun JSONObject.fareSales() = WrappedFareSales(
    count("countryPasses", 0, 5_000_000), count("countyPasses", 0, 5_000_000),
    count("railReservations", 0, 10_000_000), count("premiumReservations", 0, 5_000_000),
    count("bicycleTickets", 0, 5_000_000), count("bicycleReservations", 0, 5_000_000),
    count("bicyclePasses", 0, 5_000_000), count("countryDayTickets", 0, 5_000_000),
    count("countyDayTickets", 0, 5_000_000),
)

private fun JSONObject.archive(): WrappedArchive {
    val through = LocalDate.parse(getString("through"))
    require(through in LocalDate.of(2026, 11, 1)..LocalDate.of(2026, 12, 31))
    val months = getJSONArray("months").objects { _, row ->
        val month = row.count("month", 11, through.monthValue)
        val maxDays = if (month == through.monthValue) through.dayOfMonth else 30
        val trains = row.count("trains", 1, 200_000)
        val late5 = row.rate("late5Rate")
        val late15 = row.rate("late15Rate")
        require(late15 <= late5)
        WrappedArchiveMonth(month, row.count("days", 1, maxDays), trains,
            row.count("stops", trains, 5_000_000), late5, late15)
    }
    require(months.isNotEmpty() && months.last().month == through.monthValue)
    require(months.zipWithNext().all { (first, next) -> first.month < next.month })
    val december = months.firstOrNull { it.month == 12 }
    val estimate = optJSONObject("decemberEstimate")?.let { estimate ->
        require(months.any { it.month == 11 })
        val observedDays = december?.days ?: 0
        val estimatedDays = estimate.count("estimatedDays", 1, 31)
        require(estimatedDays + observedDays == 31)
        val stops = estimate.count("stops", (december?.stops ?: 0) + 1, 5_000_000)
        val late5 = estimate.rate("late5Rate")
        val late15 = estimate.rate("late15Rate")
        val late15Stops = estimate.count("late15Stops", 0, stops)
        require(late15 <= late5 && kotlin.math.abs(wrappedRate(late15Stops, stops) - late15) <= .01)
        val estimatedLate15Stops = estimate.count("estimatedLate15Stops", 0, late15Stops)
        WrappedDecemberEstimate(estimatedDays, stops, late5, late15, late15Stops, estimatedLate15Stops)
    }
    return WrappedArchive(through, months, estimate)
}

private fun MavWrappedSnapshot.canReplace(other: MavWrappedSnapshot?) =
    other == null || through >= other.through &&
        (other.fareSales == null || fareSales != null) &&
        (!other.salesEstimated || salesEstimated || through.monthValue == 12) &&
        (other.archive == null || archive != null && archive.through >= other.archive.through &&
            other.archive.months.all { previous -> archive.months.any { it.month == previous.month && it.days >= previous.days } } &&
            (other.archive.decemberEstimate == null || archive.decemberEstimate != null ||
                archive.months.any { it.month == 12 && it.days == 31 }))

internal object MavWrappedStore {
    private const val Asset = "mav-wrapped-2026.json"
    private const val RemoteUrl = "https://raw.githubusercontent.com/matepazy/menetrend-go/wrapped-2026-data/app/src/main/assets/$Asset"
    private const val MaxBytes = 64 * 1024L
    private val lock = Mutex()
    private val cacheLock = Any()
    private var nextCheck = 0L
    private val client by lazy {
        OkHttpClient.Builder().addInterceptor(OfflineStatus.interceptor)
            .callTimeout(10, TimeUnit.SECONDS).build()
    }

    private fun cache(context: Context) = AtomicFile(File(context.filesDir, Asset))

    suspend fun local(context: Context): MavWrappedSnapshot? = withContext(Dispatchers.IO) {
        val bundled = runCatching {
            context.assets.open(Asset).bufferedReader().use { MavWrappedSnapshot.parse(it.readText()) }
        }.getOrNull()
        val cached = synchronized(cacheLock) {
            runCatching { MavWrappedSnapshot.parse(cache(context).readFully().decodeToString()) }.getOrNull()
        }
        if (cached != null && cached.canReplace(bundled)) cached else bundled
    }

    /** Fetch a small public snapshot. The story decides when to switch editions. */
    suspend fun refresh(context: Context, current: MavWrappedSnapshot?) = lock.withLock {
        if (OfflineStatus.forced || OfflineStatus.deviceOffline || SystemClock.elapsedRealtime() < nextCheck) return@withLock
        nextCheck = SystemClock.elapsedRealtime() + TimeUnit.MINUTES.toMillis(15)
        withContext(Dispatchers.IO) {
            try {
                val data = client.newCall(Request.Builder().url(RemoteUrl).header("Accept", "application/json").build())
                    .execute().use { response ->
                        check(response.isSuccessful)
                        val body = checkNotNull(response.body)
                        check(body.contentLength() <= MaxBytes)
                        val source = body.source()
                        check(!source.request(MaxBytes + 1))
                        source.readByteArray()
                    }
                val remote = MavWrappedSnapshot.parse(data.decodeToString())
                val cached = local(context)
                if (remote.canReplace(current) && remote.canReplace(cached) && remote != cached) {
                    synchronized(cacheLock) {
                        val file = cache(context)
                        val stream = file.startWrite()
                        try {
                            stream.write(data)
                            file.finishWrite(stream)
                        } catch (failure: Exception) {
                            file.failWrite(stream)
                            throw failure
                        }
                    }
                }
                nextCheck = SystemClock.elapsedRealtime() + TimeUnit.HOURS.toMillis(6)
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                // Keep the last valid snapshot when GitHub is unreachable or serves an invalid file.
            }
        }
    }
}

