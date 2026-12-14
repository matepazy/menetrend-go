package hu.matepazy.menetrendgo

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Stable tab ids of the app's destinations; Több holds the ones that are not in the navigation bar. */
internal object AppTab { const val Plan = 0; const val Map = 1; const val Passes = 2; const val Settings = 3; const val Saved = 4; const val More = 5; const val About = 6; const val Schedules = 7 }

/** The Több destination the user pinned to the navigation bar's third slot, before Több. */
enum class NavPin(val tab: Int?, val label: String) { None(null, "Nincs"), Passes(AppTab.Passes, "Bérletek"), Saved(AppTab.Saved, "Mentett") }

private val CardShape = RoundedCornerShape(28.dp)
private val ShortDate = DateTimeFormatter.ofPattern("MMM d.", Locale.forLanguageTag("hu"))

/** Bérletek summary: how many passes are valid and when the next one runs out. */
internal fun passesSummary(passes: List<Pass>, today: LocalDate): String {
    if (passes.isEmpty()) return "Nincs bérlet"
    val valid = passes.filterNot { it.expires.isBefore(today) }
    val next = valid.minOfOrNull { it.expires } ?: return "Nincs érvényes bérlet"
    val ends = when (next) { today -> "ma"; today.plusDays(1) -> "holnap"; else -> next.format(ShortDate) }
    return "${valid.size} érvényes · lejár: $ends"
}

/** Mentett summary in the Mentett page's own words. */
internal fun savedSummary(journeys: Int, routes: Int) = listOfNotNull(journeys.takeIf { it > 0 }?.let { "$it utazás" },
    routes.takeIf { it > 0 }?.let { "$it útvonal" }).joinToString(" · ").ifEmpty { "Még üres" }

/**
 * Több: everything outside planning and the map as a grid of cards. Bérletek and Mentett share the first row and can
 * be pinned to the navigation bar; Beállítások and Menetrendek span the next two; Az appról and Hibabejelentés are compact inline cards.
 */
@Composable fun MoreScreen(vm: AppState, open: (Int) -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val dark = LocalAppDarkTheme.current
    var reportUnavailable by remember { mutableStateOf(false) }
    val today = LocalDate.now(Budapest)
    val largeFont = LocalDensity.current.fontScale > 1.15f
    LazyColumn(Modifier.fillMaxSize(), contentPadding = screenContentPadding(), verticalArrangement = Arrangement.spacedBy(AppLayout.RelatedGap)) {
        item { PageTitle("Több") }
        item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(AppLayout.RelatedGap)) {
                listOf(NavPin.Passes to Icons.Outlined.CreditCard, NavPin.Saved to Icons.Outlined.BookmarkBorder).forEach { (pin, icon) ->
                    val summary = if (pin == NavPin.Passes) passesSummary(vm.passes, today) else savedSummary(vm.savedJourneys.size, vm.savedSearches.size)
                    MoreCard(pin.label, icon, summary, Modifier.weight(1f).fillMaxHeight(), onClick = { open(pin.tab!!) }) {
                        val pinned = vm.navPinned == pin
                        IconToggleButton(pinned, onCheckedChange = { vm.chooseNavPinned(if (it) pin else NavPin.None) }) {
                            Icon(if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                if (pinned) "${pin.label} levétele a navigációs sávról" else "${pin.label} kitűzése a navigációs sávra",
                                Modifier.size(20.dp), tint = if (pinned) colors.primary else colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        item { MoreCard("Beállítások", Icons.Outlined.Settings, "Megjelenés, értesítések, élő adatok", Modifier.fillMaxWidth(), onClick = { open(AppTab.Settings) }) }
        item { MoreCard("Menetrendek", Icons.Outlined.DownloadForOffline, offlineSummary(), Modifier.fillMaxWidth(), onClick = { open(AppTab.Schedules) }) }
        item {
            val about: @Composable (Modifier) -> Unit = { MoreInlineCard("Az appról", Icons.Outlined.Info, it) { open(AppTab.About) } }
            val report: @Composable (Modifier) -> Unit = { MoreInlineCard("Hibabejelentés", Icons.Outlined.BugReport, it) {
                reportUnavailable = !openInAppBrowser(context, ErrorReport.uri(context, vm).toString(), dark, colors.surface)
            } }
            // Enlarged text would split "Hibabejelentés" mid-word in a half-width card, so the pair stacks instead.
            if (largeFont) Column(verticalArrangement = Arrangement.spacedBy(AppLayout.RelatedGap)) { about(Modifier.fillMaxWidth()); report(Modifier.fillMaxWidth()) }
            else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(AppLayout.RelatedGap)) {
                about(Modifier.weight(1f).fillMaxHeight()); report(Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
    if (reportUnavailable) BrowserUnavailableDialog("A hibabejelentő megnyitásához engedélyezz vagy telepíts egy böngészőt.") { reportUnavailable = false }
}

/** A Több card with its icon above the title and an optional light subtitle; [corner] sits in the top-right corner. */
@Composable private fun MoreCard(title: String, icon: ImageVector, subtitle: String?, modifier: Modifier, onClick: () -> Unit,
    corner: (@Composable () -> Unit)? = null) {
    GlassSurface(modifier, shape = CardShape, onClick = onClick) {
        Box {
            Column(Modifier.fillMaxWidth().padding(AppLayout.PanelPadding), verticalArrangement = Arrangement.spacedBy(AppLayout.LabelGap)) {
                Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Spacer(Modifier.height(AppLayout.CompactGap))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (corner != null) Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { corner() }
        }
    }
}

/** A compact Több card: icon and title on one line. */
@Composable private fun MoreInlineCard(title: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    GlassSurface(modifier, shape = CardShape, onClick = onClick) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = AppLayout.PanelPadding, vertical = AppLayout.ItemGap),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppLayout.RelatedGap)) {
            Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}
