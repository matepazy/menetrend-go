package hu.matepazy.menetrendgo

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path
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
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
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
            if (archive.estimated) "${archive.period} · becslés" else archive.period)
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
    else -> WrappedCard("Végállomás, átszállás nincs", "2026",
        snapshot.overviewTiles().map { "${it.value} ${it.caption}" }, snapshot.overviewPeriod)
}

internal suspend fun shareWrappedImage(context: Context, snapshot: MavWrappedSnapshot, chapter: WrappedChapter) {
    val chapterCard = shareCard(snapshot, chapter)
    val card = if (chapter.requiresSales) chapterCard.copy(period = snapshot.salesPeriod) else chapterCard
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
        // Sources stay in Adatok és források and the knowledge base; the post carries the story's address.
        append("https://$WrappedWebAddress")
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
    val muted = ColorUtils.setAlphaComponent(ink, 150)
    val faint = ColorUtils.setAlphaComponent(ink, 40)
    val accent = palette.accent.toArgb()
    val bold = Typeface.create("sans-serif", Typeface.BOLD)
    val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val regular = Typeface.create("sans-serif", Typeface.NORMAL)
    val display = ResourcesCompat.getFont(context, R.font.wrapped_display) ?: bold
    canvas.drawColor(palette.ground.toArgb())

    fun write(
        text: String, y: Float, size: Float, type: Typeface, color: Int = ink, draw: Boolean = true,
        x: Float = WrappedShareMargin, width: Int = WrappedShareWidth,
    ): Float {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            typeface = type
            this.color = color
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setLineSpacing(0f, 1.08f).build()
        if (draw) canvas.withTranslation(x, y) { layout.draw(this) }
        return y + layout.height
    }
    /** The largest size up to [max] at which one line of display text fits [width]. */
    fun fit(text: String, width: Float, max: Float): Float {
        val measure = TextPaint().apply { textSize = max; typeface = display }
        return (max * width / measure.measureText(text)).coerceAtMost(max)
    }
    fun label(text: String, x: Float, size: Float, type: Typeface, color: Int, align: Paint.Align = Paint.Align.LEFT) =
        canvas.drawText(text, x, 112f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; typeface = type; this.color = color; textAlign = align
        })

    label(WrappedTitle, WrappedShareMargin, 30f, bold, ink)
    label(card.period ?: snapshot.period, 1080f - WrappedShareMargin, 28f, regular, muted, Paint.Align.RIGHT)

    if (chapter == WrappedChapter.Finale) {
        // The overview: the story's headline figures as a mosaic of its own colour fields.
        var y = write("Végállomás", 150f, fit("Végállomás", WrappedShareWidth.toFloat(), 118f), display, accent)
        y = write("Így utazott (és várt) az ország", y + 6f, 34f, medium) + 32f
        val rows = buildList<MutableList<WrappedOverviewTile>> {
            snapshot.overviewTiles().forEach { tile ->
                val last = lastOrNull()
                if (!tile.wide && last != null && last.size == 1 && !last[0].wide) last += tile else add(mutableListOf(tile))
            }
        }
        val gap = 20f
        val pad = 26f
        val rowHeight = (1186f - y - gap * (rows.size - 1)) / rows.size
        val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val displayPaint = TextPaint().apply { textSize = 100f; typeface = display }
        val displayLine = displayPaint.fontMetrics.let { it.descent - it.ascent }
        rows.forEachIndexed { r, row ->
            val top = y + r * (rowHeight + gap)
            val tileWidth = (WrappedShareWidth - gap * (row.size - 1)) / row.size
            row.forEachIndexed { c, tile ->
                val x = WrappedShareMargin + c * (tileWidth + gap)
                tilePaint.color = tile.ground.toArgb()
                canvas.drawRoundRect(RectF(x, top, x + tileWidth, top + rowHeight), 28f, 28f, tilePaint)
                val inner = (tileWidth - 2 * pad).toInt()
                val tileInk = tile.ink.toArgb()
                val caption = write(tile.caption, 0f, 26f, medium, tileInk, false, x + pad, inner)
                val byHeight = (rowHeight - 2 * pad - caption - 2f) * 100f / displayLine
                val size = minOf(fit(tile.value, inner.toFloat(), if (tile.wide) 140f else 96f), byHeight)
                write(tile.value, top + pad, size, display, tileInk, true, x + pad, inner + 40)
                write(tile.caption, top + rowHeight - pad - caption, 26f, medium, tileInk, true, x + pad, inner)
            }
        }
    } else {
        // Heading, hero number and facts form one block, centred between the header and the footer.
        val heroSize = fit(card.hero, WrappedShareWidth.toFloat(), 240f)
        fun block(factSize: Float, top: Float, draw: Boolean): Float {
            val heroTop = write(card.heading, top, 44f, medium, draw = draw) + 28f
            var y = write(card.hero, heroTop, heroSize, display, accent, draw) + 40f
            card.facts.forEachIndexed { index, fact ->
                y = write(fact, y, factSize, regular, if (index == 0) ink else muted, draw) + 14f
            }
            return y - 14f - top
        }
        val area = 200f..1170f
        val factSize = (34 downTo 24).firstOrNull { block(it.toFloat(), 0f, false) <= area.endInclusive - area.start }?.toFloat() ?: 24f
        val height = block(factSize, 0f, false)
        block(factSize, (area.start + (area.endInclusive - area.start - height) / 2).coerceAtLeast(area.start), true)
    }

    canvas.drawRect(WrappedShareMargin, 1222f, 1080f - WrappedShareMargin, 1224f, Paint().apply { color = faint })
    drawWrappedFooter(context, canvas, ink, muted, bold, regular)
    return bitmap
}

/** Quiet MenetrendGO sign-off: app icon and name on the left, the story's web address on the right. */
private fun drawWrappedFooter(context: Context, canvas: AndroidCanvas, ink: Int, muted: Int, bold: Typeface, regular: Typeface) {
    val tile = RectF(WrappedShareMargin, 1252f, WrappedShareMargin + 52f, 1304f)
    val path = Path().apply { addRoundRect(tile, 13f, 13f, Path.Direction.CW) }
    canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.ic_launcher_background) })
    ContextCompat.getDrawable(context, R.drawable.ic_launcher_foreground)?.let { logo ->
        // Adaptive-icon foregrounds show only their inner 72 of 108 units.
        val bleed = tile.width() * 18f / 72f
        logo.setBounds((tile.left - bleed).toInt(), (tile.top - bleed).toInt(), (tile.right + bleed).toInt(), (tile.bottom + bleed).toInt())
        canvas.withClip(path) { logo.draw(this) }
    }
    val baseline = tile.centerY() + 10f
    canvas.drawText("MenetrendGO", tile.right + 18f, baseline,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 29f; typeface = bold })
    canvas.drawText(WrappedWebAddress, 1080f - WrappedShareMargin, baseline,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 28f; typeface = regular; textAlign = Paint.Align.RIGHT })
}

private const val WrappedShareMargin = 84f
private const val WrappedShareWidth = 1080 - 2 * 84
