package hu.matepazy.menetrendgo

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

private val ClockFormat = DateTimeFormatter.ofPattern("yyyy. MM. dd. HH:mm")
private val LogTime = DateTimeFormatter.ofPattern("HH:mm:ss")
private val Tabular = TextStyle(fontFeatureSettings = "tnum")

// ---- Shared rows ----

@Composable internal fun DevSwitchRow(title: String, summary: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(AppLayout.PanelPadding),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppLayout.LabelGap)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun <T> DevChoices(title: String, summary: String?, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(AppLayout.PanelPadding), verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(Modifier.fillMaxWidth().padding(top = AppLayout.LabelGap).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(AppLayout.CompactGap), verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
            options.forEach { (value, label) ->
                GlassFilterChip(selected == value, onClick = { onSelect(value) }, label = { Text(label) },
                    modifier = Modifier.semantics { stateDescription = if (selected == value) "Kiválasztva" else "Nincs kiválasztva" })
            }
        }
    }
}

@Composable private fun DevDivider() = HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable private fun DevHeading(text: String) {
    Text(text, Modifier.padding(start = 4.dp, end = 4.dp, top = AppLayout.CompactGap).semantics { heading() },
        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun DevNote(text: String) {
    Text(text, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A small text pill: the word carries the state, the colour only repeats it. */
@Composable private fun DevStatus(ok: Boolean?) {
    val colors = MaterialTheme.colorScheme
    val (label, container, ink) = when (ok) {
        true -> Triple("Rendben", colors.primaryContainer, colors.onPrimaryContainer)
        false -> Triple("Hiba", colors.errorContainer, colors.onErrorContainer)
        null -> Triple("Kihagyva", colors.surfaceContainerHighest, colors.onSurfaceVariant)
    }
    Text(label, Modifier.widthIn(min = 80.dp).clip(CircleShape).background(container).padding(horizontal = 10.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

private fun copy(context: Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Vágólapra másolva", Toast.LENGTH_SHORT).show()
}

private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

// ---- Fejlesztői beállítások home ----

internal fun LazyListScope.devHomeItems(vm: AppState, open: (String) -> Unit, openErrorLog: () -> Unit, openReplay: () -> Unit) {
    if (DevTools.settings.active) item {
        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.errorContainer) {
            Column(Modifier.padding(AppLayout.PanelPadding), verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
                Text("Szimuláció fut", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                Text(DevTools.settings.summary().joinToString(", ").replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                FilledTonalButton(onClick = DevTools::reset) { Text("Mind kikapcsolása") }
            }
        }
    }
    item {
        SettingsGroup {
            val count = DevTools.settings.summary().size
            SettingsRow("Szimuláció", if (count == 0) "Hálózati hibák, állapotsáv, idő, késések, hely" else "$count aktív", onClick = { open("DevSimulation") })
            SettingsRow("Tesztek", "Végpontok, offline menetrendek, logika, térképhíd", onClick = { open("DevTests") })
            SettingsRow("Hálózati napló", if (DevTools.networkLogEnabled) "${DevTools.log.size} kérés rögzítve" else "Kikapcsolva", onClick = { open("DevNetwork") })
            SettingsRow("Eszköz és állapot", "Verzió, engedélyek, kapcsolat, offline állapot", onClick = { open("DevDiagnostics") })
            SettingsRow("Tárhely és beállítások", "Gyorsítótárak mérete, mentett beállítások", onClick = { open("DevStorage") })
        }
    }
    item {
        SettingsGroup {
            DevSwitchRow("Hibakereső rétegek", "Állandó sáv a kérésekkel és az offline állapottal; azonosítók a járműveknél és a megállóknál.",
                DevTools.overlays, DevTools::chooseOverlays)
            DevDivider()
            DevSwitchRow("Nyers GraphQL adatok", "Az utazás részleteinél megjelenik a Nyers adatok menüpont.", vm.showRawGraphQl, vm::chooseRawGraphQl)
            DevDivider()
            DevSwitchRow("Saját térkép URL", "Egyéni csempeforrás megadása a Térképtípus fiókban. Kikapcsolva az Alap térképre vált, ha saját forrást használsz.",
                vm.customMapEnabled, vm::chooseCustomMapEnabled)
        }
    }
    item {
        SettingsGroup {
            val count = ErrorLog.entries.size
            SettingsRow("Hibanapló", if (count == 0) "Nincs rögzített hiba" else "$count bejegyzés", onClick = openErrorLog)
            SettingsRow("Újrajátszás", onClick = openReplay)
        }
    }
    item { DevNote("OTP GraphQL · HTTPS. Az adatfeldolgozás és a gyorsítótár ezen az eszközön fut. Nincs külön MenetrendGO-kiszolgáló.") }
}

// ---- Szimuláció ----

internal fun LazyListScope.devSimulationItems(vm: AppState) {
    item { DevHeading("Hálózat") }
    item {
        val s = DevTools.settings
        SettingsGroup {
            DevSwitchRow("Nincs internet", "Az alkalmazás úgy viselkedik, mintha az Android nem jelezne működő kapcsolatot.", s.deviceOffline) { on -> DevTools.update { copy(deviceOffline = on) } }
            DevDivider()
            DevSwitchRow("MÁVPlusz elérhetetlen", "A tervezés, az indulások és a menetek a letöltött menetrendekre váltanak.", s.mavDown) { on -> DevTools.update { copy(mavDown = on) } }
            DevDivider()
            DevSwitchRow("utas.hu elérhetetlen", "A térképről eltűnnek a csak utas.hu-n látható járművek.", s.utasDown) { on -> DevTools.update { copy(utasDown = on) } }
            DevDivider()
            DevSwitchRow("Egyéb szolgáltatások elérhetetlenek", "Állapotoldal, frissítések, Transitous, helykereső, járműfotók.", s.othersDown) { on -> DevTools.update { copy(othersDown = on) } }
            DevDivider()
            DevChoices("Késleltetés", "Minden kérés előtt.", listOf(0 to "Nincs", 500 to "0,5 s", 2000 to "2 s", 5000 to "5 s", 12000 to "12 s"), s.latencyMillis) { v -> DevTools.update { copy(latencyMillis = v) } }
            DevDivider()
            DevChoices("Véletlen HTTP 503", "A kérések ekkora része kap szerverhibát.", listOf(0 to "Nincs", 10 to "10%", 50 to "50%", 100 to "Mind"), s.errorPercent) { v -> DevTools.update { copy(errorPercent = v) } }
        }
    }
    item { DevHeading("Állapotsáv") }
    item {
        SettingsGroup {
            DevChoices("status.matepazy.com", "A sáv és a fiókja mintaadattal, a valódi állapotoldal helyett.",
                listOf<Pair<StatusSeverity?, String>>(null to "Valódi", StatusSeverity.Maintenance to "Kék · karbantartás", StatusSeverity.Minor to "Sárga · utas.hu", StatusSeverity.Major to "Piros · MÁV"),
                DevTools.settings.status) { v -> DevTools.update { copy(status = v) } }
        }
    }
    item { DevHeading("Idő és értesítések") }
    item { DevTimeGroup() }
    item { DevHeading("Élő adatok") }
    item { DevLiveGroup(vm) }
    item {
        Column(verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
            OutlinedButton(onClick = DevTools::reset, enabled = DevTools.settings.active, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Mind kikapcsolása") }
            DevNote("A szimulációk csak a memóriában élnek: az alkalmazás újraindításakor mind kikapcsol. Amíg bármelyik fut, a navigáció fölött piros sáv jelzi.")
        }
    }
}

@Composable private fun DevTimeGroup() {
    val context = LocalContext.current
    var now by remember { mutableStateOf(AppClock.dateTime()) }
    val offset = DevTools.settings.clockOffsetMinutes
    LaunchedEffect(offset) { while (true) { now = AppClock.dateTime(); delay(15_000) } }
    SettingsGroup {
        DevChoices("Időeltolás", "Az alkalmazás ideje: ${ClockFormat.format(now)}. A bérletek, az offline menetrendek lejárata és a tervezés „most” időpontja ehhez igazodik; az élő adatok és a visszaszámlálások valós időt használnak.",
            listOf(-1440L to "−1 nap", 0L to "Valós idő", 60L to "+1 óra", 1440L to "+1 nap", 3 * 1440L to "+3 nap", 7 * 1440L to "+7 nap", 30 * 1440L to "+30 nap"),
            offset) { v -> DevTools.update { copy(clockOffsetMinutes = v) } }
        DevDivider()
        SettingsRow("Bérletlejárat: 3 nap", "Az első mentett bérlettel, vagy mintabérlettel", onClick = { PassNotifications.preview(context, 3)?.let { toast(context, it) } })
        SettingsRow("Bérletlejárat: 1 nap", onClick = { PassNotifications.preview(context, 1)?.let { toast(context, it) } })
        SettingsRow("Bérletlejárat: lejárt", onClick = { PassNotifications.preview(context, 0)?.let { toast(context, it) } })
        SettingsRow("Offline menetrend lejárata", "A lejáró letöltöttekkel, vagy mintával", onClick = { OfflineExpiryNotifications.preview(context)?.let { toast(context, it) } })
    }
}

@Composable private fun DevLiveGroup(vm: AppState) {
    val context = LocalContext.current
    val s = DevTools.settings
    SettingsGroup {
        DevChoices("Késés az indulásokon", "Élő becslésként a megállótáblákon és a widgeten.", listOf(0 to "Nincs", 3 to "+3 perc", 10 to "+10 perc", 45 to "+45 perc"), s.delayMinutes) { v -> DevTools.update { copy(delayMinutes = v) } }
        DevDivider()
        DevChoices("Törölt járatok", null, listOf(0 to "Nincs", 2 to "Minden 2.", 3 to "Minden 3.", 1 to "Mind"), s.cancelEvery) { v -> DevTools.update { copy(cancelEvery = v) } }
        DevDivider()
        DevChoices("Saját hely", "A térkép és a Jelenlegi hely ezt használja; a leszállási jelzés a valódi helyet.",
            listOf<Pair<DevLocation?, String>>(null to "Valódi") + DevLocation.entries.map { it to it.title }, s.location) { v -> DevTools.update { copy(location = v) } }
        DevDivider()
        SettingsRow("Leszállási jelzés most", "A futó követés rezeg és figyelmeztet, mintha elérted volna a leszállóhely körzetét",
            onClick = { JourneyTracking.simulateAlert(context)?.let { toast(context, it) } })
        SettingsRow("Frissítési ablak", "Egy kitalált 99.0.0-s kiadással; a letöltés nem indul el", onClick = { vm.updates.simulate() })
    }
}

// ---- Tesztek ----

internal class DevRun {
    var results by mutableStateOf<List<DevCheckResult>?>(null)
    var running by mutableStateOf(false)
    var at by mutableStateOf<Long?>(null)
}

internal object DevRuns {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val endpoints = DevRun(); val offline = DevRun(); val smoke = DevRun(); val map = DevRun()
    /** The map check needs a WebView in composition; this asks the card to create one. */
    var mapRequested by mutableStateOf(false)

    fun run(run: DevRun, block: suspend () -> List<DevCheckResult>) {
        if (run.running) return
        run.running = true
        scope.launch {
            run.results = try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { listOf(DevCheckResult("Futtatás", false, e.message ?: e.javaClass.simpleName)) }
            run.at = System.currentTimeMillis(); run.running = false
        }
    }
    fun runMap() {
        if (map.running) return
        if (OfflineStatus.forced) { map.results = listOf(DevCheckResult("Térképhíd", null, "Offline módban nem jön létre térkép.")); map.at = System.currentTimeMillis(); return }
        map.running = true; mapRequested = true
    }
    fun all() {
        run(endpoints) { DevChecks.endpoints() }
        run(offline) { DevChecks.offline() }
        run(smoke) { DevChecks.smoke() }
        runMap()
    }
}

internal fun LazyListScope.devTestItems() {
    item {
        val busy = listOf(DevRuns.endpoints, DevRuns.offline, DevRuns.smoke, DevRuns.map).any { it.running }
        Button(onClick = DevRuns::all, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(20.dp)); Spacer(Modifier.width(AppLayout.CompactGap))
            Text(if (busy) "Fut…" else "Összes futtatása")
        }
    }
    item { DevTestCard("Végpontok", "${DevChecks.endpoints.size} szolgáltatás elérése és válaszideje. A szimulációk ezekre is hatnak.", DevRuns.endpoints, onRun = { DevRuns.run(DevRuns.endpoints) { DevChecks.endpoints() } }) }
    item { DevTestCard("Offline menetrendek", "Betöltés, majd minden menetrendben egy indulási lista és egy útvonaltervezés.", DevRuns.offline, onRun = { DevRuns.run(DevRuns.offline) { DevChecks.offline() } }) }
    item { DevTestCard("Logika", "${DevChecks.smokeCount} gyors ellenőrzés az alkalmazás saját szabályain.", DevRuns.smoke, onRun = { DevRuns.run(DevRuns.smoke) { DevChecks.smoke() } }) }
    item { DevTestCard("Térképhíd", "Betölti a Leaflet-térképet, és végighívja a natív oldalról használt függvényeket.", DevRuns.map, DevRuns::runMap) { MapBridgeProbe() } }
}

@Composable private fun DevTestCard(title: String, summary: String, run: DevRun, onRun: () -> Unit, extra: @Composable () -> Unit = {}) {
    val results = run.results
    SettingsGroup {
        Column(Modifier.fillMaxWidth().animateContentSize(tween(AppMotion.Reveal, easing = AppMotion.Arrival))) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppLayout.RelatedGap)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppLayout.LabelGap)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (results != null) {
                        val failed = results.count { it.ok == false }
                        Text(listOfNotNull(if (failed == 0) "Minden rendben" else "$failed hiba", run.at?.let { "futtatva ${LogTime.format(Instant.ofEpochMilli(it).atZone(Budapest))}" }).joinToString(" · "),
                            style = MaterialTheme.typography.labelLarge, color = if (failed == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    }
                }
                if (run.running) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 3.dp)
                else FilledTonalButton(onClick = onRun) { Text(if (results == null) "Futtatás" else "Újra") }
            }
            extra()
            results?.forEach { result -> DevDivider(); DevResultRow(result) }
        }
    }
}

@Composable private fun DevResultRow(result: DevCheckResult) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(AppLayout.RelatedGap)) {
        Box(Modifier.padding(top = 1.dp)) { DevStatus(result.ok) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(result.title, style = MaterialTheme.typography.titleSmall)
            SelectionContainer { Text(result.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        result.millis?.let { Text("$it ms", style = MaterialTheme.typography.labelMedium.merge(Tabular), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** A visible, small Leaflet page: the same assembly as the live map, with a NativeMap bridge that only counts calls. */
@SuppressLint("SetJavaScriptEnabled")
@Composable private fun MapBridgeProbe() {
    if (!DevRuns.mapRequested) return
    val callbacks = remember { ConcurrentHashMap<String, Int>() }
    AndroidView(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp).height(160.dp).clip(RoundedCornerShape(16.dp)), factory = { ctx ->
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false; settings.allowContentAccess = false
            settings.userAgentString = "MenetrendGO/${BuildConfig.VERSION_NAME} (Android; https://github.com/matepazy/menetrend-go)"
            fun count(name: String) { callbacks.merge(name, 1, Int::plus) }
            addJavascriptInterface(object {
                @JavascriptInterface fun requestVehiclePaths(json: String) = count("requestVehiclePaths")
                @JavascriptInterface fun locationInView(visible: Boolean) = count("locationInView")
                @JavascriptInterface fun stopViewport(lat: Double, lon: Double, radius: Int) = count("stopViewport")
                @JavascriptInterface fun selectStop(id: String) = count("selectStop")
                @JavascriptInterface fun selectVehicle(id: String) = count("selectVehicle")
            }, "NativeMap")
            val started = System.nanoTime()
            var done = false
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    if (done) return
                    done = true
                    view.evaluateJavascript(DevChecks.mapScript) { json ->
                        // Callbacks posted by the page during the calls arrive on the bridge thread shortly after.
                        Handler(Looper.getMainLooper()).postDelayed({
                            val load = (System.nanoTime() - started) / 1_000_000
                            DevRuns.map.results = listOf(DevCheckResult("Térképoldal betöltése", true, "map.html, leaflet.js, vehicle-icons.js", load)) +
                                DevChecks.mapResults(json ?: "", callbacks.toMap())
                            DevRuns.map.at = System.currentTimeMillis(); DevRuns.map.running = false
                        }, 400)
                    }
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest) = true
            }
            val html = ctx.assets.open("map.html").bufferedReader().use { it.readText() }
                .replace("/* LEAFLET_JS */", ctx.assets.open("leaflet.js").bufferedReader().use { it.readText() })
                .replace("/* LEAFLET_CSS */", ctx.assets.open("leaflet.css").bufferedReader().use { it.readText() })
                .replace("/* VEHICLE_ICONS */", ctx.assets.open("vehicle-icons.js").bufferedReader().use { it.readText() })
            loadDataWithBaseURL("https://menetrendgo.local/", html, "text/html", "utf-8", null)
        }
    }, onRelease = { view -> view.removeJavascriptInterface("NativeMap"); view.destroy(); if (DevRuns.map.running) DevRuns.map.running = false; DevRuns.mapRequested = false })
}

// ---- Hálózati napló ----

internal fun LazyListScope.devNetworkItems(onOpen: (NetLogEntry) -> Unit) {
    item {
        SettingsGroup {
            DevSwitchRow("Rögzítés", "Az utolsó ${NetLogFormat.MAX_ENTRIES} kérés, válasszal együtt. Csak a memóriában marad; kikapcsoláskor törlődik.",
                DevTools.networkLogEnabled, DevTools::chooseNetworkLog)
        }
    }
    val entries = DevTools.log.asReversed()
    if (!DevTools.networkLogEnabled) {
        item { DevNote("Bekapcsolás után minden MÁVPlusz-, utas.hu-, állapotoldal-, frissítés-, menetrend- és fotókérés ide kerül.") }
        return
    }
    if (entries.isEmpty()) {
        item { InfoPanel("Még nincs kérés", "Nyisd meg a térképet vagy tervezz egy utat, és a kérések itt jelennek meg.") }
        return
    }
    item {
        val context = LocalContext.current
        val failed = entries.count { !it.ok }
        val average = entries.map { it.millis }.average().toLong()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${entries.size} kérés · $failed sikertelen · átlag $average ms", Modifier.weight(1f).padding(start = 4.dp),
                style = MaterialTheme.typography.bodyMedium.merge(Tabular), color = MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(onClick = { copy(context, "MenetrendGO hálózati napló", entries.joinToString("\n") { e ->
                "${LogTime.format(Instant.ofEpochMilli(e.time).atZone(Budapest))} ${e.method} ${e.url} → ${e.code ?: e.error} ${e.millis} ms" }) }) {
                Icon(Icons.Outlined.ContentCopy, "Napló másolása")
            }
            IconButton(onClick = DevTools::clearLog) { Icon(Icons.Outlined.DeleteOutline, "Napló törlése", tint = MaterialTheme.colorScheme.error) }
        }
    }
    item {
        SettingsGroup {
            entries.forEachIndexed { i, entry ->
                if (i > 0) DevDivider()
                NetLogRow(entry) { onOpen(entry) }
            }
        }
    }
}

@Composable private fun NetLogRow(entry: NetLogEntry, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Részletek", onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp).heightIn(min = 48.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("${entry.method} ${NetLogFormat.shortUrl(entry.url)}", style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(entry.code?.let { "HTTP $it" } ?: "Sikertelen", "${entry.millis} ms", entry.bytes?.let(NetLogFormat::size),
            LogTime.format(Instant.ofEpochMilli(entry.time).atZone(Budapest)), entry.simulated).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall.merge(Tabular), color = if (entry.ok) colors.onSurfaceVariant else colors.error)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun NetLogSheet(entry: NetLogEntry, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var request by remember(entry) { mutableStateOf(entry.requestBody) }
    var response by remember(entry) { mutableStateOf(entry.responseBody) }
    // JSON is indented off the main thread; anything else stays as it came.
    LaunchedEffect(entry) {
        withContext(Dispatchers.Default) {
            fun pretty(text: String?) = text?.let { t -> runCatching { JSONObject(t).toString(2) }.recoverCatching { JSONArray(t).toString(2) }.getOrDefault(t) }
            val r = pretty(entry.requestBody); val s = pretty(entry.responseBody)
            withContext(Dispatchers.Main) { request = r; response = s }
        }
    }
    AppBottomSheet(onDismissRequest = onDismiss, containerColor = colors.surface) {
        Column(Modifier.fillMaxWidth().heightIn(max = LocalWindowInfo.current.containerDpSize.height * .9f)
            .padding(horizontal = AppLayout.SheetPadding).padding(bottom = AppLayout.SheetPadding)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Kérés részletei", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Bezárás") }
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(AppLayout.ItemGap)) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(AppLayout.LabelGap)) {
                        DevPair("Cím", entry.url)
                        DevPair("Szolgáltató", entry.host.title)
                        DevPair("Eredmény", entry.code?.let { "HTTP $it" } ?: (entry.error ?: "Sikertelen"))
                        DevPair("Idő", "${entry.millis} ms · ${LogTime.format(Instant.ofEpochMilli(entry.time).atZone(Budapest))}")
                        entry.bytes?.let { DevPair("Méret", NetLogFormat.size(it)) }
                        entry.simulated?.let { DevPair("Szimuláció", it) }
                    }
                }
                request?.let { DevBody("Kérés törzse", it) { copy(context, "Kérés", entry.requestBody ?: it) } }
                response?.let { DevBody("Válasz", it) { copy(context, "Válasz", entry.responseBody ?: it) } }
                if (entry.requestBody == null && entry.responseBody == null)
                    DevNote("A törzs nincs rögzítve: a letöltések és képek csak méretükkel kerülnek a naplóba.")
            }
        }
    }
}

@Composable private fun DevPair(key: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppLayout.RelatedGap)) {
        Text(key, Modifier.widthIn(min = 88.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium.merge(Tabular))
    }
}

@Composable private fun DevBody(title: String, text: String, onCopy: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = onCopy) { Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppLayout.CompactGap)); Text("Másolás") }
        }
        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            SelectionContainer {
                Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

// ---- Eszköz és állapot ----

private class DevSection(val title: String, val rows: List<Pair<String, String>>)

private fun yes(value: Boolean) = if (value) "igen" else "nem"

private fun granted(context: Context, permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun diagnostics(context: Context, vm: AppState, fontScale: Float, widthDp: Int, heightDp: Int, density: Float): List<DevSection> {
    val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
    val time = { millis: Long -> ClockFormat.format(Instant.ofEpochMilli(millis).atZone(Budapest)) }
    val power = context.getSystemService(PowerManager::class.java)
    val last = DevTools.lastRequest
    val offlineDir = File(context.filesDir, "offline")
    return listOf(
        DevSection("Alkalmazás", listOfNotNull(
            "Verzió" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            "Build" to (if (BuildConfig.DEBUG) "debug" else "release"),
            "Csomag" to context.packageName,
            info?.let { "Telepítve" to time(it.firstInstallTime) },
            info?.let { "Frissítve" to time(it.lastUpdateTime) },
            "Frissítési csatorna" to (if (vm.updates.channel == "pre-release") "béta" else "stabil"),
            "Alkalmazás ideje" to ClockFormat.format(AppClock.dateTime()),
        )),
        DevSection("Eszköz", listOf(
            "Modell" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Nyelv" to java.util.Locale.getDefault().toLanguageTag(),
            "Kijelző" to "$widthDp × $heightDp dp · ${"%.2f".format(java.util.Locale.ROOT, density)}×",
            "Betűméret" to "${"%.2f".format(java.util.Locale.ROOT, fontScale)}×",
            "Téma" to vm.theme,
        )),
        DevSection("Engedélyek", listOf(
            "Pontos hely" to yes(granted(context, Manifest.permission.ACCESS_FINE_LOCATION)),
            "Közelítő hely" to yes(granted(context, Manifest.permission.ACCESS_COARSE_LOCATION)),
            "Értesítések" to yes(PassNotifications.systemEnabled(context) && (Build.VERSION.SDK_INT < 33 || granted(context, Manifest.permission.POST_NOTIFICATIONS))),
            "Akkumulátor-optimalizálás alól kivéve" to yes(power?.isIgnoringBatteryOptimizations(context.packageName) == true),
        )),
        DevSection("Kapcsolat és adatok", listOfNotNull(
            "Offline mód (kézi)" to yes(OfflineStatus.forced),
            "Eszköz offline" to yes(OfflineStatus.deviceOffline),
            "MÁVPlusz kiesés" to yes(OfflineStatus.providerDown),
            "Forgalomarányos kapcsolat" to yes(OfflineStatus.metered),
            "Állapotoldal" to ServiceStatus.issues.let { if (it.isEmpty()) "nincs bejelentés" else ServiceStatus.headline(it) },
            "Következő állapot-ellenőrzés" to "${ServiceStatus.dueIn() / 1000} s múlva",
            "Kérések indulás óta" to DevTools.requestCount.toString(),
            last?.let { "Utolsó kérés" to "${it.host.title} · ${it.code?.let { c -> "HTTP $c" } ?: "sikertelen"} · ${it.millis} ms" },
            "Szimuláció" to DevTools.settings.summary().ifEmpty { listOf("nincs") }.joinToString(", "),
        )),
        DevSection("Funkciók", listOf(
            "Offline menetrendek" to "${OfflineSchedules.installed.size} db · ${NetLogFormat.size(folderSize(offlineDir))}",
            "Leszállási jelzés (béta)" to yes(vm.journeyTrackingBetaEnabled),
            "Futó követés" to yes(JourneyTracking.saved(context) != null),
            "Bérletek" to vm.passes.size.toString(),
            "Hibanapló" to "${ErrorLog.entries.size} bejegyzés",
        )),
    )
}

internal fun LazyListScope.devDiagnosticsItems(vm: AppState) {
    item {
        val context = LocalContext.current
        val configuration = LocalConfiguration.current
        val density = LocalDensity.current
        var tick by remember { mutableStateOf(0) }
        LaunchedEffect(Unit) { while (true) { delay(2_000); tick++ } }
        val sections = remember(tick, DevTools.settings, OfflineStatus.deviceOffline, OfflineStatus.providerDown) {
            diagnostics(context, vm, density.fontScale, configuration.screenWidthDp, configuration.screenHeightDp, density.density)
        }
        Column(verticalArrangement = Arrangement.spacedBy(AppLayout.ItemGap)) {
            OutlinedButton(onClick = { copy(context, "MenetrendGO diagnosztika", sections.joinToString("\n\n") { s -> s.title + "\n" + s.rows.joinToString("\n") { "${it.first}: ${it.second}" } }) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppLayout.CompactGap)); Text("Összes másolása")
            }
            sections.forEach { section ->
                DevHeading(section.title)
                SettingsGroup {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        section.rows.forEach { (k, v) -> DevPair(k, v) }
                    }
                }
            }
        }
    }
}

// ---- Tárhely és beállítások ----

private fun folderSize(file: File): Long = if (!file.exists()) 0 else if (file.isFile) file.length() else file.listFiles()?.sumOf(::folderSize) ?: 0

internal fun LazyListScope.devStorageItems() {
    item { DevHeading("Tárhely") }
    item { DevStorageGroup() }
    item { DevHeading("Mentett beállítások") }
    item { DevNote("Csak olvasható. A kulcsok és értékek pontosan úgy, ahogy az Android eltárolta őket.") }
    item { DevPrefsGroup() }
}

@Composable private fun DevStorageGroup() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var generation by remember { mutableStateOf(0) }
    val sizes by produceState<List<Pair<String, Long>>?>(null, generation) {
        value = withContext(Dispatchers.IO) {
            listOf("Offline menetrendek" to folderSize(File(context.filesDir, "offline")),
                "Járműfotók" to folderSize(File(context.cacheDir, "fleet-photos")),
                "Teljes gyorsítótár" to folderSize(context.cacheDir),
                "Belső fájlok összesen" to folderSize(context.filesDir),
                "Beállításfájlok" to folderSize(File(context.applicationInfo.dataDir, "shared_prefs")))
        }
    }
    SettingsGroup {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val list = sizes
            if (list == null) Text("Mérés…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else list.forEach { (k, v) -> DevPair(k, NetLogFormat.size(v)) }
        }
        DevDivider()
        SettingsRow("Járműfotók törlése", "Újra letöltődnek, amikor megnyitod őket", onClick = {
            scope.launch {
                withContext(Dispatchers.IO) { File(context.cacheDir, "fleet-photos").listFiles()?.forEach { it.delete() } }
                generation++; toast(context, "Járműfotók törölve")
            }
        })
        SettingsRow("Válasz-gyorsítótár ürítése", "Menetek és járműlisták a memóriában; a következő kérés frissen tölt", onClick = {
            scope.launch { TransitRepository.shared.clearCache(); toast(context, "Gyorsítótár ürítve") }
        })
    }
}

@Composable private fun DevPrefsGroup() {
    val context = LocalContext.current
    val files = remember {
        File(context.applicationInfo.dataDir, "shared_prefs").listFiles { f -> f.name.endsWith(".xml") }?.map { it.name.removeSuffix(".xml") }?.sorted().orEmpty()
    }
    var open by remember { mutableStateOf<String?>(null) }
    if (files.isEmpty()) { InfoPanel("Nincs mentett beállítás", "Az alkalmazás még nem mentett semmit."); return }
    SettingsGroup {
        files.forEachIndexed { i, name ->
            if (i > 0) DevDivider()
            val expanded = open == name
            val entries = remember(name, expanded) {
                if (!expanded) emptyList() else context.getSharedPreferences(name, Context.MODE_PRIVATE).all.toSortedMap().map { (k, v) -> k to v.toString() }
            }
            Column(Modifier.fillMaxWidth().animateContentSize(tween(AppMotion.Reveal, easing = AppMotion.Arrival))) {
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (expanded) "Összecsukás" else "Kibontás") { open = if (expanded) null else name }
                    .semantics { stateDescription = if (expanded) "Kibontva" else "Összecsukva" }
                    .padding(horizontal = 20.dp, vertical = 16.dp).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
                    Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (expanded) {
                    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
                        if (entries.isEmpty()) Text("Üres", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
                                entries.forEach { (k, v) ->
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(k, style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
                                        Text(if (v.length > 600) v.take(600) + "… (${v.length} karakter)" else v, style = MaterialTheme.typography.bodySmall,
                                            fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        TextButton(onClick = { copy(context, name, entries.joinToString("\n") { "${it.first} = ${it.second}" }) }) {
                            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppLayout.CompactGap)); Text("Másolás")
                        }
                    }
                }
            }
        }
    }
}

// ---- Overlays ----

/** Above the navigation: red while any simulation runs, so a fault is never mistaken for a real one; with
 * Hibakereső rétegek on, also the request count, the last request and the offline state. */
@Composable internal fun DevStatusBar(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val simulating = DevTools.settings.active
    val container = if (simulating) colors.errorContainer else colors.surfaceContainerHigh
    val ink = if (simulating) colors.onErrorContainer else colors.onSurface
    GlassSurface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = container, level = GlassLevel.Floating, onClick = onClick) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 10.dp).heightIn(min = 24.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppLayout.RelatedGap)) {
            Icon(Icons.Outlined.BugReport, null, Modifier.size(22.dp), tint = ink)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (simulating) Text("Szimuláció: " + DevTools.settings.summary().joinToString(", "), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (DevTools.overlays) {
                    val last = DevTools.lastRequest
                    Text(listOfNotNull("${DevTools.requestCount} kérés",
                        last?.let { "utolsó: ${it.host.title} ${it.code ?: "hiba"}, ${it.millis} ms" },
                        if (OfflineStatus.active) "offline" else "online").joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall.merge(Tabular), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp), tint = ink.copy(alpha = .75f))
        }
    }
}

/** Identifiers and freshness under a drawer's content when Hibakereső rétegek is on. */
@Composable internal fun DevDataPanel(rows: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    if (!DevTools.overlays) return
    GlassSurface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        SelectionContainer {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(AppLayout.LabelGap)) {
                Text("Hibakereső adatok", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                rows.forEach { (k, v) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
                        Text(k, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(v, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

internal fun vehicleDebugRows(v: Vehicle, nowSeconds: Long = System.currentTimeMillis() / 1000): List<Pair<String, String>> = listOfNotNull(
    "Azonosító" to v.id,
    "Forrás" to listOfNotNull("MÁV".takeIf { v.sources and VehicleSources.MAV != 0 }, "utas.hu".takeIf { v.sources and VehicleSources.UTAS != 0 }).joinToString(" + "),
    "MÁV menet" to (v.mavTripId ?: "nincs"),
    v.utasTrip?.let { "utas.hu menet" to "${it.id} · ${it.serviceDate}" },
    v.positionUpdatedSeconds?.let { "Pozíció kora" to "${nowSeconds - it} s" },
    v.vehicleId.takeIf { it.isNotBlank() }?.let { "Jármű" to it },
    v.uicCode.takeIf { it.isNotBlank() }?.let { "UIC" to it },
)
