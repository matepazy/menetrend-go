package hu.matepazy.menetrendgo

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime

/** One grouped notification for downloaded timetables that run out within three days or already have. Checked daily
 * around 9:00; a stage (hamarosan lejár, lejárt) is announced once per timetable, and the notification disappears
 * once every timetable in it was refreshed or removed. */
object OfflineExpiryNotifications {
    private const val CHANNEL = "offline_expiry"
    private const val ID = 7610
    private const val PREF = "offline_expiry_notifications"
    private const val NOTIFIED = "offline_expiry_notified"
    internal const val CHECK = "hu.matepazy.menetrendgo.OFFLINE_EXPIRY_CHECK"
    internal const val REFRESH = "hu.matepazy.menetrendgo.OFFLINE_EXPIRY_REFRESH"

    private fun prefs(context: Context) = context.getSharedPreferences("menetrendgo", Context.MODE_PRIVATE)

    var enabled by mutableStateOf(true); private set
    fun init(context: Context) { enabled = prefs(context).getBoolean(PREF, true) }
    fun choose(context: Context, value: Boolean) {
        enabled = value
        prefs(context).edit().putBoolean(PREF, value).apply()
        if (!value) NotificationManagerCompat.from(context).cancel(ID)
    }

    fun channel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Offline menetrendek lejárata", NotificationManager.IMPORTANCE_DEFAULT))
    }

    /** A daily, inexact alarm near 9:00 that starts the check (with a refresh attempt first, on Wi-Fi). */
    fun schedule(context: Context) {
        val now = java.time.ZonedDateTime.now(Budapest)
        val next = now.toLocalDate().atTime(LocalTime.of(9, 0)).atZone(Budapest).let { if (it.isAfter(now)) it else it.plusDays(1) }
        context.getSystemService(AlarmManager::class.java).setInexactRepeating(AlarmManager.RTC_WAKEUP,
            next.toInstant().toEpochMilli(), AlarmManager.INTERVAL_DAY, broadcast(context, CHECK))
    }

    private fun broadcast(context: Context, action: String) = PendingIntent.getBroadcast(context, ID,
        Intent(context, OfflineExpiryReceiver::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun notified(context: Context): Map<String, OfflineExpiryStage> = runCatching {
        val o = JSONObject(prefs(context).getString(NOTIFIED, "{}")!!)
        o.keys().asSequence().mapNotNull { id -> runCatching { id to OfflineExpiryStage.valueOf(o.getString(id)) }.getOrNull() }.toMap()
    }.getOrDefault(emptyMap())
    private fun saveNotified(context: Context, map: Map<String, OfflineExpiryStage>) =
        prefs(context).edit().putString(NOTIFIED, JSONObject(map.mapValues { it.value.name }).toString()).apply()

    private fun allowed(context: Context) = enabled && NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE &&
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    private fun showing(context: Context) = context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == ID }

    /** With [announce], posts the notification when a timetable reached a new stage; otherwise only keeps a notification
     * that is already showing in step (fewer timetables, or gone), so overnight refreshes never alert. */
    fun check(context: Context, announce: Boolean) {
        init(context); channel(context)
        val items = OfflineExpiry.items(OfflineSchedules.installed, AppClock.today())
        val notified = notified(context)
        if (items.isEmpty()) { NotificationManagerCompat.from(context).cancel(ID); saveNotified(context, emptyMap()); return }
        if (!announce || !OfflineExpiry.due(items, notified)) {
            saveNotified(context, notified.filter { (id, stage) -> items.any { it.id == id && it.stage == stage } })
            if (showing(context) && allowed(context)) post(context, items, silent = true)
            return
        }
        if (!allowed(context)) return
        post(context, items, silent = false)
        saveNotified(context, items.associate { it.id to it.stage })
    }

    /** Fejlesztői beállítások: posts the notification now, from the real expiring timetables or a sample one, regardless
     * of the switch and of what was already announced. Returns why nothing was shown, or null when it was. */
    internal fun preview(context: Context): String? {
        init(context); channel(context)
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled() ||
            (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED))
            return "Nincs értesítési engedély."
        val today = AppClock.today()
        val items = OfflineExpiry.items(OfflineSchedules.installed, today).ifEmpty {
            listOf(OfflineExpiryItem("dev-sample", "Minta menetrend", today.plusDays(2), OfflineExpiryStage.Soon))
        }
        post(context, items, silent = false)
        return null
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun post(context: Context, items: List<OfflineExpiryItem>, silent: Boolean) {
        val notice = OfflineExpiry.notice(items) ?: return
        val open = PendingIntent.getActivity(context, ID, Intent(context, MainActivity::class.java).putExtra("tab", "offline")
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(notice.title).setContentText(notice.text).setStyle(NotificationCompat.BigTextStyle().bigText(notice.text))
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(silent).setCategory(NotificationCompat.CATEGORY_REMINDER)
            .addAction(0, "Frissítés", broadcast(context, REFRESH)).build()
        NotificationManagerCompat.from(context).notify(ID, notification)
    }

    /** The Frissítés action: queues every timetable in the notification, on Wi-Fi as usual. */
    internal suspend fun refresh(context: Context) {
        if (OfflineStatus.forced) { toast(context, "Offline módban nem lehet frissíteni."); return }
        val ids = OfflineExpiry.items(OfflineSchedules.installed, AppClock.today()).map { it.id }.toSet()
        val catalog = runCatching { OfflineSchedules.catalog().first }.getOrDefault(emptyList())
        OfflineSchedules.installedAsFeeds(catalog).filter { it.id in ids }.forEach { OfflineSchedules.enqueue(context, it) }
        NotificationManagerCompat.from(context).cancel(ID)
        toast(context, if (OfflineStatus.metered || OfflineStatus.deviceOffline) "A frissítés Wi‑Fi-kapcsolatra vár." else "A menetrendek frissülnek.")
    }

    private suspend fun toast(context: Context, text: String) = kotlinx.coroutines.withContext(Dispatchers.Main) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }
}

class OfflineExpiryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            OfflineExpiryNotifications.CHECK -> OfflineScheduleJob.checkExpiry(context)
            OfflineExpiryNotifications.REFRESH -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try { OfflineExpiryNotifications.refresh(context.applicationContext) } finally { pending.finish() }
                }
            }
        }
    }
}
