package hu.matepazy.menetrendgo

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** Page state that outlives the lazy list items: the Transitous list, download sizes and open sheets. */
internal class OfflineCatalogState {
    var feeds by mutableStateOf<List<OfflineFeed>?>(null)
    var loading by mutableStateOf(false)
    var refresh by mutableIntStateOf(0)
    var confirmDelete by mutableStateOf<InstalledOfflineFeed?>(null)
    var confirmDeleteStarter by mutableStateOf(false)
    var forcedWarning by mutableStateOf(false)
    var routesOpen by mutableStateOf(false)
    /** The category whose feeds are open in a sheet. */
    var category by mutableStateOf<OfflineCategory?>(null)
    val sizes = mutableStateMapOf<String, Long>()
    /** Starts downloads, asking first on mobile data; set by [rememberOfflineCatalog]. */
    var download: (List<OfflineFeed>) -> Unit = {}
    fun feed(id: String) = feeds?.firstOrNull { it.id == id }
}

@Composable internal fun rememberOfflineCatalog(active: Boolean): OfflineCatalogState {
    val state = remember { OfflineCatalogState() }
    LaunchedEffect(active, state.refresh) {
        if (!active) return@LaunchedEffect
        state.loading = true
        try { state.feeds = OfflineSchedules.catalog(forceRefresh = state.refresh > 0).first } finally { state.loading = false }
        // Every size up front, so the page can state what downloading everything costs.
        OfflineSchedules.downloadSizes(state.feeds.orEmpty().filter { it.id !in state.sizes }) { state.sizes.putAll(it) }
    }
    state.confirmDelete?.let { feed ->
        AlertDialog(onDismissRequest = { state.confirmDelete = null }, shape = RoundedCornerShape(32.dp),
            title = { Text("Törlöd ezt a menetrendet?") },
            text = { Text("${feed.name} törlődik a készülékről, ${offlineBytesLabel(feed.bytes)} szabadul fel. Később bármikor újra letöltheted.") },
            confirmButton = { TextButton(onClick = { OfflineSchedules.delete(feed.id); state.confirmDelete = null }) { Text("Törlés") } },
            dismissButton = { TextButton(onClick = { state.confirmDelete = null }) { Text("Mégse") } })
    }
    if (state.confirmDeleteStarter) {
        val starter = OfflineFeedCatalog.STARTER.mapNotNull(::installedFeed)
        AlertDialog(onDismissRequest = { state.confirmDeleteStarter = false }, shape = RoundedCornerShape(32.dp),
            title = { Text("Törlöd az alapcsomagot?") },
            text = { Text("A vonatok és a helyközi buszok menetrendje törlődik a készülékről, ${offlineBytesLabel(starter.sumOf { it.bytes })} szabadul fel.") },
            confirmButton = { TextButton(onClick = { starter.forEach { OfflineSchedules.delete(it.id) }; state.confirmDeleteStarter = false }) { Text("Törlés") } },
            dismissButton = { TextButton(onClick = { state.confirmDeleteStarter = false }) { Text("Mégse") } })
    }
    if (state.forcedWarning) {
        val context = LocalContext.current
        ForcedOfflineWarning(onDismiss = { state.forcedWarning = false },
            onConfirm = { OfflineStatus.chooseForced(context, true); state.forcedWarning = false })
    }
    if (state.routesOpen) OfflineRoutesSheet(onDismiss = { state.routesOpen = false })
    state.category?.let { OfflineCategorySheet(state, it, onDismiss = { state.category = null }) }
    // Last, so its dialog opens above the category sheet.
    state.download = rememberOfflineDownloader(state.sizes)
    return state
}

internal fun offlineSummary(): String = OfflineSchedules.installed.let { list ->
    if (list.isEmpty()) "Nincs letöltött menetrend" else "${list.size} menetrend · ${offlineBytesLabel(OfflineSchedules.totalBytes)}"
}

/** Sum of the download sizes, or null while any of them is unknown. */
private fun downloadBytes(feeds: List<OfflineFeed>, sizes: Map<String, Long>) =
    feeds.mapNotNull { sizes[it.id] }.takeIf { it.size == feeds.size && it.isNotEmpty() }?.sum()

/** "73 MB letöltés · tömörítve kb. 5,1 MB": what the network and the phone each pay. */
private fun costLabel(bytes: Long, wifi: Boolean = false) =
    "${offlineBytesLabel(bytes)} letöltés${if (wifi) " Wi-Fi-n" else ""} · tömörítve kb. ${offlineBytesLabel(OfflineSchedules.estimatedStorage(bytes))}"

/**
 * Downloads wait for Wi-Fi. On mobile data the returned function first asks whether to start now or wait,
 * stating the download and the on-device size; without any connection the feeds simply queue for Wi-Fi.
 */
@Composable internal fun rememberOfflineDownloader(sizes: Map<String, Long>): (List<OfflineFeed>) -> Unit {
    val context = LocalContext.current
    var asking by remember { mutableStateOf<List<OfflineFeed>?>(null) }
    asking?.let { feeds ->
        val bytes = downloadBytes(feeds, sizes)
        val done = { mobile: Boolean -> feeds.forEach { OfflineSchedules.enqueue(context, it, mobile) }; asking = null }
        AlertDialog(onDismissRequest = { asking = null }, shape = RoundedCornerShape(32.dp),
            title = { Text("Mobilinterneten vagy") },
            text = { Text((bytes?.let { "A letöltés ${offlineBytesLabel(it)} adatforgalommal jár, a telefonon tömörítve kb. " +
                "${offlineBytesLabel(OfflineSchedules.estimatedStorage(it))} helyet foglal." } ?: "A letöltés mobilinternetes adatforgalommal jár.") +
                " Megvárhatod a Wi-Fi-t, akkor magától elindul, vagy letöltheted most.") },
            // Three long Hungarian labels: stacked, the recommended wait first.
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { done(false) }) { Text("Megvárom a Wi-Fi-t") }
                    TextButton(onClick = { done(true) }) { Text("Letöltés most") }
                    TextButton(onClick = { asking = null }) { Text("Mégse") }
                }
            })
    }
    return remember(context) {
        { feeds ->
            if (feeds.isNotEmpty()) {
                if (OfflineStatus.metered && !OfflineStatus.deviceOffline && !OfflineStatus.forced) asking = feeds
                else feeds.forEach { OfflineSchedules.enqueue(context, it) }
            }
        }
    }
}

private val OfflineTask?.busy get() = this == OfflineTask.Queued || this is OfflineTask.Downloading || this is OfflineTask.Processing
private fun installedFeed(id: String) = OfflineSchedules.installed.firstOrNull { it.id == id }
private fun isExtra(feed: OfflineFeed) = feed.id !in OfflineFeedCatalog.STARTER && feed.group != OfflineFeedGroup.City

/** The three ways the catalog is split on the page; each opens a sheet with its feeds. */
internal enum class OfflineCategory(val title: String) {
    Starter("Vonatok és helyközi buszok"), Towns("Városok"), Extras("Hajók, kisvasutak, sikló és libegő");

    fun feeds(catalog: List<OfflineFeed>): List<OfflineFeed> = when (this) {
        Starter -> OfflineFeedCatalog.STARTER.mapNotNull { id -> catalog.firstOrNull { it.id == id } }
        Towns -> catalog.filter { it.group == OfflineFeedGroup.City }.sortedWith(compareBy(OfflineFeedCatalog.collator) { it.town })
        Extras -> catalog.filter(::isExtra)
    }
}

/**
 * Menetrendek: live refresh first, then the offline timetables as one status card, three category rows and their
 * settings. Per-feed lists live in the category sheets, so the page stays the same length however much is downloaded.
 */
internal fun LazyListScope.offlineScheduleItems(state: OfflineCatalogState, context: Context, liveSettings: @Composable () -> Unit = {}, openSources: () -> Unit) {
    item { SectionHeading("Élő adatok") }
    item { liveSettings() }
    item { SectionHeading("Offline menetrendek") }
    item { OfflineIntro() }
    item { AllSchedules(state) }
    item { Categories(state) }
    item {
        SettingsGroup {
            Row(
                Modifier.fillMaxWidth().toggleable(OfflineSchedules.autoRefresh, role = Role.Switch,
                    onValueChange = { OfflineSchedules.chooseAutoRefresh(context, it) }).padding(AppLayout.PanelPadding),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Automatikus frissítés", style = MaterialTheme.typography.titleMedium)
                    Text("Hetente, Wi-Fi-n, töltés közben", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = OfflineSchedules.autoRefresh, onCheckedChange = null)
            }
            Divider()
            // Switching on asks first; switching off is immediate.
            Row(
                Modifier.fillMaxWidth().toggleable(OfflineStatus.forced, role = Role.Switch,
                    onValueChange = { on -> if (on) state.forcedWarning = true else OfflineStatus.chooseForced(context, false) })
                    .padding(AppLayout.PanelPadding),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Offline mód", style = MaterialTheme.typography.titleMedium)
                    Text(if (OfflineStatus.forced) "Bekapcsolva: nincs internethasználat" else "Az alkalmazás nem használ internetet",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = OfflineStatus.forced, onCheckedChange = null)
            }
        }
    }
    item {
        SettingsGroup {
            if (OfflineSchedules.installed.isNotEmpty()) {
                SettingsRow("Vonalak menetrendje", onClick = { state.routesOpen = true })
                Divider()
            }
            SettingsRow("Források és licencek", "Transitous", external = true, onClick = openSources)
        }
    }
}

/** What these timetables are for, and one notice when any of them runs out soon. */
@Composable private fun OfflineIntro() {
    val expiring = OfflineSchedules.installed.count { offlineValidity(it.lastServiceDay, LocalDate.now(Budapest)).second }
    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
        Text("A telefonra letöltött menetrendekkel internet nélkül is tervezhetsz és láthatod az indulásokat. Csak a menetrend szerinti időket mutatják, késéseket nem.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (expiring > 0) NoticeBar("$expiring menetrend hamarosan lejár vagy lejárt. Frissítsd, amikor van internet.")
    }
}

/** A light yellow caution bar: something wants attention soon, but nothing has failed. */
@Composable private fun NoticeBar(text: String) {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val ink = if (dark) Color(0xFFF3E2A6) else Color(0xFF4D3B00)
    Row(Modifier.fillMaxWidth().padding(top = AppLayout.LabelGap).clip(RoundedCornerShape(16.dp))
        .background(if (dark) Color(0xFF3B3218) else Color(0xFFFFF3C4)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Outlined.WarningAmber, null, Modifier.size(20.dp), tint = ink)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = ink)
    }
}

@Composable private fun SectionHeading(text: String) {
    Text(text, Modifier.padding(start = 4.dp, top = AppLayout.CompactGap).semantics { heading() },
        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
}

@Composable private fun Divider() = HorizontalDivider(Modifier.padding(horizontal = AppLayout.PanelPadding), color = MaterialTheme.colorScheme.outlineVariant)

@Composable private fun StarterPack(state: OfflineCatalogState, context: Context) {
    val members = OfflineFeedCatalog.STARTER.mapNotNull { state.feed(it) }
    val missing = members.filter { installedFeed(it.id) == null }
    val tasks = OfflineFeedCatalog.STARTER.mapNotNull { id -> OfflineSchedules.tasks[id]?.let { id to it } }
    val busy = tasks.firstOrNull { it.second.busy }
    val failed = tasks.firstOrNull { it.second is OfflineTask.Failed }
    val installed = OfflineFeedCatalog.STARTER.mapNotNull(::installedFeed)
    SettingsGroup {
        Column(Modifier.fillMaxWidth().padding(AppLayout.PanelPadding), verticalArrangement = Arrangement.spacedBy(AppLayout.RelatedGap)) {
            Text("MÁV és GYSEV vonatok, Volánbusz helyközi buszok", style = MaterialTheme.typography.titleMedium)
            when {
                members.isEmpty() -> VehicleProgress(Modifier.fillMaxWidth())
                busy != null -> {
                    val done = OfflineFeedCatalog.STARTER.count { id -> installedFeed(id) != null && OfflineSchedules.tasks[id] == null }
                    TaskStatus(busy.second, busy.first, prefix = "${(done + 1).coerceAtMost(members.size)}/${members.size} · ${state.feed(busy.first)?.name.orEmpty()}")
                    TextButton(onClick = { tasks.filter { it.second.busy }.forEach { OfflineSchedules.cancel(it.first) } }) { Text("Megszakítás") }
                }
                failed != null && missing.isNotEmpty() -> {
                    Text((failed.second as OfflineTask.Failed).message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    PrimaryAction("Újrapróbálás", Icons.Outlined.Refresh) { state.download(missing) }
                }
                missing.isEmpty() -> {
                    val last = installed.minOf { it.lastServiceDay }
                    val (validity, warn) = offlineValidity(last, LocalDate.now(Budapest))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
                        Icon(if (warn) Icons.Outlined.WarningAmber else Icons.Outlined.CheckCircle, null, Modifier.size(20.dp),
                            tint = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        Text("Letöltve · $validity · ${offlineBytesLabel(installed.sumOf { it.bytes })}", Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium, color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
                        GlassButton(onClick = { state.download(members) }) {
                            Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppLayout.CompactGap)); Text("Frissítés")
                        }
                        TextButton(onClick = { state.confirmDeleteStarter = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Törlés") }
                    }
                }
                else -> {
                    if (installed.isNotEmpty()) Text("${installed.size}/${members.size} letöltve. Hiányzik: ${missing.joinToString(", ") { it.name }}.",
                        style = MaterialTheme.typography.bodyMedium)
                    val size = missing.mapNotNull { state.sizes[it.id] }.takeIf { it.size == missing.size }?.sum()
                    val label = (if (installed.isEmpty()) "Letöltés" else "A hiányzó rész letöltése") + (size?.let { " · ${offlineBytesLabel(it)}" } ?: "")
                    PrimaryAction(label, Icons.Outlined.Download) { state.download(missing) }
                }
            }
        }
    }
}

/**
 * The onboarding's one-tap download of every timetable. It waits for Wi-Fi (asking first on mobile data) and keeps
 * running in the background, so the rider can carry on with the tour; Settings › Menetrendek holds the rest.
 */
@Composable internal fun OnboardingAllDownload(modifier: Modifier = Modifier) {
    var catalog by remember { mutableStateOf<List<OfflineFeed>>(emptyList()) }
    val sizes = remember { mutableStateMapOf<String, Long>() }
    LaunchedEffect(Unit) {
        catalog = OfflineSchedules.catalog().first
        OfflineSchedules.downloadSizes(catalog) { sizes.putAll(it) }
    }
    val download = rememberOfflineDownloader(sizes)
    val missing = catalog.filter { installedFeed(it.id) == null && it.id !in OfflineSchedules.noService }
    val running = catalog.filter { OfflineSchedules.tasks[it.id].busy }
    val failed = missing.any { OfflineSchedules.tasks[it.id] is OfflineTask.Failed }
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
        when {
            running.isNotEmpty() -> AllProgress(catalog, download, hint = "A háttérben folytatódik, nyugodtan továbbmehetsz.")
            catalog.isNotEmpty() && missing.isEmpty() -> Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
                Icon(Icons.Outlined.CheckCircle, null, Modifier.size(22.dp), tint = scheme.primary)
                Text("Minden menetrend letöltve", style = MaterialTheme.typography.titleMedium)
            }
            else -> {
                if (failed) Text("Néhány menetrendet nem sikerült letölteni.", style = MaterialTheme.typography.bodyMedium, color = scheme.error)
                val bytes = downloadBytes(missing, sizes)
                GlassButton(onClick = { download(missing) }, Modifier.fillMaxWidth().heightIn(min = 64.dp),
                    enabled = missing.isNotEmpty(), shape = RoundedCornerShape(24.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)) {
                    Icon(if (failed) Icons.Outlined.Refresh else Icons.Outlined.Download, null, Modifier.size(24.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (failed) "Újrapróbálás" else "Összes menetrend letöltése", style = MaterialTheme.typography.titleMedium)
                        Text(bytes?.let { costLabel(it, wifi = true) } ?: "Vonatok, buszok, villamosok és hajók",
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable private fun PrimaryAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp), border = glassBorder(buttonGlassTone())) {
        Icon(icon, null, Modifier.size(22.dp)); Spacer(Modifier.width(10.dp)); Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable private fun TaskStatus(task: OfflineTask, id: String, prefix: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
        val text = when (task) {
            OfflineTask.Queued -> if (OfflineSchedules.waitsForWifi(id)) "Wi-Fi-re vár" else "Várakozik"
            is OfflineTask.Downloading -> if (task.total > 0) "Letöltés · ${offlineBytesLabel(task.read)} / ${offlineBytesLabel(task.total)}" else "Letöltés · ${offlineBytesLabel(task.read)}"
            is OfflineTask.Processing -> "Tömörítés a telefonon · ${(task.fraction * 100).toInt()}%"
            is OfflineTask.Failed -> task.message
        }
        if (prefix != null) Text(prefix, style = MaterialTheme.typography.bodyMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium,
            color = if (task is OfflineTask.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        when (task) {
            is OfflineTask.Downloading -> VehicleProgress(Modifier.fillMaxWidth(), progress = if (task.total > 0) (task.read.toFloat() / task.total).coerceIn(0f, 1f) else null)
            is OfflineTask.Processing -> VehicleProgress(Modifier.fillMaxWidth(), progress = task.fraction)
            else -> {}
        }
    }
}

/** One downloaded or downloading feed: title, its state, and the one action that fits that state. */
@Composable private fun FeedRow(title: String, subtitle: String, id: String, state: OfflineCatalogState, context: Context) {
    val task = OfflineSchedules.tasks[id]
    val installed = installedFeed(id)
    val today = LocalDate.now(Budapest)
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppLayout.LabelGap)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            when {
                task != null -> TaskStatus(task, id)
                installed != null -> {
                    val (validity, warn) = offlineValidity(installed.lastServiceDay, today)
                    Text(listOf(subtitle, validity, offlineBytesLabel(installed.bytes)).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> Text(listOfNotNull(subtitle.takeIf { it.isNotBlank() },
                    if (id in OfflineSchedules.noService) "A következő 30 napban nincs járata" else state.sizes[id]?.let(::offlineBytesLabel)).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        when {
            task.busy -> IconButton(onClick = { OfflineSchedules.cancel(id) }) { Icon(Icons.Outlined.Close, "$title letöltésének megszakítása") }
            task is OfflineTask.Failed -> IconButton(onClick = { state.feed(id)?.let { state.download(listOf(it)) } }) {
                Icon(Icons.Outlined.Refresh, "$title letöltésének újrapróbálása")
            }
            installed != null -> IconButton(onClick = { state.confirmDelete = installed }) { Icon(Icons.Outlined.DeleteOutline, "$title törlése") }
            else -> IconButton(onClick = { state.feed(id)?.let { state.download(listOf(it)) } }) { Icon(Icons.Outlined.Download, "$title letöltése") }
        }
    }
}

/** One line per category: what is on the phone, or the one thing that needs attention. */
private fun categorySummary(feeds: List<OfflineFeed>): Pair<String, Boolean> {
    val installed = feeds.mapNotNull { installedFeed(it.id) }
    val available = feeds.count { it.id !in OfflineSchedules.noService }
    val busy = feeds.count { OfflineSchedules.tasks[it.id].busy }
    val failed = feeds.count { OfflineSchedules.tasks[it.id] is OfflineTask.Failed }
    val expiring = installed.count { offlineValidity(it.lastServiceDay, LocalDate.now(Budapest)).second }
    return when {
        busy > 0 -> "Letöltés folyamatban · $busy menetrend" to false
        failed > 0 -> "$failed menetrend letöltése nem sikerült" to true
        expiring > 0 -> "$expiring menetrend hamarosan lejár" to true
        else -> categoryCount(feeds) to false
    }
}

/** "54/60 letöltve · 1,2 MB": how much of a category is on the phone. */
private fun categoryCount(feeds: List<OfflineFeed>): String {
    val installed = feeds.mapNotNull { installedFeed(it.id) }
    val available = feeds.count { it.id !in OfflineSchedules.noService }
    val bytes = offlineBytesLabel(installed.sumOf { it.bytes })
    return when {
        installed.isEmpty() -> "Nincs letöltve"
        installed.size >= available -> "Letöltve · $bytes"
        else -> "${installed.size}/$available letöltve · $bytes"
    }
}

@Composable private fun Categories(state: OfflineCatalogState) {
    val catalog = state.feeds ?: return
    SettingsGroup {
        OfflineCategory.entries.forEachIndexed { index, category ->
            if (index > 0) Divider()
            val (summary, warn) = categorySummary(category.feeds(catalog))
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { state.category = category }
                .padding(horizontal = 20.dp, vertical = 16.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppLayout.LabelGap)) {
                    Text(category.title, style = MaterialTheme.typography.titleMedium)
                    Text(summary, style = MaterialTheme.typography.bodyMedium,
                        color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Every catalog feed in one tap: what it costs, its progress or Wi-Fi wait, or the downloaded set. */
@Composable private fun AllSchedules(state: OfflineCatalogState) {
    val catalog = state.feeds
    // Seasonal lines without trips are neither missing nor failed.
    val available = catalog.orEmpty().filter { it.id !in OfflineSchedules.noService }
    val missing = available.filter { installedFeed(it.id) == null }
    val running = catalog.orEmpty().filter { OfflineSchedules.tasks[it.id].busy }
    val installed = OfflineSchedules.installed
    val idle = catalog.orEmpty().count { it.id in OfflineSchedules.noService }
    val scheme = MaterialTheme.colorScheme
    SettingsGroup {
        Column(Modifier.fillMaxWidth().padding(AppLayout.PanelPadding), verticalArrangement = Arrangement.spacedBy(AppLayout.RelatedGap)) {
            Text("Minden menetrend", style = MaterialTheme.typography.titleMedium)
            when {
                catalog == null -> VehicleProgress(Modifier.fillMaxWidth())
                running.isNotEmpty() -> AllProgress(catalog, state.download)
                missing.isEmpty() && installed.isNotEmpty() -> {
                    // Expiry is announced by the yellow bar above and the category rows; this only states what is on the phone.
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
                        Icon(Icons.Outlined.CheckCircle, null, Modifier.size(20.dp), tint = scheme.primary)
                        Text("Letöltve · ${installed.size} menetrend · ${offlineBytesLabel(OfflineSchedules.totalBytes)}", Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
                    }
                    if (idle > 0) NoServiceNote(idle)
                    GlassButton(onClick = { state.download(catalog) }) {
                        Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppLayout.CompactGap)); Text("Frissítés")
                    }
                }
                else -> {
                    val done = available.size - missing.size
                    val bytes = downloadBytes(missing, state.sizes)
                    Column(verticalArrangement = Arrangement.spacedBy(AppLayout.LabelGap)) {
                        Text(if (done > 0) "$done/${available.size} menetrend letöltve."
                            else "Vonatok, helyközi és városi buszok, villamosok, hajók: ${available.size} menetrend.",
                            style = MaterialTheme.typography.bodyMedium)
                        Text(bytes?.let { costLabel(it, wifi = true) } ?: "Méret számítása…",
                            style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                        val failed = missing.count { OfflineSchedules.tasks[it.id] is OfflineTask.Failed }
                        if (failed > 0) Text("$failed menetrendet nem sikerült letölteni, az okát a kategóriájában látod.",
                            style = MaterialTheme.typography.bodyMedium, color = scheme.error)
                        if (idle > 0) NoServiceNote(idle)
                    }
                    PrimaryAction(if (done > 0) "A hiányzó ${missing.size} letöltése" else "Összes letöltése", Icons.Outlined.Download) {
                        state.download(missing)
                    }
                }
            }
        }
    }
}

@Composable private fun NoServiceNote(count: Int) = Text(
    "$count menetrendnek a következő 30 napban nincs járata" + (if (OfflineSchedules.autoRefresh) ", hetente újra megnézzük." else "."),
    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Overall progress of the running downloads, or the Wi-Fi wait with a way to start on mobile data now. */
@Composable private fun AllProgress(catalog: List<OfflineFeed>, download: (List<OfflineFeed>) -> Unit, hint: String? = null) {
    val running = catalog.filter { OfflineSchedules.tasks[it.id].busy }
    if (running.isEmpty()) return
    val waiting = running.filter { OfflineSchedules.waitsForWifi(it.id) }
    val active = running.firstOrNull { OfflineSchedules.tasks[it.id] !is OfflineTask.Queued }
    val done = catalog.count { installedFeed(it.id) != null && OfflineSchedules.tasks[it.id] == null }
    val scheme = MaterialTheme.colorScheme
    when {
        active != null -> TaskStatus(OfflineSchedules.tasks[active.id] ?: OfflineTask.Queued, active.id, prefix = "$done/${catalog.size} kész · ${active.name}")
        waiting.isNotEmpty() -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
            Icon(Icons.Outlined.Wifi, null, Modifier.size(20.dp), tint = scheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppLayout.LabelGap)) {
                Text("Wi-Fi-re vár · ${waiting.size} menetrend", style = MaterialTheme.typography.bodyMedium)
                Text("Wi-Fi-n magától elindul.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
        }
        else -> TaskStatus(OfflineTask.Queued, running.first().id, prefix = "$done/${catalog.size} kész")
    }
    if (hint != null && waiting.isEmpty()) Text(hint, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
        if (active == null && waiting.isNotEmpty() && OfflineStatus.metered && !OfflineStatus.deviceOffline)
            GlassButton(onClick = { download(waiting) }) {
                Icon(Icons.Outlined.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppLayout.CompactGap)); Text("Letöltés most")
            }
        TextButton(onClick = { running.forEach { OfflineSchedules.cancel(it.id) } }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Megszakítás")
        }
    }
}

/**
 * One category's feeds, each with the action that fits its state. Towns get a search field and A–Z order; the
 * national pack keeps its one-tap download of all three. The sheet stays open so several feeds can be handled.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun OfflineCategorySheet(state: OfflineCatalogState, category: OfflineCategory, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val catalog = state.feeds.orEmpty()
    val feeds = remember(catalog, category) { category.feeds(catalog) }
    // Downloaded towns that Transitous no longer lists can still be deleted.
    val orphans = if (category == OfflineCategory.Towns)
        OfflineSchedules.installed.filter { i -> i.group == OfflineFeedGroup.City && catalog.none { it.id == i.id } } else emptyList()
    val wanted = OfflineNetwork.normalizedName(query)
    val shown = feeds.filter { wanted.isEmpty() || OfflineNetwork.normalizedName("${it.town} ${it.operator} ${it.name}").contains(wanted) }
    AppBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().heightIn(max = LocalWindowInfo.current.containerDpSize.height * .9f).padding(horizontal = AppLayout.SheetPadding)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(category.title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Bezárás") }
            }
            Text(categoryCount(feeds), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(AppLayout.RelatedGap))
            if (category == OfflineCategory.Towns) {
                OutlinedTextField(query, { query = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(24.dp),
                    label = { Text("Város keresése") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon = if (query.isEmpty()) null else ({ IconButton({ query = "" }) { Icon(Icons.Outlined.Close, "Keresés törlése") } }))
                Spacer(Modifier.height(AppLayout.CompactGap))
            }
            LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = AppLayout.SheetPadding),
                verticalArrangement = Arrangement.spacedBy(AppLayout.ItemGap)) {
                when {
                    catalog.isEmpty() -> item { VehicleProgress(Modifier.fillMaxWidth()) }
                    category == OfflineCategory.Starter -> item { StarterPack(state, context) }
                    shown.isEmpty() && orphans.isEmpty() -> item {
                        Text("Ehhez a városhoz nincs offline menetrend a Transitousban.", Modifier.padding(vertical = AppLayout.ItemGap), style = MaterialTheme.typography.bodyLarge)
                    }
                    else -> item {
                        SettingsGroup {
                            shown.forEachIndexed { index, feed ->
                                if (index > 0) Divider()
                                if (category == OfflineCategory.Towns) FeedRow(feed.town, feed.operator, feed.id, state, context)
                                else FeedRow(feed.name, "", feed.id, state, context)
                            }
                            if (wanted.isEmpty()) orphans.forEach { feed -> Divider(); FeedRow(feed.name, "", feed.id, state, context) }
                        }
                    }
                }
            }
        }
    }
}
