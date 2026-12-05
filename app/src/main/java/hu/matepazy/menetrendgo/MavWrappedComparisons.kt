package hu.matepazy.menetrendgo

import androidx.compose.ui.graphics.Color
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Everyday yardsticks for the Wrapped story. Each comparison is computed from the snapshot, so a data refresh keeps them true. */
internal object WrappedYardsticks {
    /** A walking lap of Lake Balaton: about 200 km at 5 km/h. */
    const val BalatonLapMinutes = 200 * 60 / 5
    /** A cheese and sour cream lángos at a lakeside stand. */
    const val LangosForints = 2_000L
    /** Hungary's population, rounded (KSH, 2026). */
    const val Population = 9_500_000
}

/** Rounds to two significant digits so the comparisons read as estimates, not measurements. */
internal fun wrappedRoughly(value: Double): String {
    if (value < 10) return wrappedNumber(value.roundToInt().coerceAtLeast(1))
    val scale = 10.0.pow(floor(log10(value)) - 1)
    return wrappedNumber((value / scale).roundToLong() * scale.roundToLong())
}

/** "Every n-th" for a share given in percent, never below 2. */
internal fun wrappedEveryNth(percent: Double) = (100 / percent.coerceIn(.01, 50.0)).roundToInt()

internal val MavWrappedSnapshot.railLateTrips get() = railTrips - railBands.first()
internal val MavWrappedSnapshot.railLatePerDay get() = railLateTrips.toDouble() / calendarDays
internal val MavWrappedSnapshot.hevLateTrips get() = hevTrips * (100 - hevRate) / 100
internal val MavWrappedSnapshot.salesMonths get() = months.size + projectedFares.size

/** One tile of the closing overview: a chapter's headline figure in that chapter's colours. */
internal data class WrappedOverviewTile(val value: String, val caption: String, val ground: Color, val ink: Color, val wide: Boolean = false)

internal val MavWrappedSnapshot.overviewPeriod get() =
    if (archive?.estimated == true || salesEstimated) "2026 · év végi becsléssel" else period

/** The finale's mosaic and its share image read the same six figures. */
internal fun MavWrappedSnapshot.overviewTiles(): List<WrappedOverviewTile> {
    fun tile(chapter: WrappedChapter, value: String, caption: String, wide: Boolean = false) =
        if (chapter == WrappedChapter.Rail) WrappedOverviewTile(value, caption, WrappedBlue, WrappedInk, wide)
        else WrappedOverviewTile(value, caption, chapter.palette.ground, chapter.palette.ink, wide)
    val sales = storyFareSales
    return listOf(
        tile(WrappedChapter.Rail, wrappedNumber(railTrips), "vonat indult, ${wrappedPercent(railRate)} pontosan", true),
        tile(WrappedChapter.DelayYears, "${wrappedNumber(observations.delayYears, 2)} év", "késés a végállomásokon"),
        tile(WrappedChapter.LineAwards, wrappedPercent(bestLine.rate), "a legpontosabb vonal: ${bestLine.code}"),
        tile(WrappedChapter.Hev, wrappedPercent(hevRate), "pontos HÉV-menet"),
        tile(WrappedChapter.Coach, "${wrappedNumber(coachTrips / 1_000_000.0, 1)} millió", "buszjárat, ${wrappedPercent(coachRate)} pontosan"),
        if (sales != null) tile(WrappedChapter.Passes,
            if (salesEstimated) "≈ ${wrappedNumber(sales.passes / 1_000_000.0, 1)} millió" else wrappedNumber(sales.passes),
            "ország- és megyebérlet fogyott", true)
        else tile(WrappedChapter.Calendar, wrappedPercent(railBestMonth.railRate), "csúcsforma a vasúton: ${railBestMonth.name}", true),
    )
}

internal object WrappedQuips {
    fun railPerDay(s: MavWrappedSnapshot) =
        "Naponta átlag ${wrappedRoughly(s.railLatePerDay)} vonat késett 5 percnél többet."

    fun overTwoHours(s: MavWrappedSnapshot) =
        "${wrappedNumber(s.railBands.last())} vonat több mint 2 órát késett. Ennyi idő alatt egy focimeccs is lemegy, szünettel együtt."

    fun balaton(s: MavWrappedSnapshot) =
        "Ennyi idő alatt kb. ${wrappedRoughly(s.observations.delayMinutes.toDouble() / WrappedYardsticks.BalatonLapMinutes)} alkalommal gyalogolhatnád körbe a Balatont."

    fun worstLine(s: MavWrappedSnapshot) =
        "A ${s.worstLine.code} vonalon nagyjából minden ${wrappedEveryNth(100 - s.worstLine.rate)}. vonat késett."

    fun worstTrain(s: MavWrappedSnapshot) = s.observations.worstTrain.let {
        if (it.punctual == 0) "${it.arrivals} érkezésből egy sem volt pontos. Ezt is tudni kell."
        else "${it.arrivals} érkezésből csak ${it.punctual} volt pontos."
    }

    fun archive(archive: WrappedArchive) =
        "Nagyjából minden ${wrappedEveryNth(archive.late15Rate)}. megállásnál belefért volna egy kávé."

    fun hev(s: MavWrappedSnapshot): String {
        val days = (s.hevLateTrips / s.railLatePerDay).coerceAtLeast(.1)
        val span = if (days < 1) "egy nap alatt" else "kb. ${wrappedRoughly(days)} nap alatt"
        return "Egész évben kb. ${wrappedRoughly(s.hevLateTrips)} késő menet. A vasút ennyit $span összehoz."
    }

    fun coachPerMinute(s: MavWrappedSnapshot) =
        "Percenként átlag ${wrappedRoughly(s.coachTrips.toDouble() / (s.calendarDays * 24 * 60))} busz indult valahonnan."

    fun coachLatePerDay(s: MavWrappedSnapshot) =
        "Ez napi átlag ${wrappedRoughly(s.coachLate20.toDouble() / s.calendarDays)} járat."

    fun passes(s: MavWrappedSnapshot, sales: WrappedFareSales) =
        "Havonta nagyjából minden ${wrappedRoughly(WrappedYardsticks.Population / (sales.passes.toDouble() / s.salesMonths))}. lakosnak volt bérlete."

    fun reservations(sales: WrappedFareSales) =
        "Minden lakosra jutna ${wrappedNumber(sales.railReservations.toDouble() / WrappedYardsticks.Population, 1)} helyjegy. Ülőhely azért nem mindig."

    fun langos(sales: WrappedFareSales) =
        "Ez kb. ${wrappedNumber(sales.dayTicketListValue.toDouble() / WrappedYardsticks.LangosForints / 1_000_000, 1)} millió sajtos-tejfölös lángos, ${wrappedNumber(WrappedYardsticks.LangosForints)} forintjával."
}
