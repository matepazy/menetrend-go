package hu.matepazy.menetrendgo

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Rázás hibabejelentéshez: while the app is in front and the extra is on, a deliberate shake asks whether the rider
 * wants to report a problem. The sensor is released whenever the app pauses or the prompt is open.
 */
@Composable internal fun ShakeToReport(vm: AppState) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val dark = LocalAppDarkTheme.current
    val toolbar = MaterialTheme.colorScheme.surface
    var prompt by remember { mutableStateOf(false) }
    val listening = vm.shakeToReport && !prompt
    DisposableEffect(listening, owner, context) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val accelerometer = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (!listening || accelerometer == null) return@DisposableEffect onDispose {}
        val detector = ShakeDetector()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val (x, y, z) = event.values
                if (detector.sample(x, y, z, event.timestamp)) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    prompt = true
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> sensors.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_UI)
                Lifecycle.Event.ON_PAUSE -> sensors.unregisterListener(listener)
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); sensors.unregisterListener(listener) }
    }
    if (prompt) ShakeReportSheet(
        onDismiss = { prompt = false },
        onReport = { prompt = false; openErrorReport(context, vm, dark, toolbar) },
        onTurnOff = {
            prompt = false
            vm.chooseShakeToReport(false)
            Toast.makeText(context, "Rázás kikapcsolva. Visszakapcsolhatod a Kiegészítő funkciók között.", Toast.LENGTH_LONG).show()
        },
    )
}

/** Opens the error form with diagnostics; a missing browser is reported with a toast, as this runs outside Settings. */
internal fun openErrorReport(context: Context, vm: AppState, dark: Boolean, toolbar: Color) {
    val opened = openInAppBrowser(context, ErrorReport.uri(context, vm).toString(), dark, toolbar)
    if (!opened) Toast.makeText(context, "A hibabejelentő megnyitásához engedélyezz vagy telepíts egy böngészőt.", Toast.LENGTH_LONG).show()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun ShakeReportSheet(onDismiss: () -> Unit, onReport: () -> Unit, onTurnOff: () -> Unit) {
    AppBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = AppLayout.SheetPadding), verticalArrangement = Arrangement.spacedBy(AppLayout.ItemGap)) {
            PageTitle("Hibát észleltél?")
            Text("Írd le, mi történt. A bejelentéshez az alkalmazás csatolja az eszköz adatait és a hibanapló legutóbbi bejegyzéseit; küldés előtt eltávolíthatod őket.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.fillMaxWidth().padding(AppLayout.SheetPadding), verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
            MainButton("Hiba bejelentése", Icons.Outlined.BugReport, onClick = onReport)
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Mégse") }
            TextButton(onClick = onTurnOff, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)) { Text("Rázás kikapcsolása") }
        }
    }
}
