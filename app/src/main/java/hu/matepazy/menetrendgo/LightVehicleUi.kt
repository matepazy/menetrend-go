package hu.matepazy.menetrendgo

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The one warm accent of the fényjármű marks: amber-brown on light surfaces, candle yellow on dark ones.
 * It only tints the light-string icon; names and status stay in the theme's ink. */
@Composable internal fun lightAccent(): Color = if (LocalAppDarkTheme.current) Color(0xFFFFC56B) else Color(0xFF9A5B00)

/** Where the claim comes from: the provider's vehicle report, or only MÁV's announced roster. */
internal fun lightEvidence(match: LightMatch): String = when (match.evidence) {
    LightEvidence.Vehicle -> "A jármű élő adata szerint"
    LightEvidence.Notice -> "A MÁV járatközleménye szerint"
    LightEvidence.Roster -> "A MÁV tervezett beosztása szerint"
}

/** A quiet block under a leg or a vehicle heading: the light string, the vehicle's name and how we know.
 * [details] adds what MÁV says about the decoration, for the vehicle drawer. */
@Composable internal fun LightVehicleNote(match: LightMatch, modifier: Modifier = Modifier, details: Boolean = false) {
    val vehicle = match.vehicle
    Row(modifier.fillMaxWidth()
        .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(16.dp))
        .padding(horizontal = AppLayout.RelatedGap, vertical = AppLayout.CompactGap + 2.dp)
        .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(AppLayout.RelatedGap), verticalAlignment = Alignment.Top) {
        Icon(painterResource(R.drawable.ic_light_string), "Fényjármű", Modifier.size(24.dp), tint = lightAccent())
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(vehicle.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            // A confirmed vehicle already shows its reported model and number just above.
            if (details && !match.confirmed && vehicle.kind.isNotBlank()) Text(vehicle.kind, style = MaterialTheme.typography.bodyMedium)
            if (details && vehicle.description.isNotBlank()) Text(vehicle.description, Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (details) lightEvidence(match) else "Ünnepi fényekkel díszített jármű · ${lightEvidence(match).replaceFirstChar(Char::lowercase)}",
                Modifier.padding(top = if (details) 2.dp else 0.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The compact mark on a departure-board card: the light string and the vehicle's name. */
@Composable internal fun LightVehicleMark(match: LightMatch, modifier: Modifier = Modifier) {
    Row(modifier.semantics(mergeDescendants = true) {
            contentDescription = "Fényjármű: ${match.vehicle.name}, ${lightEvidence(match).replaceFirstChar(Char::lowercase)}"
        },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_light_string), null, Modifier.size(18.dp), tint = lightAccent())
        Text(match.vehicle.name, style = MaterialTheme.typography.labelLarge)
    }
}
