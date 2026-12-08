package hu.matepazy.menetrendgo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.format.DateTimeFormatter

private val EntryTime = DateTimeFormatter.ofPattern("MM.dd. HH:mm:ss")
// Share sheets pass text through one Binder transaction; the newest entries are the useful ones.
private const val SHARE_CHARS = 100_000

/** Fejlesztői beállítások › Hibanapló: the stored failures, newest first, with copy, share and clear. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ErrorLogSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val entries = ErrorLog.entries.asReversed()
    var copied by remember(entries) { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    AppBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.94f).padding(horizontal = AppLayout.SheetPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Hibanapló", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Hibanapló bezárása") }
            }
            Text("Az összeomlások és a sikertelen betöltések, legfeljebb ${ErrorLogFormat.MAX_ENTRIES} bejegyzés. A napló csak ezen az eszközön marad; a Hibát észleltem gomb a legutóbbiakat csatolja a bejelentéshez, ahol el is távolíthatod őket.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (entries.isEmpty()) {
                InfoPanel("Nincs rögzített hiba", "Ha egy betöltés nem sikerül vagy az alkalmazás leáll, a részletek ide kerülnek.")
                return@Column
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
                TextButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("MenetrendGO hibanapló", ErrorLog.text()))
                    copied = true
                }) {
                    Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppLayout.CompactGap))
                    Text(if (copied) "Másolva" else "Másolás")
                }
                TextButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, "MenetrendGO ${BuildConfig.VERSION_NAME} hibanapló")
                        .putExtra(Intent.EXTRA_TEXT, ErrorLogFormat.tail(ErrorLog.entries, SHARE_CHARS))
                    context.startActivity(Intent.createChooser(send, "Hibanapló megosztása"))
                }) {
                    Icon(Icons.Outlined.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppLayout.CompactGap))
                    Text("Megosztás")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { confirmClear = true }, colors = ButtonDefaults.textButtonColors(contentColor = colors.error)) {
                    Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppLayout.CompactGap))
                    Text("Törlés")
                }
            }
            GlassSurface(Modifier.fillMaxWidth().weight(1f, fill = false), shape = RoundedCornerShape(28.dp)) {
                LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = AppLayout.CompactGap)) {
                    itemsIndexed(entries, key = { i, e -> "${e.time}-${entries.size - i}" }) { i, entry ->
                        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = colors.outlineVariant)
                        ErrorLogRow(entry)
                    }
                }
            }
            Spacer(Modifier.height(AppLayout.CompactGap))
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Törlöd a hibanaplót?") },
        text = { Text("Mind a(z) ${entries.size} bejegyzés végleg törlődik erről az eszközről.") },
        confirmButton = { TextButton(onClick = { ErrorLog.clear(); confirmClear = false }, colors = ButtonDefaults.textButtonColors(contentColor = colors.error)) { Text("Törlés") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Mégse") } },
    )
}

/** One entry: time, source and message; tapping reveals the selectable stack trace. */
@Composable private fun ErrorLogRow(entry: ErrorLogEntry) {
    val colors = MaterialTheme.colorScheme
    var open by remember(entry) { mutableStateOf(false) }
    val time = EntryTime.format(Instant.ofEpochMilli(entry.time).atZone(Budapest))
    Column(
        Modifier.fillMaxWidth()
            .then(if (entry.trace != null) Modifier.clickable(role = Role.Button, onClickLabel = if (open) "Részletek elrejtése" else "Részletek") { open = !open }
                .semantics { stateDescription = if (open) "Kibontva" else "Összecsukva" } else Modifier)
            .animateContentSize(tween(AppMotion.Reveal, easing = AppMotion.Arrival))
            .padding(horizontal = 20.dp, vertical = 12.dp).heightIn(min = 48.dp),
        verticalArrangement = Arrangement.spacedBy(AppLayout.LabelGap)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
            Text(entry.source, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                color = if (entry.crash) colors.error else colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (entry.trace != null) Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        }
        Text(listOfNotNull(if (entry.crash) "Összeomlás" else null, time, if (entry.count > 1) "${entry.count}×" else null).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = if (entry.crash) colors.error else colors.onSurfaceVariant)
        Text(entry.message, style = MaterialTheme.typography.bodyMedium)
        if (open && entry.trace != null) SelectionContainer {
            Text(entry.trace, Modifier.padding(top = AppLayout.LabelGap), style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace, color = colors.onSurfaceVariant)
        }
    }
}
