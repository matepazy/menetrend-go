package hu.matepazy.menetrendgo

import androidx.compose.ui.draw.clip
import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

private enum class SettingsPage(val title: String) {
    Home("Beállítások"), Appearance("Megjelenés"), Notifications("Értesítések"),
    Updates("Frissítések"), DataSources("Adatforrások kezelése"), Offline("Offline menetrendek"), Extras("Kiegészítő funkciók"), Developer("Fejlesztői beállítások"),
    Legal("Jogi nyilatkozatok"), OpenSource("Nyílt forráskódú licencek");

    val parent: SettingsPage get() = if (this == OpenSource) Legal else Home
}

private enum class Replay(val title: String, val summary: String) {
    Onboarding("Onboarding", "Az üdvözlő utazás az alkalmazás funkcióin át"),
    OfflineSchedules("Offline menetrendek", "A frissítés bemutatója"),
}

@Composable fun SettingsScreen(vm: AppState, onWrapped: (() -> Unit)? = null) {
    var route by rememberSaveable { mutableStateOf(SettingsPage.Home.name) }
    // The navigation long-press menu can ask for a sub-page (Kiegészítő funkciók).
    vm.settingsRequest?.let { request -> route = request; SideEffect { vm.settingsRequest = null } }
    val page = SettingsPage.entries.firstOrNull { it.name == route } ?: SettingsPage.Home
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var notificationsEnabled by remember { mutableStateOf(PassNotifications.systemEnabled(context)) }
    DisposableEffect(owner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsEnabled = PassNotifications.systemEnabled(context)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    PredictiveBackPane(
        enabled = page != SettingsPage.Home,
        onBack = { route = page.parent.name },
        preview = { SettingsContent(vm, page.parent, notificationsEnabled, onWrapped) {} }
    ) {
        SettingsContent(vm, page, notificationsEnabled, onWrapped) { route = it.name }
    }
}

@Composable private fun SettingsContent(
    vm: AppState,
    page: SettingsPage,
    notificationsEnabled: Boolean,
    onWrapped: (() -> Unit)? = null,
    navigate: (SettingsPage) -> Unit
) {
    val context = LocalContext.current
    var developerUnlockTaps by rememberSaveable { mutableIntStateOf(0) }
    var legalDoc by rememberSaveable { mutableStateOf<LegalDoc?>(null) }
    legalDoc?.let { LegalDocumentDrawer(it, onDismiss = { legalDoc = null }) }
    var notice by remember { mutableStateOf<OpenSourceNotice?>(null) }
    notice?.let { OpenSourceNoticeDrawer(it, onDismiss = { notice = null }) }
    var replayMenu by rememberSaveable { mutableStateOf(false) }
    var errorLogOpen by rememberSaveable { mutableStateOf(false) }
    if (page == SettingsPage.Developer && errorLogOpen) ErrorLogSheet(onDismiss = { errorLogOpen = false })
    var replay by rememberSaveable { mutableStateOf<Replay?>(null) }
    if (page == SettingsPage.Developer) {
        if (replayMenu) ReplayDrawer(onDismiss = { replayMenu = false }) {
            replayMenu = false
            replay = it
        }
        val closeReplay = { replay = null }
        when (replay) {
            Replay.Onboarding -> IntroWindow(onDismiss = closeReplay) {
                OnboardingFlow(vm.termsAccepted, onReplayDismiss = closeReplay, onFinish = closeReplay)
            }
            Replay.OfflineSchedules -> OfflineSchedulesIntro(closeReplay)
            null -> Unit
        }
    }
    val offlineCatalog = rememberOfflineCatalog(page == SettingsPage.Offline)
    val dark = LocalAppDarkTheme.current
    val toolbar = MaterialTheme.colorScheme.surface
    // Each destination owns its scroll position, including the parent in a Back preview.
    key(page) {
        val listState = rememberLazyListState()
        LazyColumn(
            modifier = Modifier.fillMaxSize(), state = listState,
            contentPadding = screenContentPadding(),
            verticalArrangement = Arrangement.spacedBy(AppLayout.ItemGap)
        ) {
            item { PageTitle(page.title, back = if (page == SettingsPage.Home) null else ({ navigate(page.parent) })) }
            when (page) {
                SettingsPage.Home -> {
                    item {
                        SettingsGroup {
                            SettingsRow("Megjelenés", themeLabel(vm.theme), onClick = { navigate(SettingsPage.Appearance) })
                            SettingsRow("Értesítések", if (!notificationsEnabled) "Kikapcsolva az Androidban" else if (vm.passesEnabled) "${vm.passReminders.size} / ${PassReminder.entries.size} emlékeztető bekapcsolva" else if (OfflineExpiryNotifications.enabled) "Offline menetrendek lejárata bekapcsolva" else "Android értesítésbeállítások", onClick = { navigate(SettingsPage.Notifications) })
                            SettingsRow("Frissítések", if (vm.updates.enabled) "Automatikus ellenőrzés bekapcsolva" else "Kézi ellenőrzés", onClick = { navigate(SettingsPage.Updates) })
                            SettingsRow("Adatforrások kezelése", vm.dataSourceMode.title, onClick = { navigate(SettingsPage.DataSources) })
                            SettingsRow("Offline menetrendek", offlineSummary(), onClick = { navigate(SettingsPage.Offline) })
                            SettingsRow("Kiegészítő funkciók", vm.extraFeaturesSummary, onClick = { navigate(SettingsPage.Extras) })
                            if (onWrapped != null) SettingsRow(WrappedTitle, "A MÁV-csoport éve számokban", onClick = onWrapped)
                        }
                    }
                    item {
                        SettingsGroup {
                            SettingsRow(SettingsPage.Legal.title, onClick = { navigate(SettingsPage.Legal) })
                        }
                    }
                    if (vm.developerSettingsUnlocked) item {
                        SettingsGroup {
                            SettingsRow("Fejlesztői beállítások", onClick = { navigate(SettingsPage.Developer) })
                        }
                    }
                    item {
                        // Five taps on the app name unlock the developer settings.
                        SettingsFooter(reportUrl = { ErrorReport.uri(context, vm).toString() }, onNameTap = if (vm.developerSettingsUnlocked) null else ({
                            developerUnlockTaps++
                            if (developerUnlockTaps >= 5) {
                                vm.unlockDeveloperSettings()
                                Toast.makeText(context, "Fejlesztői beállítások engedélyezve", Toast.LENGTH_SHORT).show()
                            }
                        }))
                    }
                }
                SettingsPage.Extras -> {
                    item {
                        SettingsGroup {
                            Row(
                                Modifier.fillMaxWidth().toggleable(vm.savedEnabled, role = Role.Switch, onValueChange = vm::chooseSavedEnabled).padding(AppLayout.PanelPadding),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppLayout.ItemGap)
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
                                    Text("Mentett utazások", style = MaterialTheme.typography.titleMedium)
                                    Text("Adott napi járatok mentése névvel és megjegyzéssel. Bekapcsolva megjelenik a Mentett menüpont, és az utazás részleteinél könyvjelzővel menthetsz. Kikapcsolva a mentett utazásaid megmaradnak.",
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(checked = vm.savedEnabled, onCheckedChange = null)
                            }
                        }
                    }
                    item {
                        SettingsGroup {
                            Row(
                                Modifier.fillMaxWidth().toggleable(vm.journeyTrackingBetaEnabled, role = Role.Switch, onValueChange = vm::chooseJourneyTrackingBeta).padding(AppLayout.PanelPadding),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Leszállási jelzés (béta)", style = MaterialTheme.typography.titleMedium)
                                    Text("Kísérleti leszállási figyelmeztetés. Bekapcsolva csengő jelenik meg a leszállóhelyek mellett. Kikapcsoláskor az aktív jelzés is leáll.",
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(checked = vm.journeyTrackingBetaEnabled, onCheckedChange = null)
                            }
                        }
                    }
                    item {
                        SettingsGroup {
                            Row(
                                Modifier.fillMaxWidth().toggleable(vm.passesEnabled, role = Role.Switch, onValueChange = vm::choosePassesEnabled).padding(AppLayout.PanelPadding),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppLayout.ItemGap)
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
                                    Text("Bérletek", style = MaterialTheme.typography.titleMedium)
                                    Text("Bérleteid érvényességének nyilvántartása és lejárati emlékeztetők. Bekapcsolva a Bérletek menüpont megjelenik a navigációban. Kikapcsolva a mentett bérleteid megmaradnak, az emlékeztetők szünetelnek.",
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(checked = vm.passesEnabled, onCheckedChange = null)
                            }
                        }
                    }
                    item {
                        SettingsGroup {
                            Row(
                                Modifier.fillMaxWidth().toggleable(vm.shakeToReport, role = Role.Switch, onValueChange = vm::chooseShakeToReport).padding(AppLayout.PanelPadding),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppLayout.ItemGap)
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
                                    Text("Rázás hibabejelentéshez", style = MaterialTheme.typography.titleMedium)
                                    Text("Ha hibát látsz, rázd meg a telefont, és bejelentheted. Előtte mindig rákérdez, így véletlenül nem küldesz semmit.",
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(checked = vm.shakeToReport, onCheckedChange = null)
                            }
                        }
                    }
                }
                SettingsPage.Updates -> {
                    item { Column(verticalArrangement = Arrangement.spacedBy(AppLayout.ItemGap)) { UpdateSettings(vm.updates) } }
                }
                SettingsPage.DataSources -> {
                    item { RapidRefreshSetting(vm.rapidRefresh, vm::chooseRapidRefresh) }
                    item {
                        SettingsGroup {
                            val pill = rememberLiquidSelection(DataSourceMode.entries.indexOf(vm.dataSourceMode), vertical = true)
                            Column(Modifier.selectableGroup().padding(4.dp).liquidSelectionHost(pill, MaterialTheme.colorScheme.primaryContainer.copy(alpha = .65f), 24.dp, tone = pillGlassTone())) {
                                DataSourceMode.entries.forEachIndexed { index, mode ->
                                    Row(
                                        Modifier.fillMaxWidth().liquidOption(pill, index).clip(RoundedCornerShape(24.dp)).selectable(vm.dataSourceMode == mode, interactionSource = null, indication = null, role = Role.RadioButton, onClick = { vm.chooseDataSourceMode(mode) })
                                            .padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 48.dp),
                                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(mode.title, style = MaterialTheme.typography.bodyLarge)
                                            Text(mode.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        RadioButton(selected = vm.dataSourceMode == mode, onClick = null)
                                    }
                                }
                            }
                        }
                    }
                    item { SettingsNote("Az adatforrás az élő térkép járműveire és menetrendjeire vonatkozik. Aggregált módban az utas.hu-n megjelenő járművek menetrendje az utas.hu-ról is betölthető. Az útvonaltervezés és a megállóhelyi indulások adatait a MÁVPlusz adja; ha nem érhető el, a letöltött offline menetrendek veszik át.") }
                }
                SettingsPage.Offline -> offlineScheduleItems(offlineCatalog, context) {
                    openInAppBrowser(context, OfflineFeedCatalog.SOURCES_PAGE, dark, toolbar)
                }
                SettingsPage.Appearance -> {
                    item {
                        SettingsGroup {
                            val themes = listOf("system", "light", "dark", "oled")
                            val pill = rememberLiquidSelection(themes.indexOf(vm.theme), vertical = true)
                            Column(Modifier.selectableGroup().padding(4.dp).liquidSelectionHost(pill, MaterialTheme.colorScheme.primaryContainer.copy(alpha = .65f), 24.dp, tone = pillGlassTone())) {
                                themes.forEachIndexed { index, value ->
                                    Row(
                                        Modifier.fillMaxWidth().liquidOption(pill, index).clip(RoundedCornerShape(24.dp)).selectable(vm.theme == value, interactionSource = null, indication = null, role = Role.RadioButton, onClick = { vm.chooseTheme(value) })
                                            .padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 48.dp),
                                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
                                    ) {
                                        Text(themeLabel(value), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                        RadioButton(selected = vm.theme == value, onClick = null)
                                    }
                                }
                            }
                        }
                    }
                    item { SettingsNote("A Rendszer szerint beállítás az Android világos vagy sötét megjelenését követi. Az OLED sötét mód tiszta fekete hátteret használ.") }
                    item { SettingsGroup { NavigationSwitches(vm, heading = true) } }
                    item { SettingsNote("A navigációs sávot hosszan nyomva is szerkesztheted.") }
                }
                SettingsPage.Notifications -> {
                    if (vm.passesEnabled) item {
                        SettingsGroup {
                            Column(Modifier.padding(AppLayout.PanelPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Bérlet-emlékeztetők", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("Értesítés 9 órakor.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            PassReminder.entries.forEach { reminder ->
                                HorizontalDivider(Modifier.padding(horizontal = AppLayout.PanelPadding), color = MaterialTheme.colorScheme.outlineVariant)
                                PassReminderSwitch(reminder, reminder in vm.passReminders) { vm.choosePassReminder(reminder, it) }
                            }
                        }
                    }
                    item { OfflineExpirySetting() }
                    item {
                        SettingsGroup {
                            if (!notificationsEnabled) {
                                Column(Modifier.padding(start = AppLayout.PanelPadding, end = AppLayout.PanelPadding, top = AppLayout.PanelPadding), verticalArrangement = Arrangement.spacedBy(AppLayout.LabelGap)) {
                                    Text("Az értesítések ki vannak kapcsolva", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text("A választásaidat megőrizzük.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            SettingsRow(if (notificationsEnabled) "Android értesítésbeállítások" else "Beállítások megnyitása", external = true, onClick = {
                                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                            })
                        }
                    }
                    item { SettingsNote("Az Android energiatakarékossága késleltetheti az értesítéseket.") }
                }
                SettingsPage.Legal -> {
                    item {
                        SettingsGroup {
                            LegalDoc.entries.forEach { doc -> SettingsRow(doc.title, doc.summary, onClick = { legalDoc = doc }) }
                            SettingsRow(SettingsPage.OpenSource.title, "${openSourceNotices.size} csomag", onClick = { navigate(SettingsPage.OpenSource) })
                        }
                    }
                }
                SettingsPage.OpenSource -> {
                    item { SettingsNote("Az alkalmazás az alábbi nyílt forráskódú szoftvereket és adatokat használja. Koppints egy elemre a licenc szövegéért.") }
                    item {
                        SettingsGroup {
                            openSourceNotices.forEach { n -> SettingsRow(n.name, "${n.license} · ${n.author}", onClick = { notice = n }) }
                        }
                    }
                }
                SettingsPage.Developer -> {
                    item {
                        SettingsGroup {
                            Row(
                                Modifier.fillMaxWidth().toggleable(vm.showRawGraphQl, role = Role.Switch, onValueChange = vm::chooseRawGraphQl).padding(AppLayout.PanelPadding),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Nyers GraphQL adatok", style = MaterialTheme.typography.titleMedium)
                                    Text("Az utazás részleteinél megjelenik a Nyers adatok menüpont.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(checked = vm.showRawGraphQl, onCheckedChange = null)
                            }
                        }
                    }
                    item {
                        SettingsGroup {
                            Row(
                                Modifier.fillMaxWidth().toggleable(vm.customMapEnabled, role = Role.Switch, onValueChange = vm::chooseCustomMapEnabled).padding(AppLayout.PanelPadding),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Saját térkép URL", style = MaterialTheme.typography.titleMedium)
                                    Text("Egyéni csempeforrás megadása a Térképtípus fiókban. Kikapcsolva az Alap térképre vált, ha saját forrást használsz.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(checked = vm.customMapEnabled, onCheckedChange = null)
                            }
                        }
                    }
                    item {
                        SettingsGroup {
                            val count = ErrorLog.entries.size
                            SettingsRow("Hibanapló", if (count == 0) "Nincs rögzített hiba" else "$count bejegyzés", onClick = { errorLogOpen = true })
                            SettingsRow("Újrajátszás", onClick = { replayMenu = true })
                        }
                    }
                    item { SettingsNote("OTP GraphQL · HTTPS. Az adatfeldolgozás és a gyorsítótár ezen az eszközön fut. Nincs külön MenetrendGO-kiszolgáló.") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun ReplayDrawer(onDismiss: () -> Unit, onReplay: (Replay) -> Unit) {
    AppBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        LazyColumn(contentPadding = PaddingValues(start = AppLayout.SheetPadding, end = AppLayout.SheetPadding,
            bottom = AppLayout.SheetPadding), verticalArrangement = Arrangement.spacedBy(AppLayout.ItemGap)) {
            item { PageTitle("Újrajátszás") }
            item {
                SettingsGroup {
                    Replay.entries.forEach { replay ->
                        SettingsRow(replay.title, replay.summary, onClick = { onReplay(replay) })
                    }
                }
            }
        }
    }
}

/** Offline menetrendek lejárata: one grouped notification when downloaded timetables run out. Turning it on asks for
 * the Android notification permission where needed. */
@Composable private fun OfflineExpirySetting() {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    SettingsGroup {
        Row(
            Modifier.fillMaxWidth().toggleable(OfflineExpiryNotifications.enabled, role = Role.Switch, onValueChange = { on ->
                OfflineExpiryNotifications.choose(context, on)
                if (on && Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }).padding(AppLayout.PanelPadding),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Offline menetrendek lejárata", style = MaterialTheme.typography.titleMedium)
                Text("Reggel 9 körül szólunk, ha egy letöltött menetrend 3 napon belül lejár, vagy már lejárt. Több menetrendről egy közös értesítés érkezik.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = OfflineExpiryNotifications.enabled, onCheckedChange = null)
        }
    }
}

@Composable internal fun PassReminderSwitch(reminder: PassReminder, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = AppLayout.PanelPadding, vertical = AppLayout.RelatedGap).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppLayout.ItemGap)
    ) {
        Text(reminder.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Switch(checked = checked, onCheckedChange = null)
    }
}

private fun themeLabel(value: String) = when (value) {
    "light" -> "Világos"
    "dark" -> "Sötét"
    "oled" -> "OLED sötét"
    else -> "Rendszer szerint"
}

@Composable internal fun RapidRefreshSetting(enabled: Boolean, onChange: (Boolean) -> Unit) {
    SettingsGroup {
        Row(
            Modifier.fillMaxWidth().toggleable(enabled, role = Role.Switch, onValueChange = onChange)
                .padding(AppLayout.PanelPadding),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Gyors frissítés", style = MaterialTheme.typography.titleMedium)
                Text("A térképek alapból 30, bekapcsolva 15 másodpercenként frissülnek. Az indulások és az utazás részletei alapból 75, bekapcsolva 30 másodpercenként frissülnek.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = enabled, onCheckedChange = null)
        }
    }
}

@Composable internal fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
        Column(content = content)
    }
}

@Composable internal fun SettingsRow(title: String, summary: String? = null, external: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppLayout.LabelGap)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(if (external) Icons.Outlined.OpenInNew else Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun SettingsNote(text: String) {
    Text(text, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

