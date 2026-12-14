package hu.matepazy.menetrendgo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Light red for an outage that breaks planning, the caution yellow for one that only touches a side feature, blue for maintenance. */
private data class StatusTone(val container: Color, val ink: Color)

@Composable private fun statusTone(severity: StatusSeverity): StatusTone {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    return when (severity) {
        StatusSeverity.Major -> if (dark) StatusTone(Color(0xFF4A2220), Color(0xFFFFDAD6)) else StatusTone(Color(0xFFFFE1DD), Color(0xFF6B0F0A))
        StatusSeverity.Minor -> if (dark) StatusTone(Color(0xFF3B3218), Color(0xFFF3E2A6)) else StatusTone(Color(0xFFFFF3C4), Color(0xFF4D3B00))
        StatusSeverity.Maintenance -> if (dark) StatusTone(Color(0xFF1B3047), Color(0xFFD3E4FF)) else StatusTone(Color(0xFFDCEBFF), Color(0xFF0B3A66))
    }
}

private fun StatusSeverity.icon(): ImageVector = when (this) {
    StatusSeverity.Major -> Icons.Outlined.ErrorOutline
    StatusSeverity.Minor -> Icons.Outlined.WarningAmber
    StatusSeverity.Maintenance -> Icons.Outlined.Construction
}

private fun StatusIssue.icon(): ImageVector = when {
    service != null -> service.icon()
    maintenance -> Icons.Outlined.Construction
    else -> Icons.Outlined.Campaign
}

private fun StatusService.icon(): ImageVector = when (this) {
    StatusService.Mav -> Icons.Outlined.Train
    StatusService.Utas -> Icons.Outlined.DirectionsBus
    StatusService.Transitous -> Icons.Outlined.Download
    StatusService.Reports -> Icons.Outlined.BugReport
}

/** The Offline mód pill's sibling, tinted by severity: something on status.matepazy.com is down, disrupted or in maintenance. */
@Composable internal fun ServiceStatusBar(issues: List<StatusIssue>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val severity = ServiceStatus.severity(issues)
    val tone = statusTone(severity)
    GlassSurface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = tone.container, level = GlassLevel.Floating, onClick = onClick) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp).heightIn(min = 24.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppLayout.RelatedGap)) {
            Icon(severity.icon(), null, Modifier.size(22.dp), tint = tone.ink)
            Text(ServiceStatus.headline(issues), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                color = tone.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp), tint = tone.ink.copy(alpha = .75f))
        }
    }
}

/** Which services are affected and what that means in the app, with the way to the full status page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ServiceStatusDrawer(issues: List<StatusIssue>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    AppBottomSheet(onDismissRequest = onDismiss, containerColor = colors.surface) {
        Column(Modifier.fillMaxWidth().heightIn(max = LocalWindowInfo.current.containerDpSize.height * .9f)
            .padding(horizontal = AppLayout.SheetPadding).padding(bottom = AppLayout.SheetPadding)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(AppLayout.ItemGap)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (issues.all { it.maintenance }) "Karbantartás" else "Szolgáltatászavar", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Bezárás") }
                }
                Text(if (issues.all { it.maintenance }) "Az alkalmazás által használt szolgáltatásokon karbantartás zajlik. A sáv eltűnik, amint véget ér."
                    else "Az alkalmazás által használt szolgáltatások közül most nem működik minden. A sáv eltűnik, amint helyreállnak.",
                    style = MaterialTheme.typography.bodyLarge)
                issues.forEach { issue -> IssueRow(issue) }
            }
            Spacer(Modifier.height(AppLayout.ItemGap))
            GlassButton(onClick = { openInAppBrowser(context, StatusPageUrl, dark, colors.surface) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
                Text("Státuszoldal megnyitása", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable private fun IssueRow(issue: StatusIssue) {
    val tone = statusTone(issue.severity)
    val service = issue.service
    Row(horizontalArrangement = Arrangement.spacedBy(AppLayout.ItemGap), verticalAlignment = Alignment.Top) {
        Surface(shape = MaterialTheme.shapes.small, color = tone.container, contentColor = tone.ink, modifier = Modifier.size(40.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(issue.icon(), null, Modifier.size(22.dp)) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(issue.title ?: service?.title.orEmpty(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            val detail = when {
                service != null -> when {
                    issue.maintenance -> "Karbantartás alatt. ${service.effect}"
                    issue.severity == StatusSeverity.Minor && service == StatusService.Mav -> "Akadozik. ${service.effect}"
                    else -> "Nem elérhető. ${service.effect}"
                }
                else -> issue.text
            }
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // A page note names its services by the app's own words, so the rider sees what it touches.
            if (service == null && issue.services.isNotEmpty()) Text("Érinti: " + issue.services.joinToString(", ") { it.title },
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
