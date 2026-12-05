package hu.matepazy.menetrendgo

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withRotation
import androidx.core.graphics.withTranslation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun WrappedSources(snapshot: MavWrappedSnapshot, chapter: WrappedChapter, onClose: () -> Unit) {
    MaterialTheme(colorScheme = LocalAppColorScheme.current ?: MaterialTheme.colorScheme) {
        WrappedSourcesSheet(snapshot, chapter, onClose)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WrappedSourcesSheet(snapshot: MavWrappedSnapshot, chapter: WrappedChapter, onClose: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AppBottomSheet(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = AppLayout.SheetPadding).padding(bottom = AppLayout.SheetPadding),
            verticalArrangement = Arrangement.spacedBy(AppLayout.ItemGap),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Adatok és források", Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Adatok és források bezárása") }
            }
            Text("A hivatalos riportok adatzárása ${wrappedDate(snapshot.through)}")
            WrappedChapterDetails(snapshot, chapter)
            if (chapter == WrappedChapter.Opening || chapter == WrappedChapter.Archive) {
                snapshot.archive?.let { archive ->
                    Text("Train Archive · megállási megfigyelések", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("A MÁV-START és a GYSEV megállásainál az utolsó közölt késést vettük figyelembe. A napi kerekített százalékokat a megállási rekordok számával súlyoztuk. Egy vonat több megállása külön számít. Az utolsó felhasznált megfigyelési nap ${wrappedDate(archive.through)}")
                    if (archive.decemberEstimate != null) {
                        Text("A jelentett novemberi és decemberi rekordokhoz ${archive.decemberEstimate.estimatedDays} decemberi nap becslése adódik hozzá. Ezekhez a novemberi hétköznapok és hétvégék átlagos napi rekord- és késésszámait használtuk.")
                    }
                    SourceButton("Train Archive · november 1.") { uriHandler.openUri("$WrappedArchiveSource/2026-11-01") }
                    if (archive.through.toString() != "2026-11-01") {
                        SourceButton("Train Archive · utolsó felhasznált nap") { uriHandler.openUri("$WrappedArchiveSource/${archive.through}") }
                    }
                }
            }
            if (snapshot.salesEstimated && (chapter == WrappedChapter.Opening || chapter.requiresSales)) {
                Text("A novemberi és decemberi becslés alapja", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Az éves összesítés a 2026-os havi riportok adatait és a hiányzó hónapok előrejelzését tartalmazza. A hiányzó hónapokra termékenként a 2025-ös azonos havi eladásokat a 2026. augusztus–októberi éves változás alapján igazítottuk.")
                SourceButton("MÁV-csoport · 2025. november") { uriHandler.openUri("$WrappedMavSource/riportok/2025/11") }
                SourceButton("MÁV-csoport · 2025. december") { uriHandler.openUri("$WrappedMavSource/riportok/2025/12") }
            }
            if (chapter.requiresSales) {
                Text("A darabszámok a MÁV-csoport havi díjtermékjelentéseiben felsorolt termékekre vonatkoznak.")
            }
            if (chapter == WrappedChapter.FareValue) {
                Text("A becslés a bruttó listaár és a darabszám szorzata. A bérleteknél két forgatókönyvet számoltunk 30 napos teljes árú, illetve 90%-os kedvezményes díjjal. A tényleges bevételhez az eladások ártípus szerinti bontása és a visszatérítések is kellenek.")
                SourceButton("MÁV helyközi menetdíjtáblázat") { uriHandler.openUri(WrappedTariffSource) }
            }
            Text("Más mérési egységek", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("A MÁV-csoport havi összesítéseiből a járatszámokat összeadtuk. A vasúti és VOLÁN-pontosságot az összes pontos és leközlekedett járat arányából, a HÉV-pontosságot a havi százalékok menetszámmal súlyozott átlagából számoltuk.")
            Text("A MÁV a vasútnál a 0–5 perces sávot tekinti pontosnak. A VOLÁN regionális és országos járatainál 10 perc a küszöb. A riport az agglomerációs járatokat külön mutatja.")
            Text("A vonaldobogó a minden havi táblában szereplő vasútvonalak havi százalékainak egyenlő súlyú átlaga.")
            SourceButton("MÁV-csoport havi riportjai") { uriHandler.openUri("$WrappedMavSource/riportok?ev=2026&nezet=havi") }
            SourceButton("A legfrissebb felhasznált riport") { uriHandler.openUri(snapshot.officialReport) }
            Text("A végállomási késések mintája", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Ferenci Tamás az Elvira megállási adatait gyűjti. A mintában csak a mért végállomási érkezések szerepelnek, vonatpótló buszok nélkül. Egy megfigyelt vonatmenet egyszer számít. A pozitív késéseket összeadtuk, 1 év = 365 nap. Ez a megfigyelt vonatok ideje, nem az utasok összes várakozása.")
            Text("A minta ${snapshot.observations.observedDays} napot és ${wrappedNumber(snapshot.observations.arrivals)} végállomási érkezést fed le. Az utolsó megfigyelt szolgálati nap ${wrappedDate(snapshot.observations.observedThrough)} A vonatdobogóban a legalább ${snapshot.observations.minTrainRuns} megfigyelt érkezéssel rendelkező vonatszámok szerepelnek. Holtversenynél a több megfigyelés, majd az alacsonyabb vonatszám dönt.")
            SourceButton("Ferenci Tamás · vonat-keses") { uriHandler.openUri(WrappedDelaySource) }
            Text("Havi adatok", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            snapshot.months.forEach { month ->
                Text("${month.name.replaceFirstChar { it.uppercase() }} · ${wrappedPercent(month.railRate)} vasút · ${wrappedPercent(month.hevRate)} HÉV · ${wrappedPercent(wrappedRate(month.coachRegionalOnTime + month.coachSuburbanOnTime, month.coachRegionalTrips + month.coachSuburbanTrips))} VOLÁN",
                    style = MaterialTheme.typography.bodyMedium)
            }
            Text("A MenetrendGO független összeállítása.", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun WrappedChapterDetails(snapshot: MavWrappedSnapshot, chapter: WrappedChapter) {
    val observations = snapshot.observations
    val sales = snapshot.storyFareSales
    val estimated = snapshot.salesEstimated
    val lines = when (chapter) {
        WrappedChapter.Rail -> listOf(
            "${wrappedNumber(snapshot.railBands.first())} vonat legfeljebb 5 perc késéssel érkezett.",
            "${wrappedNumber(snapshot.railTrips - snapshot.railBands.first())} vonat 5 percnél többet késett.",
        )
        WrappedChapter.Delays -> listOf(
            "${wrappedNumber(snapshot.railLate20)} vonat szerepel a MÁV 20+ perces késési kategóriájában.",
        )
        WrappedChapter.DelayYears -> listOf(
            "${wrappedNumber(observations.arrivals)} megfigyelt végállomási érkezés.",
            "${snapshot.calendarDays} napból ${observations.observedDays} nap szerepel a mintában.",
        )
        WrappedChapter.LineAwards -> listOf("${snapshot.lineCount} vasútvonal szerepelt minden havi riportban.")
        WrappedChapter.TrainAwards -> listOf("Legalább ${observations.minTrainRuns} megfigyelt érkezés vonatszámonként.")
        WrappedChapter.Archive -> snapshot.archive?.let {
            listOf(
                "${it.period} · ${wrappedCount(it.stops, it.estimated)} megállási rekord.",
                "Legalább 5 perc késés kb. ${wrappedPercent(it.late5Rate, 1)}, legalább 15 perc kb. ${wrappedPercent(it.late15Rate, 1)}.",
            )
        }.orEmpty()
        WrappedChapter.Coach, WrappedChapter.CoachSplit, WrappedChapter.CoachLate -> listOf(
            "${wrappedNumber(snapshot.coachTrips)} autóbuszjárat a riportokban.",
            "${wrappedPercent(snapshot.coachRegionalRate)} regionális és országos pontosság.",
            "${wrappedPercent(snapshot.coachSuburbanRate)} agglomerációs pontosság.",
            "${wrappedNumber(snapshot.coachLate20)} autóbuszjárat szerepel a 20+ perces késési kategóriában.",
        )
        WrappedChapter.Passes -> sales?.let {
            listOf("${wrappedCount(it.countryPasses, estimated)} országbérlet.",
                "${wrappedCount(it.countyPasses, estimated)} megyebérlet.")
        }.orEmpty()
        WrappedChapter.Tickets -> sales?.let {
            listOf("${wrappedCount(it.dayTickets, estimated)} Megye24 és Magyarország24 napijegy.",
                "${wrappedCount(it.railReservations, estimated)} vasúti helyjegy.")
        }.orEmpty()
        WrappedChapter.FareValue -> sales?.let {
            listOf("Megye24 · ${wrappedNumber(WrappedTariffs.CountyDay)} Ft, Magyarország24 · ${wrappedNumber(WrappedTariffs.CountryDay)} Ft.",
                "Megyebérlet · ${wrappedNumber(WrappedTariffs.CountyPass)} Ft vagy ${wrappedNumber(WrappedTariffs.ReducedCountyPass)} Ft.",
                "Országbérlet · ${wrappedNumber(WrappedTariffs.CountryPass)} Ft vagy ${wrappedNumber(WrappedTariffs.ReducedCountryPass)} Ft.",
                "A listaáras becslés a két napijegy- és a két bérlettípusra vonatkozik. A változó árú vasúti helyjegyek darabszáma a jegyek oldalán szerepel.")
        }.orEmpty()
        else -> emptyList()
    }
    if (lines.isNotEmpty()) {
        HorizontalDivider()
        lines.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
        HorizontalDivider()
    }
}

@Composable
private fun SourceButton(label: String, open: () -> Unit) {
    TextButton(onClick = open, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(label, Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, modifier = Modifier.size(18.dp))
    }
}

private data class WrappedCard(
    val heading: String,
    val hero: String,
    val facts: List<String>,
    val period: String? = null,
    val attribution: String? = null,
    val links: List<String>? = null,
)

private fun shareCard(snapshot: MavWrappedSnapshot, chapter: WrappedChapter): WrappedCard = when (chapter) {
    WrappedChapter.Rail -> WrappedCard("Magyar vasút, idén is", wrappedNumber(snapshot.railTrips), listOf(
        "vonat indult útnak", "${wrappedPercent(snapshot.railRate)} pontos", WrappedQuips.railPerDay(snapshot),
    ))
    WrappedChapter.Calendar -> WrappedCard("A vasút hangulatingadozásai",
        "${wrappedNumber(snapshot.railBestMonth.railRate - snapshot.railWorstMonth.railRate, 1)} szp.", listOf(
            "Csúcsforma · ${snapshot.railBestMonth.name} · ${wrappedPercent(snapshot.railBestMonth.railRate)}",
            "Mélypont · ${snapshot.railWorstMonth.name} · ${wrappedPercent(snapshot.railWorstMonth.railRate)}",
        ))
    WrappedChapter.Delays -> WrappedCard("Mennyi az a „kis” késés?", wrappedNumber(snapshot.railLate20), listOf(
        "vonat a 20+ perces késési kategóriában", "${wrappedNumber(snapshot.railBands[1])} vonat késett 6–15 percet.",
        WrappedQuips.overTwoHours(snapshot),
    ))
    WrappedChapter.DelayYears -> WrappedCard("A csatlakozás már elment", "${wrappedNumber(snapshot.observations.delayYears, 2)} év",
        listOf("késés gyűlt össze a mért végállomásokon", "${wrappedNumber(snapshot.observations.delayMinutes)} perc · ${snapshot.observations.observedDays} nap",
            WrappedQuips.balaton(snapshot)))
    WrappedChapter.LineAwards -> WrappedCard("Vonalak: a dobogó két vége", wrappedPercent(snapshot.bestLine.rate), listOf(
        "A dobogó teteje · ${snapshot.bestLine.code} · ${snapshot.bestLine.name}",
        "A dobogó alja · ${snapshot.worstLine.code} · ${wrappedPercent(snapshot.worstLine.rate)}",
        WrappedQuips.worstLine(snapshot),
        "${snapshot.lineCount} összevethető vonal havi átlaga",
    ))
    WrappedChapter.TrainAwards -> WrappedCard("Éltanuló és évismétlő", wrappedPercent(snapshot.observations.bestTrain.rate, 1),
        listOf("Az év éltanulója · ${snapshot.observations.bestTrain.label}",
            "Az év évismétlője · ${snapshot.observations.worstTrain.label} · ${wrappedPercent(snapshot.observations.worstTrain.rate, 1)}",
            WrappedQuips.worstTrain(snapshot)))
    WrappedChapter.Archive -> checkNotNull(snapshot.archive).let { archive ->
        WrappedCard("Legalább 15 perc késés", "≈ ${wrappedPercent(archive.late15Rate, 1)}",
            listOf("${wrappedCount(archive.stops, archive.estimated)} vasúti megállási rekord", WrappedQuips.archive(archive)),
            if (archive.estimated) "${archive.period} · becslés" else archive.period,
            if (archive.estimated) "Train Archive · MenetrendGO-becslés" else "Train Archive",
            listOf("$WrappedArchiveSource/${archive.through}"))
    }
    WrappedChapter.Hev -> WrappedCard("HÉV, a csendes győztes", wrappedPercent(snapshot.hevRate),
        listOf("pontos menet", "${wrappedNumber(snapshot.hevTrips)} HÉV-menet a havi riportokban", WrappedQuips.hev(snapshot)))
    WrappedChapter.Coach -> WrappedCard("VOLÁN", "${wrappedNumber(snapshot.coachTrips / 1_000_000.0, 1)} millió",
        listOf("buszjárat", "${wrappedPercent(snapshot.coachRate)} pontos", WrappedQuips.coachPerMinute(snapshot)))
    WrappedChapter.CoachSplit -> WrappedCard("Vidéken busz, Pest körül dugó", wrappedPercent(snapshot.coachRegionalRate), listOf(
        "pontos regionális és országos járat",
        "${wrappedPercent(snapshot.coachSuburbanRate)} pontos agglomerációs járat",
    ))
    WrappedChapter.CoachLate -> WrappedCard("A VOLÁN hosszú késései", wrappedNumber(snapshot.coachLate20), listOf(
        "buszjárat késett 20 percnél többet", WrappedQuips.coachLatePerDay(snapshot),
        "A leghúzósabb hónap · ${snapshot.coachWorstMonth.name} · ${wrappedPercent(snapshot.coachWorstMonth.coachLateRate)}",
    ))
    WrappedChapter.Passes -> checkNotNull(snapshot.storyFareSales).let { sales ->
        WrappedCard("Ország- és megyebérlet", wrappedCount(sales.passes, snapshot.salesEstimated), listOf(
            "${wrappedCount(sales.countryPasses, snapshot.salesEstimated)} országbérlet",
            "${wrappedCount(sales.countyPasses, snapshot.salesEstimated)} megyebérlet",
            WrappedQuips.passes(snapshot, sales),
        ))
    }
    WrappedChapter.Tickets -> checkNotNull(snapshot.storyFareSales).let { sales ->
        WrappedCard("Ülőhelyvadászat, hivatalosan", wrappedCount(sales.railReservations, snapshot.salesEstimated), listOf(
            "vasúti helyjegy", WrappedQuips.reservations(sales),
            "${wrappedCount(sales.countyDayTickets, snapshot.salesEstimated)} Megye24 napijegy",
            "${wrappedCount(sales.countryDayTickets, snapshot.salesEstimated)} Magyarország24 napijegy",
        ))
    }
    WrappedChapter.FareValue -> checkNotNull(snapshot.storyFareSales).let { sales ->
        WrappedCard("És ez mennyi forintban?", "${wrappedBillions(sales.dayTicketListValue)} Mrd Ft", listOf(
            "a kétféle napijegy listaáras értéke", WrappedQuips.langos(sales),
            "Bérletek kedvezményesen · ${wrappedBillions(sales.reducedPassListValue)} Mrd Ft",
            "Bérletek teljes áron · ${wrappedBillions(sales.fullPassListValue)} Mrd Ft",
        ))
    }
    else -> WrappedCard("Végállomás, átszállás nincs", "2026", listOf(
        "Pontos járatok aránya:",
        "Vasút   ${wrappedPercent(snapshot.railRate)}",
        "HÉV     ${wrappedPercent(snapshot.hevRate)}",
        "VOLÁN   ${wrappedPercent(snapshot.coachRate)}",
    ))
}

internal suspend fun shareWrappedImage(context: Context, snapshot: MavWrappedSnapshot, chapter: WrappedChapter) {
    val chapterCard = shareCard(snapshot, chapter)
    val card = if (chapter.requiresSales) {
        val links = buildList {
            add(snapshot.officialReport)
            if (snapshot.salesEstimated) {
                add("$WrappedMavSource/riportok/2025/11")
                add("$WrappedMavSource/riportok/2025/12")
            }
            if (chapter == WrappedChapter.FareValue) add(WrappedTariffSource)
        }
        chapterCard.copy(period = snapshot.salesPeriod, links = links,
            attribution = if (snapshot.salesEstimated) "MÁV-csoport · MenetrendGO-becslés" else "MÁV-csoport")
    } else chapterCard
    val uri = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "wrapped")
        check(folder.isDirectory || folder.mkdirs())
        val file = File(folder, "mav-wrapped-2026-${chapter.name.lowercase()}.png")
        val paint = wrappedShareImage(context, card, snapshot, chapter)
        try {
            file.outputStream().use { check(paint.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            paint.recycle()
        }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
    val message = buildString {
        appendLine("$WrappedTitle · ${card.period ?: snapshot.period}")
        appendLine(card.heading)
        appendLine(card.hero)
        card.facts.forEach { appendLine(it) }
        val links = card.links ?: listOf(snapshot.officialReport,
            if (chapter == WrappedChapter.FareValue) WrappedTariffSource else WrappedDelaySource)
        append(links.joinToString("\n"))
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, message)
        clipData = ClipData.newUri(context.contentResolver, "MÁV Wrapped 2026", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "MÁV Wrapped megosztása"))
}

private fun wrappedShareImage(context: Context, card: WrappedCard, snapshot: MavWrappedSnapshot, chapter: WrappedChapter): Bitmap {
    val bitmap = createBitmap(1080, 1350)
    val canvas = AndroidCanvas(bitmap)
    val palette = chapter.palette
    val ink = palette.ink.toArgb()
    val accent = palette.accent.toArgb()
    val bold = Typeface.create("sans-serif", Typeface.BOLD)
    val regular = Typeface.create("sans-serif", Typeface.NORMAL)
    val display = ResourcesCompat.getFont(context, R.font.wrapped_display) ?: bold
    val rail = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; strokeWidth = 37f }
    canvas.drawColor(palette.ground.toArgb())
    canvas.drawLine(-20f, 1196f, 1120f, 1004f, rail)
    canvas.drawLine(-20f, 1262f, 1120f, 1070f, rail.apply { alpha = 82; strokeWidth = 3f })
    val coach = chapter in listOf(WrappedChapter.Coach, WrappedChapter.CoachSplit, WrappedChapter.CoachLate)
    val vehicle = BitmapFactory.decodeResource(context.resources, if (coach) R.drawable.footer_inovell else R.drawable.footer_flirt)
    canvas.withRotation(-9.57f, 396f, 1127f) {
        val target = if (coach) RectF(242f, 954f, 815f, 1119f) else RectF(-45f, 1040f, 910f, 1119f)
        drawBitmap(vehicle, null, target, Paint(Paint.FILTER_BITMAP_FLAG))
    }
    vehicle.recycle()

    fun write(text: String, y: Float, size: Float, type: Typeface, color: Int = ink, draw: Boolean = true): Float {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            typeface = type
            this.color = color
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, 920)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
        if (draw) canvas.withTranslation(76f, y) { layout.draw(this) }
        return y + layout.height
    }

    write("MenetrendGO", 72f, 33f, bold)
    write(WrappedTitle, 123f, 72f, bold)
    write(card.period ?: snapshot.period, 214f, 31f, bold)
    val titleEnd = write(card.heading, 306f, 54f, bold)
    val heroPaint = TextPaint().apply { textSize = 258f; typeface = display }
    val heroSize = (258f * 886f / heroPaint.measureText(card.hero)).coerceAtMost(258f)
    val factsTop = write(card.hero, titleEnd + 16f, heroSize, display, accent) + 35f
    // Longer punchlines shrink rather than run into the vehicle artwork.
    val factSize = (34 downTo 24).firstOrNull { size ->
        card.facts.fold(factsTop) { y, fact -> write(fact, y, size.toFloat(), regular, draw = false) + 13f } <= 985f
    }?.toFloat() ?: 24f
    var y = factsTop
    for (fact in card.facts) y = write(fact, y, factSize, regular) + 13f
    write(card.attribution ?: "MÁV-csoport · Ferenci Tamás / vonat-keses", 1270f, 24f, bold)
    write("Független összeállítás", 1304f, 23f, regular)
    return bitmap
}

