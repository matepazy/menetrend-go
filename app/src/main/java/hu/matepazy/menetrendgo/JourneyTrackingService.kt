package hu.matepazy.menetrendgo

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.*
import android.media.AudioAttributes
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.time.Instant
import android.net.Uri
import androidx.core.location.LocationManagerCompat.getCurrentLocation

internal data class TrackingView(
    val session: TrackingSession? = null,
    val running: Boolean = false,
    val message: String = "Helymeghatározás…",
    val estimate: TrackingEstimate? = null,
    val destinationDistance: Double? = null,
)

internal object JourneyTracking {
    private val mutable = MutableStateFlow(TrackingView())
    val state = mutable.asStateFlow()
    fun enabled(context: Context): Boolean = context.getSharedPreferences("menetrendgo", Context.MODE_PRIVATE)
        .getBoolean("journey_tracking_beta_enabled", false)
    private fun prefs(context: Context) = context.getSharedPreferences("journey_tracking", Context.MODE_PRIVATE)
    fun saved(context: Context): TrackingSession? = runCatching {
        prefs(context).getString("session", null)?.let { TrackingSession.parse(JSONObject(it)) }
    }.getOrNull()?.takeIf { System.currentTimeMillis() - it.startedAt in 0..18 * 60 * 60_000L }
    fun load(context: Context) {
        if (!enabled(context)) { stop(context); return }
        if (mutable.value.session == null) saved(context)?.let {
            mutable.value = TrackingView(it, message = "A követés szünetel. Folytasd, ha még ezen az úton vagy.")
        }
    }
    fun publish(view: TrackingView) { mutable.value = view }
    fun persist(context: Context, session: TrackingSession, durable: Boolean = false): Boolean {
        val editor = prefs(context).edit().putString("session", session.json().toString())
        if (durable) return editor.commit()
        editor.apply(); return true
    }
    fun clear(context: Context) {
        prefs(context).edit().remove("session").commit()
        mutable.value = TrackingView()
    }
    fun notificationsEnabled(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        return NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            manager.getNotificationChannel(JourneyTrackingService.ONGOING)?.importance != NotificationManager.IMPORTANCE_NONE
    }
    fun start(context: Context, session: TrackingSession) {
        check(enabled(context)) { "A leszállási jelzés béta funkció nincs bekapcsolva." }
        check(persist(context, session, durable = true)) { "Nem sikerült menteni az utazás követését." }
        mutable.value = TrackingView(session, message = "Követés indítása…")
        ContextCompat.startForegroundService(context, Intent(context, JourneyTrackingService::class.java).setAction("start"))
    }
    fun stop(context: Context) {
        clear(context)
        context.stopService(Intent(context, JourneyTrackingService::class.java))
        NotificationManagerCompat.from(context).cancel(JourneyTrackingService.ALERT_ID)
    }
    /** Fejlesztői beállítások: fires the running session's alighting warning now. Returns why it could not, or null. */
    fun simulateAlert(context: Context): String? {
        if (!enabled(context)) return "A Leszállási jelzés (béta) ki van kapcsolva a Kiegészítő funkciókban."
        if (saved(context) == null) return "Nincs futó leszállási jelzés. Indíts egyet egy utazás részleteiből."
        context.startService(Intent(context, JourneyTrackingService::class.java).setAction("devAlert"))
        return null
    }
    fun controlIntent(context: Context, action: String, session: TrackingSession) =
        Intent(context, JourneyTrackingService::class.java).setAction(action)
            .setData(Uri.parse("menetrendgo://tracking/${Uri.encode(session.controlToken)}/$action"))
            .putExtra("trackingToken", session.controlToken)
    fun board(context: Context, session: TrackingSession) { context.startService(controlIntent(context, "board", session)) }
}

/** User-started navigation, independent of Activity/ViewModel lifecycle. No background-location grant. */
class JourneyTrackingService : Service(), LocationListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client = TransitRepository.shared
    private lateinit var locations: LocationManager
    private var session: TrackingSession? = null
    private var engine: JourneyProgress? = null
    private var destinationAlert: DestinationAlert? = null
    private var destinationDistance: Double? = null
    private val fixes = mutableMapOf<String, CancellationSignal>()
    private val registeredProviders = mutableSetOf<String>()
    private var lastFixNanos: Long? = null
    private var lastGoodFixNanos: Long? = null
    private var lastGoodAccuracy = Float.POSITIVE_INFINITY
    private var lastPersist = 0L
    private var liveArrival: Pair<Long, Long>? = null
    private var estimate: TrackingEstimate? = null
    private var message = "Helymeghatározás…"
    private var timer: Job? = null
    private var fetcher: Job? = null
    private var locationInterval = 5_000L
    private var notificationKey: List<Any?>? = null

    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        locations = getSystemService(LocationManager::class.java)
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(ONGOING, "Utazás követése", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Élő utazási állapot, hang és értesítési rezgés nélkül"
            setSound(null, null)
            enableVibration(false)
        })
        // Clear a warning left by an older version. Proximity now uses the vibrator directly.
        manager.cancel(ALERT_ID)
    }

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!JourneyTracking.enabled(this)) {
            JourneyTracking.clear(this)
            NotificationManagerCompat.from(this).cancel(ALERT_ID)
            stopSelf(); return START_NOT_STICKY
        }
        if (intent?.action == "devAlert") {
            // Fejlesztői beállítások: the alighting warning of the running session, as if its area had been reached.
            if (session == null) { stopSelf(); return START_NOT_STICKY }
            message = if (vibrateForAlighting()) "Készülj a leszállásra! (szimulált)" else "A telefon nem tudott rezegni. Készülj a leszállásra!"
            session = session!!.copy(alerted = true)
            notificationKey = null
            publish()
            return START_STICKY
        }
        val restored = if (intent?.action == "start" || session == null) JourneyTracking.saved(this) else session
        if (intent?.action in listOf("stop", "board") && intent?.getStringExtra("trackingToken") != restored?.controlToken) {
            if (session == null) stopSelf()
            return if (session == null) START_NOT_STICKY else START_STICKY
        }
        if (intent?.action == "stop") {
            JourneyTracking.clear(this)
            NotificationManagerCompat.from(this).cancel(ALERT_ID)
            session = null; stopSelf(); return START_NOT_STICKY
        }
        if (restored == null || !hasLocation() || !JourneyTracking.notificationsEnabled(this)) {
            stopSelf(); return START_NOT_STICKY
        }
        session = restored
        try {
            ServiceCompat.startForeground(this, ONGOING_ID, notification(),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        } catch (_: SecurityException) { stopSelf(); return START_NOT_STICKY }
        catch (_: IllegalStateException) { stopSelf(); return START_NOT_STICKY }
        if (intent?.action == "board" && restored.awaitingBoarding) {
            val next = restored.nextLegIndex
            if (next == null) { finish(); return START_NOT_STICKY }
            session = restored.copy(legIndex = next, awaitingBoarding = false, alerted = false, progress = null)
            NotificationManagerCompat.from(this).cancel(ALERT_ID)
        }
        engine = JourneyProgress(session!!.leg)
        destinationAlert = DestinationAlert(session!!.leg)
        destinationDistance = null
        estimate = null; lastFixNanos = null; lastGoodFixNanos = null; liveArrival = null
        lastGoodAccuracy = Float.POSITIVE_INFINITY
        notificationKey = null
        message = if (session!!.awaitingBoarding) "Szállj át, majd erősítsd meg a felszállást." else "Helymeghatározás…"
        JourneyTracking.persist(this, session!!, durable = true)
        stopLocations()
        updateLocationRequests()
        timer?.cancel()
        timer = scope.launch {
            while (isActive) {
                val current = session ?: break
                if (!JourneyTracking.enabled(this@JourneyTrackingService)) { finish(); break }
                if (System.currentTimeMillis() - current.startedAt > 18 * 60 * 60_000L) { finish(); break }
                if (!hasLocation() || !JourneyTracking.notificationsEnabled(this@JourneyTrackingService)) {
                    message = "A követés leállt. Ellenőrizd a hely- és értesítési engedélyeket."
                    stopSelf(); break
                }
                if (!current.awaitingBoarding) {
                    if (!LocationManagerCompat.isLocationEnabled(locations)) {
                        message = "Kapcsold be a helymeghatározást. A leszállási jelzés most nem megbízható."
                        estimate = null
                        destinationDistance = null
                    } else if (lastGoodFixNanos == null || (SystemClock.elapsedRealtimeNanos() - lastGoodFixNanos!!) > 45_000_000_000L) {
                        message = "Pontos helyjelre várunk. A leszállási jelzés most nem megbízható."
                        estimate = null
                        destinationDistance = null
                    }
                }
                updateLocationRequests()
                publish()
                delay(if (current.awaitingBoarding) 60_000 else maxOf(10_000L, locationInterval))
            }
        }
        fetcher?.cancel()
        fetcher = scope.launch {
            while (isActive) {
                val current = session ?: break
                val needsLive = destinationDistance == null || destinationDistance!! <= 5_000
                if (!current.awaitingBoarding && !current.alerted && needsLive && current.leg.tripId.isNotBlank()) {
                    try {
                        val leg = current.leg
                        val day = Instant.ofEpochMilli(leg.start).atZone(Budapest).toLocalDate().toString()
                        val arrival = trackingArrival(client.trackingTrip(leg.tripId, day), leg)
                        if (session?.legIndex == current.legIndex && session?.awaitingBoarding == false) {
                            liveArrival = arrival?.let { it to SystemClock.elapsedRealtime() }
                            publish()
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { liveArrival = null }
                }
                // Recheck approach without waking the radio on distant parts of a trip.
                delay(60_000)
            }
        }
        publish()
        return START_STICKY
    }

    private fun hasLocation() = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun updateLocationRequests() {
        val current = session ?: return
        if (current.awaitingBoarding) { if (registeredProviders.isNotEmpty()) stopLocations(); return }
        val interval = destinationLocationInterval(current.leg.mode, destinationDistance)
        if (interval != locationInterval) { stopLocations(); locationInterval = interval }
        // Register disabled providers too so enabling GPS later can recover tracking.
        val available = locations.allProviders
        // Do not activate fused in parallel with its underlying providers. Keep a slower
        // network fallback for tunnels, indoor stations and disabled GPS.
        val desired = available.filter { provider ->
            when (provider) {
                LocationManager.PASSIVE_PROVIDER, "fused" -> false
                else -> true
            }
        }.toSet()
        if (registeredProviders.any { it !in desired }) stopLocations()
        desired.forEach { if (it !in registeredProviders) requestProvider(it, lastGoodFixNanos == null) }
    }

    @SuppressLint("MissingPermission")
    private fun requestProvider(provider: String, requestFix: Boolean) {
        if (session == null || session!!.awaitingBoarding || !hasLocation() || provider == LocationManager.PASSIVE_PROVIDER) return
        try {
            // Zero distance keeps fresh fixes coming while stopped, including arrival confirmation.
            if (provider !in registeredProviders) {
                val interval = if (provider == LocationManager.NETWORK_PROVIDER) maxOf(30_000L, locationInterval) else locationInterval
                locations.requestLocationUpdates(provider, interval, 0f, this, Looper.getMainLooper())
                registeredProviders.add(provider)
            }
            if (!requestFix) return
            fixes.remove(provider)?.cancel()
            val signal = CancellationSignal().also { fixes[provider] = it }
            getCurrentLocation(locations, provider, signal, ContextCompat.getMainExecutor(this)) { fix ->
                if (fix != null && session != null && !signal.isCanceled) onLocationChanged(fix)
            }
        } catch (_: IllegalArgumentException) { /* One unavailable provider must not disable the others. */ }
        catch (_: SecurityException) { if (!hasLocation()) stopSelf() }
    }

    private fun stopLocations() {
        fixes.values.forEach { it.cancel() }; fixes.clear()
        locations.removeUpdates(this)
        registeredProviders.clear()
    }

    override fun onLocationChanged(location: Location) {
        if (!JourneyTracking.enabled(this)) { finish(); return }
        val current = session ?: return
        if (current.awaitingBoarding) return
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        if (nowNanos - location.elapsedRealtimeNanos !in 0..15_000_000_000L ||
            (lastFixNanos != null && location.elapsedRealtimeNanos <= lastFixNanos!!)) return
        val elapsed = (System.currentTimeMillis() - current.progressAt).coerceAtLeast(0) / 1000.0
        val hasRecentFix = lastGoodFixNanos?.let { nowNanos - it <= 15_000_000_000L } == true
        if (hasRecentFix && location.accuracy > maxOf(30f, lastGoodAccuracy * 2)) return
        val speed = location.speed.takeIf { location.hasSpeed() && (!location.hasSpeedAccuracy() || location.speedAccuracyMetersPerSecond <= 3) }
        val point = TrackPoint(location.latitude, location.longitude)
        val accuracy = if (location.hasAccuracy()) location.accuracy else Float.POSITIVE_INFINITY
        val destination = destinationAlert?.update(point, accuracy,
            location.elapsedRealtimeNanos / 1_000_000, speed, current.alerted)
        if (destination == null) {
            if (hasRecentFix) return
            message = "A helyjel pontatlan. Pontos helymeghatározásra várunk."
            estimate = null
            publish(); return
        }
        destinationDistance = destination.distance
        // Route projection supplies optional stop counts only. It never gates a warning.
        val result = engine?.estimate(point, accuracy, speed, current.progress, elapsed, 2, true)
            ?.copy(shouldAlert = false)
        lastFixNanos = location.elapsedRealtimeNanos
        lastGoodFixNanos = location.elapsedRealtimeNanos
        lastGoodAccuracy = location.accuracy
        estimate = result
        session = current.copy(progress = result?.progress ?: current.progress,
            progressAt = if (result != null) System.currentTimeMillis() else current.progressAt)
        message = when {
            destination.arrived -> "Megérkeztél a leszállóhelyhez."
            result?.stopsRemaining == 1 -> "A következő megállónál szállj le!"
            current.alerted || destination.shouldAlert -> "Készülj a leszállásra!"
            result != null -> "${result.stopsRemaining} megálló a leszállásig"
            else -> "${destination.distance.toInt()} m a leszállóhelyig · légvonalban"
        }
        if (destination.shouldAlert) {
            if (vibrateForAlighting()) {
                session = session!!.copy(alerted = true)
                JourneyTracking.persist(this, session!!, durable = true)
            } else {
                message = "A telefon nem tudott rezegni. Készülj a leszállásra!"
            }
        }
        if (destination.arrived) {
            if (!session!!.alerted) { publish(); return }
            if (current.nextLegIndex == null) { finish(); return }
            session = session!!.copy(awaitingBoarding = true)
            estimate = null
            liveArrival = null
            stopLocations()
            message = "Szállj át, majd erősítsd meg a felszállást."
            JourneyTracking.persist(this, session!!, durable = true)
        }
        if (SystemClock.elapsedRealtime() - lastPersist > 120_000) {
            JourneyTracking.persist(this, session!!); lastPersist = SystemClock.elapsedRealtime()
        }
        updateLocationRequests()
        publish()
    }

    @Deprecated("Legacy location callback")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    override fun onProviderEnabled(provider: String) { updateLocationRequests() }
    override fun onProviderDisabled(provider: String) { updateLocationRequests() }

    private fun open(): PendingIntent = PendingIntent.getActivity(this, 701,
        Intent(this, MainActivity::class.java).putExtra("tracking", true).putExtra("trackingSession", session!!.json().toString())
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun action(name: String): PendingIntent = PendingIntent.getService(this, name.hashCode(),
        JourneyTracking.controlIntent(this, name, session!!), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun notification(): Notification {
        val current = session!!
        val leg = current.leg
        val eta = arrivalLabel()
        val builder = NotificationCompat.Builder(this, ONGOING).setSmallIcon(R.drawable.ic_notification)
            .addExtras(Bundle().apply { putString("trackingSessionToken", current.controlToken) })
            .setContentTitle(if (current.awaitingBoarding) "Átszállás · ${leg.to.name}" else "${leg.route} · ${leg.to.name}")
            .setContentText(message).setStyle(NotificationCompat.BigTextStyle().bigText(if (current.awaitingBoarding) message else "$message\n$eta"))
            .setContentIntent(open()).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, "Leállítás", action("stop"))
        if (current.awaitingBoarding) builder.addAction(0, "Felszálltam", action("board"))
        if (!current.awaitingBoarding) {
            val progress = estimate
            val total = progress?.let { it.progress + it.remainingMeters } ?: 0.0
            val value = if (total > 0) ((progress!!.progress / total).coerceIn(0.0, 1.0) * 100).toInt() else 0
            builder.setProgress(100, value, progress == null)
            if (Build.VERSION.SDK_INT >= 36) builder.setShortCriticalText(
                if (current.alerted || progress?.stopsRemaining == 1) "Leszállás" else "Követés")
        }
        if (Build.VERSION.SDK_INT >= 36) builder.setRequestPromotedOngoing(true)
        return builder.build()
    }

    private fun vibrateForAlighting(): Boolean {
        if (!JourneyTracking.enabled(this)) return false
        return try {
            val vibrator = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java).defaultVibrator
                else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
            // Alarm usage permits this user-requested reminder while the screen is off.
            // Android's vibration and Do Not Disturb settings still apply.
            if (vibrator.hasVibrator()) {
                val effect = VibrationEffect.createWaveform(longArrayOf(0, 500, 200, 500, 200, 800), -1)
                if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect,
                    VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_ALARM).build())
                else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                }
            }
            // No vibrator is a valid device capability, not a reason to retry every fix.
            true
        } catch (_: SecurityException) { false }
    }

    @SuppressLint("MissingPermission")
    private fun publish() {
        JourneyTracking.publish(TrackingView(session, true, message, estimate, destinationDistance))
        val progress = estimate?.let {
            val total = it.progress + it.remainingMeters
            if (total > 0) ((it.progress / total).coerceIn(0.0, 1.0) * 100).toInt() else 0
        }
        val key = listOf(session?.controlToken, session?.awaitingBoarding, message, estimate?.stopsRemaining, destinationDistance?.toInt(), progress, arrivalLabel())
        if (key == notificationKey) return
        NotificationManagerCompat.from(this).notify(ONGOING_ID, notification())
        notificationKey = key
    }

    private fun arrivalLabel(): String = liveArrival?.takeIf { SystemClock.elapsedRealtime() - it.second < 120_000 }
        ?.let { "Élő érkezés: ${timeLabel(it.first)}" }
        ?: "Menetrendi érkezés: ${timeLabel(session!!.leg.arrivalTime.scheduled)}"

    private fun finish() { JourneyTracking.clear(this); session = null; stopSelf() }
    override fun onDestroy() {
        stopLocations()
        scope.cancel()
        session?.takeIf { JourneyTracking.saved(this) != null }?.let { JourneyTracking.publish(TrackingView(it, false,
            "A követés szünetel. Folytasd, ha még ezen az úton vagy.")) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        // A new channel removes the old default sound/vibration on existing installs too.
        internal const val ONGOING = "journey_progress_live"
        internal const val ONGOING_ID = 7001
        internal const val ALERT_ID = 7002
    }
}
