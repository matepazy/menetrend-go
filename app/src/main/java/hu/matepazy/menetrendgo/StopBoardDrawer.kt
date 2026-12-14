package hu.matepazy.menetrendgo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun StopBoardDrawer(station: Station, dismiss: () -> Unit,
    fetch: (suspend (String) -> List<StopDeparture>)? = null,
    fetchTrip: (suspend (String, String) -> Trip)? = null,
    liveVehicles: List<Vehicle> = emptyList(),
    showVehicleOnMap: ((Vehicle, String) -> Unit)? = null) {
    val context = LocalContext.current
    val dark = LocalAppDarkTheme.current
    val colorContext = remember(context, dark) {
        departureThemeContext(context, dark)
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val client = TransitRepository.shared
    var departures by remember(station.id) { mutableStateOf<List<StopDeparture>>(emptyList()) }
    var updated by remember(station.id) { mutableLongStateOf(0) }
    var error by remember(station.id) { mutableStateOf<String?>(null) }
    var loading by remember(station.id) { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    var pinMessage by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var selectedDeparture by remember(station.id) { mutableStateOf<StopDeparture?>(null) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { now = System.currentTimeMillis(); delay(1000) }
        }
    }
    LaunchedEffect(station.id, refresh, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                loading = true
                try {
                    departures = fetch?.invoke(station.id) ?: client.stopDepartures(station.id, station = station)
                    updated = System.currentTimeMillis()
                    error = null
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { ErrorLog.error("Megállói indulások", e); error = e.message ?: "Az indulások nem tölthetők be." }
                finally { loading = false }
                delay(30_000)
            }
        }
    }
    AppBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding(), contentPadding = PaddingValues(horizontal = AppLayout.SheetPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Row(verticalAlignment = Alignment.Top) {
                    Text(station.name, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    IconButton(onClick = dismiss) { Icon(Icons.Outlined.Close, "Indulási tábla bezárása") }
                }
                if (station.platform.isNotBlank()) Text("Vágány / kocsiállás: ${station.platform}", style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Indulási tábla", style = MaterialTheme.typography.titleMedium)
                        Text(when {
                                updated == 0L -> "Indulások betöltése"
                                departures.all { it.offline } -> "Offline menetrend szerint · a MÁV most nem érhető el"
                                departures.any { it.offline } -> "Frissítve ${updateAge(updated, now)} · egyes járatok offline menetrend szerint"
                                else -> "Frissítve ${updateAge(updated, now)}"
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { refresh++ }, enabled = !loading) { Icon(Icons.Outlined.Refresh, "Indulások frissítése") }
                }
                FilledTonalButton(onClick = { pinMessage = StopBoardWidget.requestPin(context, station) }, modifier = Modifier.fillMaxWidth(), border = glassBorder(controlGlassTone())) {
                    Icon(Icons.Outlined.Widgets, null); Spacer(Modifier.width(8.dp)); Text("Widget a kezdőképernyőre")
                }
                pinMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            if (DevTools.overlays) item {
                DevDataPanel(listOf("Megálló" to station.id, "Indulások" to "${departures.size} · élő ${departures.count { it.time.realtime }} · offline ${departures.count { it.offline }} · törölt ${departures.count { it.cancelled }}",
                    "Lekérve" to if (updated == 0L) "még nem" else "${(now - updated) / 1000} s-a"))
            }
            if (loading) item { VehicleProgress(Modifier.fillMaxWidth()) }
            error?.let { message -> item {
                Text(if (updated > 0) "Korábbi adatok · $message" else message, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { refresh++ }) { Text("Újrapróbálás") }
            } }
            if (!loading && error == null && departures.isEmpty()) item {
                Text("A következő 24 órában nincs felszállásra alkalmas indulás ennél a megállónál.", style = MaterialTheme.typography.bodyLarge)
            }
            val lightCatalog = LightVehicles.catalog
            items(departures.filter { it.time.estimate >= now - 30_000 }, key = { it.key }) { departure ->
                GlassSurface(shape = RoundedCornerShape(32.dp),
                    modifier = Modifier.fillMaxWidth().clickable(
                        enabled = departure.tripId.isNotBlank(), role = Role.Button,
                        onClickLabel = "Járat részleteinek megnyitása"
                    ) { selectedDeparture = departure }) {
                    Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ServiceHeading(departure.leg, departure.headsign)
                            if (departure.platform.isNotBlank()) Text("Vágány / kocsiállás: ${departure.platform}", style = MaterialTheme.typography.bodySmall)
                            lightCatalog.match(departure)?.let { LightVehicleMark(it) }
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(if (departure.cancelled) "Kimarad" else departureCountdown(departure.time.estimate, now),
                                modifier = Modifier.semantics { stateDescription = departureStateDescription(departure) },
                                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                                color = Color(colorContext.getColor(departureColorResource(departure.time, departure.cancelled))))
                            val departureTime = if (departure.cancelled) departure.time.scheduled else departure.time.estimate
                            Text(timeLabel(departureTime), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    selectedDeparture?.let { departure ->
        DepartureServiceDrawer(departure, dismiss = { selectedDeparture = null }, fetch = fetchTrip,
            liveVehicles = liveVehicles,
            showOnMap = showVehicleOnMap?.let { show ->
                { vehicle ->
                    selectedDeparture = null
                    show(vehicle, departure.serviceDay)
                }
            })
    }
}
