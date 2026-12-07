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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** A quiet block under a vehicle heading, the same shape as the fényjármű note: the app's own
 * contactless-card mark in the primary colour, the fare system's name and what it lets the rider do. */
@Composable internal fun PayAndGoNote(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth()
        .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(16.dp))
        .padding(horizontal = AppLayout.RelatedGap, vertical = AppLayout.CompactGap + 2.dp)
        .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(AppLayout.RelatedGap), verticalAlignment = Alignment.Top) {
        Icon(painterResource(R.drawable.ic_pay_and_go), "Bankkártyás fizetés", Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Pay&Go", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text("A járművön érintéses bankkártyával is fizethetsz.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
