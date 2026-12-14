package hu.matepazy.menetrendgo

import android.content.Context
import android.location.Location
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.random.Random

/** Which provider a request goes to, for fault simulation and the network log. */
internal enum class DevHost(val title: String) {
    Mav("MÁVPlusz"), Utas("utas.hu"), Other("Egyéb");
    companion object {
        fun of(url: String): DevHost {
            val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("").lowercase()
            return when {
                host == "mavplusz.hu" || host.endsWith(".mavplusz.hu") -> Mav
                host == "utas.hu" || host.endsWith(".utas.hu") -> Utas
                else -> Other
            }
        }
    }
}

internal enum class DevFault { Unreachable, ServerError }

/** A preset place for the simulated location; coordinates are approximate station forecourts. */
internal enum class DevLocation(val title: String, val lat: Double, val lon: Double) {
    Keleti("Budapest-Keleti", 47.5003, 19.0838),
    Deli("Budapest-Déli", 47.5000, 19.0236),
    Gyor("Győr", 47.6828, 17.6335),
    Szeged("Szeged", 46.2412, 20.1416),
    Debrecen("Debrecen", 47.5206, 21.6290),
    Pecs("Pécs", 46.0712, 18.2306),
}

/**
 * Every developer simulation at once. Simulations live only in memory: a restart of the app switches them all off,
 * so a forgotten fault can never outlive the session in which it was set.
 */
internal data class DevSettings(
    val deviceOffline: Boolean = false,
    val mavDown: Boolean = false,
    val utasDown: Boolean = false,
    val othersDown: Boolean = false,
    val latencyMillis: Int = 0,
    val errorPercent: Int = 0,
    val status: StatusSeverity? = null,
    val clockOffsetMinutes: Long = 0,
    val delayMinutes: Int = 0,
    val cancelEvery: Int = 0,
    val location: DevLocation? = null,
) {
    val active get() = this != DevSettings()

    /** Short Hungarian labels of what is switched on, for the reminder bar. */
    fun summary(): List<String> = buildList {
        if (deviceOffline) add("nincs internet")
        if (mavDown) add("MÁVPlusz leállás")
        if (utasDown) add("utas.hu leállás")
        if (othersDown) add("egyéb szolgáltatások leállása")
        if (latencyMillis > 0) add("+$latencyMillis ms késleltetés")
        if (errorPercent > 0) add("$errorPercent% HTTP-hiba")
        status?.let { add("${DevSimulation.statusTitle(it)} állapotsáv") }
        if (clockOffsetMinutes != 0L) add("időeltolás ${DevSimulation.offsetLabel(clockOffsetMinutes)}")
        if (delayMinutes > 0) add("+$delayMinutes perc késés")
        if (cancelEvery > 0) add("minden $cancelEvery. járat törölve")
        location?.let { add("hely: ${it.title}") }
    }
}

/** Pure simulation rules, kept apart from Android so JVM tests cover them. */
internal object DevSimulation {
    /** [roll] is a uniform 0..99 draw; the caller supplies it so tests are deterministic. */
    fun fault(settings: DevSettings, host: DevHost, roll: Int): DevFault? = when {
        settings.deviceOffline -> DevFault.Unreachable
        host == DevHost.Mav && settings.mavDown -> DevFault.Unreachable
        host == DevHost.Utas && settings.utasDown -> DevFault.Unreachable
        host == DevHost.Other && settings.othersDown -> DevFault.Unreachable
        roll < settings.errorPercent -> DevFault.ServerError
        else -> null
    }

    /** Adds the simulated delay as a live estimate and cancels every [DevSettings.cancelEvery]-th service.
     * Offline (timetable-only) rows stay scheduled: a delay on them would claim live data that does not exist. */
    fun departures(list: List<StopDeparture>, settings: DevSettings): List<StopDeparture> {
        if (settings.delayMinutes <= 0 && settings.cancelEvery <= 0) return list
        return list.mapIndexed { i, d ->
            val cancelled = d.cancelled || (settings.cancelEvery > 0 && (i + 1) % settings.cancelEvery == 0)
            val delayed = if (settings.delayMinutes > 0 && !d.offline && !cancelled)
                d.time.copy(estimate = d.time.scheduled + settings.delayMinutes * 60_000L, realtime = true) else d.time
            d.copy(time = delayed, cancelled = cancelled)
        }
    }

    /** A sample status-page state of [severity], shaped like a real one so the bar and its drawer render as in production. */
    fun statusIssues(severity: StatusSeverity): List<StatusIssue> = when (severity) {
        StatusSeverity.Major -> listOf(StatusIssue(StatusSeverity.Major, StatusService.Mav))
        StatusSeverity.Minor -> listOf(StatusIssue(StatusSeverity.Minor, StatusService.Utas))
        StatusSeverity.Maintenance -> listOf(StatusIssue(StatusSeverity.Maintenance, title = "Tervezett karbantartás",
            text = "Szimulált karbantartás a fejlesztői beállításokból. A MÁV adatai rövid ideig akadozhatnak.", services = listOf(StatusService.Mav)))
    }

    fun statusTitle(severity: StatusSeverity) = when (severity) {
        StatusSeverity.Major -> "Piros"
        StatusSeverity.Minor -> "Sárga"
        StatusSeverity.Maintenance -> "Kék"
    }

    fun offsetLabel(minutes: Long): String {
        if (minutes == 0L) return "nincs"
        val sign = if (minutes > 0) "+" else "−"
        val m = kotlin.math.abs(minutes)
        val days = m / 1440; val hours = (m % 1440) / 60; val rest = m % 60
        return sign + listOfNotNull(days.takeIf { it > 0 }?.let { "$it nap" }, hours.takeIf { it > 0 }?.let { "$it óra" },
            rest.takeIf { it > 0 }?.let { "$it perc" }).joinToString(" ")
    }
}

/** One request in the developer network log. Bodies are kept only while the log is on and are capped. */
internal data class NetLogEntry(val id: Long, val time: Long, val method: String, val url: String, val host: DevHost,
    val code: Int?, val millis: Long, val bytes: Long?, val error: String?, val simulated: String?,
    val requestBody: String?, val responseBody: String?) {
    val ok get() = code != null && code in 200..299
}

internal object NetLogFormat {
    const val MAX_ENTRIES = 80
    const val MAX_BODY = 64_000
    const val MAX_REQUEST = 8_000
    fun cap(text: String?, max: Int) = text?.let { if (it.length > max) it.take(max) + "\n… (${it.length - max} karakter levágva)" else it }
    fun append(entries: List<NetLogEntry>, entry: NetLogEntry) = (entries + entry).takeLast(MAX_ENTRIES)
    /** Host and path only: query strings may carry coordinates and add nothing to the overview row. */
    fun shortUrl(url: String) = runCatching { java.net.URI(url).let { it.host + it.rawPath } }.getOrDefault(url)
    fun size(bytes: Long?): String = when {
        bytes == null || bytes < 0 -> "?"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${(bytes + 512) / 1024} KB"
        else -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1048576.0)
    }
}

/** The app's clock as the rest of the app should read "today" and "now": real time plus the developer offset. */
internal object AppClock {
    fun millis() = System.currentTimeMillis() + DevTools.settings.clockOffsetMinutes * 60_000L
    fun today(): LocalDate = Instant.ofEpochMilli(millis()).atZone(Budapest).toLocalDate()
    fun dateTime(): LocalDateTime = Instant.ofEpochMilli(millis()).atZone(Budapest).toLocalDateTime()
}

/**
 * Developer tools state: simulations (memory only), the network log and debug overlays (saved switches).
 * Every network path of the app passes through [transport] or [interceptor], so faults and the log see all of it.
 */
internal object DevTools {
    private const val PREFS = "developer_tools"
    var settings by mutableStateOf(DevSettings()); private set
    var networkLogEnabled by mutableStateOf(false); private set
    var overlays by mutableStateOf(false); private set
    var log by mutableStateOf<List<NetLogEntry>>(emptyList()); private set
    /** Requests seen since start, logged or not, for the overlay. */
    var requestCount by mutableStateOf(0); private set
    var lastRequest by mutableStateOf<NetLogEntry?>(null); private set
    private val lock = Any()
    private var nextId = 1L
    private var prefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs = it }
        networkLogEnabled = p.getBoolean("network_log", false)
        overlays = p.getBoolean("overlays", false)
    }

    fun update(change: DevSettings.() -> DevSettings) { settings = settings.change() }
    fun reset() { settings = DevSettings() }

    fun chooseNetworkLog(enabled: Boolean) {
        networkLogEnabled = enabled
        prefs?.edit()?.putBoolean("network_log", enabled)?.apply()
        if (!enabled) clearLog()
    }
    fun chooseOverlays(enabled: Boolean) {
        overlays = enabled
        prefs?.edit()?.putBoolean("overlays", enabled)?.apply()
    }
    fun clearLog() = synchronized(lock) { log = emptyList() }

    fun fakeLocation(): Location? = settings.location?.let { place ->
        Location("menetrendgo-dev").apply {
            latitude = place.lat; longitude = place.lon; accuracy = 10f
            time = System.currentTimeMillis(); elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos()
        }
    }

    private fun simulate(url: String): DevFault? {
        val s = settings
        if (s.latencyMillis > 0) Thread.sleep(s.latencyMillis.toLong())
        return DevSimulation.fault(s, DevHost.of(url), Random.nextInt(100))
    }

    private fun record(method: String, url: String, started: Long, code: Int?, bytes: Long?, error: String?, simulated: DevFault?,
        requestBody: String?, responseBody: String?) {
        val millis = (System.nanoTime() - started) / 1_000_000
        synchronized(lock) {
            val entry = NetLogEntry(nextId++, System.currentTimeMillis(), method, url, DevHost.of(url), code, millis, bytes, error,
                simulated?.let { if (it == DevFault.Unreachable) "Szimulált elérhetetlenség" else "Szimulált 503-as hiba" },
                if (networkLogEnabled) NetLogFormat.cap(requestBody, NetLogFormat.MAX_REQUEST) else null,
                if (networkLogEnabled) NetLogFormat.cap(responseBody, NetLogFormat.MAX_BODY) else null)
            requestCount++
            lastRequest = entry.copy(requestBody = null, responseBody = null)
            if (networkLogEnabled) log = NetLogFormat.append(log, entry)
        }
    }

    /** Wraps one [HttpTransport] exchange: simulated latency and faults first, then the real call, then the log. */
    fun transport(request: HttpRequest, real: () -> HttpResponse): HttpResponse {
        val method = if (request.body != null) "POST" else "GET"
        val started = System.nanoTime()
        val fault = simulate(request.url)
        try {
            val response = when (fault) {
                DevFault.Unreachable -> throw IOException("Szimulált hálózati hiba (${DevHost.of(request.url).title}).")
                DevFault.ServerError -> HttpResponse(503, "")
                null -> real()
            }
            record(method, request.url, started, response.code, response.body.length.toLong(), null, fault, request.body, response.body)
            return response
        } catch (e: IOException) {
            record(method, request.url, started, null, null, e.message ?: e.javaClass.simpleName, fault, request.body, null)
            throw e
        }
    }

    /** The same for OkHttp clients; bodies are not read here, as they may be large downloads. */
    val interceptor = Interceptor { chain ->
        val request = chain.request()
        val url = request.url.toString()
        val started = System.nanoTime()
        val fault = simulate(url)
        try {
            val response = when (fault) {
                DevFault.Unreachable -> throw IOException("Szimulált hálózati hiba (${DevHost.of(url).title}).")
                DevFault.ServerError -> Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(503)
                    .message("Szimulált hiba").body("".toResponseBody(null)).build()
                null -> chain.proceed(request)
            }
            record(request.method, url, started, response.code, response.body?.contentLength()?.takeIf { it >= 0 }, null, fault, null, null)
            response
        } catch (e: IOException) {
            record(request.method, url, started, null, null, e.message ?: e.javaClass.simpleName, fault, null, null)
            throw e
        }
    }
}
