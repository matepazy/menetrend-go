package hu.matepazy.menetrendgo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

internal const val StatusPageUrl = "https://status.matepazy.com/status/default"

/** How the bar is tinted, weakest first: blue for maintenance, yellow for a side feature, red when planning breaks. */
internal enum class StatusSeverity { Maintenance, Minor, Major }

/** One service the app depends on: its Uptime Kuma monitor name and the words that tie an incident to it. */
internal enum class StatusService(val monitor: String, val title: String, val effect: String, private val pattern: String) {
    Mav("MÁV Live GraphQL API", "MÁV adatok", "A tervezés, az indulások, a késések és a járművek akadozhatnak. Letöltött menetrenddel továbbra is tervezhetsz.",
        "\\bmav\\b|mavplusz|graphql"),
    Utas("utas.hu Live API", "Helyi járművek a térképen", "A térképen kevesebb jármű és kevesebb járműadat látszhat.", "utas\\.hu"),
    Transitous("Transitous API", "Offline menetrendek letöltése", "Új menetrend letöltése és a heti frissítés most nem sikerül. A már letöltöttek működnek.",
        "transitous"),
    Reports("Error reporting API", "Hibabejelentés", "A bejelentés most nem küldhető el. Próbáld később.", "error.?report|hibabejelent"),
    ;
    val regex = Regex(pattern)
}

/**
 * Something on the status page that touches the app: a monitor that is down ([service] set, no [title]) or an
 * incident or maintenance window written on the page ([title] and [text] from it, [services] it names).
 */
internal data class StatusIssue(val severity: StatusSeverity, val service: StatusService? = null,
    val title: String? = null, val text: String? = null, val services: List<StatusService> = listOfNotNull(service)) {
    val maintenance get() = severity == StatusSeverity.Maintenance
}

/**
 * Outages, incidents and maintenance on status.matepazy.com that may affect the app. Monitors are found by name and
 * page notes by the services they mention; anything missing, renamed or unreadable counts as fine, so the app keeps
 * working unchanged if the page changes or goes away.
 */
internal object ServiceStatus {
    private const val Base = "https://status.matepazy.com/api/status-page"
    const val INTERVAL_MILLIS = 5 * 60_000L
    private const val TEXT_LIMIT = 280
    private var fetched by mutableStateOf<List<StatusIssue>>(emptyList())
    /** What the page reports now, or the developer simulation's sample when one is chosen. */
    val issues: List<StatusIssue> get() = DevTools.settings.status?.let(DevSimulation::statusIssues) ?: fetched
    /** The last non-empty [issues], so the bar keeps its text while it animates away. */
    private var lastFetched by mutableStateOf<List<StatusIssue>>(emptyList())
    val lastShown: List<StatusIssue> get() = DevTools.settings.status?.let(DevSimulation::statusIssues) ?: lastFetched
    @Volatile private var lastCheck = 0L

    /** How long until the next check is due. */
    fun dueIn(now: Long = System.currentTimeMillis()) = (lastCheck + INTERVAL_MILLIS - now).coerceIn(0, INTERVAL_MILLIS)

    suspend fun refresh(transport: HttpTransport = HttpTransport.Default) {
        if (OfflineStatus.active) return
        lastCheck = System.currentTimeMillis()
        fetched = withContext(Dispatchers.IO) {
            runCatching {
                val page = transport.execute(HttpRequest("$Base/default", readTimeoutMillis = 10_000))
                if (!page.ok) return@runCatching emptyList()
                val beats = runCatching { transport.execute(HttpRequest("$Base/heartbeat/default", readTimeoutMillis = 10_000)) }.getOrNull()
                parse(page.body, beats?.takeIf { it.ok }?.body)
            }.getOrDefault(emptyList())
        }
        if (fetched.isNotEmpty()) lastFetched = fetched
    }

    /** Everything that applies now, most severe first. Each part is read on its own, so one broken part hides only itself. */
    fun parse(page: String, heartbeats: String?): List<StatusIssue> {
        val json = runCatching { JSONObject(page) }.getOrNull() ?: return emptyList()
        val notes = incidents(json) + maintenance(json)
        // A maintenance note already explains its services; their monitors' maintenance beat would only repeat it.
        val explained = notes.filter { it.maintenance }.flatMap { it.services }.toSet()
        val monitors = heartbeats?.let { monitors(json, it) }.orEmpty().filterNot { it.maintenance && it.service in explained }
        return (monitors + notes).sortedByDescending { it.severity }
    }

    /** Kuma heartbeat codes: 0 down, 1 up, 2 pending (retrying), 3 maintenance. */
    private fun monitors(page: JSONObject, heartbeats: String): List<StatusIssue> = runCatching {
        val ids = HashMap<String, String>()
        val groups = page.optJSONArray("publicGroupList") ?: return emptyList()
        for (g in 0 until groups.length()) {
            val monitors = groups.optJSONObject(g)?.optJSONArray("monitorList") ?: continue
            for (m in 0 until monitors.length()) monitors.optJSONObject(m)?.let { ids[normalize(it.optString("name"))] = it.optString("id") }
        }
        val beats = JSONObject(heartbeats).optJSONObject("heartbeatList") ?: return emptyList()
        StatusService.entries.mapNotNull { service ->
            val list = ids[normalize(service.monitor)]?.let(beats::optJSONArray) ?: return@mapNotNull null
            val status = list.optJSONObject(list.length() - 1)?.optInt("status", 1) ?: return@mapNotNull null
            val major = service == StatusService.Mav
            when (status) {
                0 -> StatusIssue(if (major) StatusSeverity.Major else StatusSeverity.Minor, service)
                2 -> if (major) StatusIssue(StatusSeverity.Minor, service) else null
                3 -> StatusIssue(StatusSeverity.Maintenance, service)
                else -> null
            }
        }
    }.getOrDefault(emptyList())

    /** Pinned, unresolved incidents: Kuma's "danger" style is red, every other style yellow. */
    private fun incidents(page: JSONObject): List<StatusIssue> = notes(page.optJSONArray("incidents")
        ?: page.optJSONObject("incident")?.let { JSONArray().put(it) }, "content") { style ->
        if (style == "danger") StatusSeverity.Major else StatusSeverity.Minor
    }

    /** The page lists only maintenance in progress, without its monitors, so the text decides whether it is ours. */
    private fun maintenance(page: JSONObject): List<StatusIssue> =
        notes(page.optJSONArray("maintenanceList"), "description") { StatusSeverity.Maintenance }

    private fun notes(list: JSONArray?, body: String, severity: (String) -> StatusSeverity): List<StatusIssue> = runCatching {
        if (list == null) return emptyList()
        (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val title = plain(item.optString("title")).ifBlank { return@mapNotNull null }
            val text = plain(item.optString(body))
            val services = mentions("$title $text") ?: return@mapNotNull null
            StatusIssue(severity(item.optString("style")), title = title,
                text = text.takeIf { it.isNotBlank() }?.let { if (it.length > TEXT_LIMIT) it.take(TEXT_LIMIT).trimEnd() + "…" else it },
                services = services)
        }
    }.getOrDefault(emptyList())

    /** The services a note names, or null when it names neither MenetrendGO nor any of them (it is about another project). */
    fun mentions(text: String): List<StatusService>? {
        val folded = fold(text)
        val services = StatusService.entries.filter { it.regex.containsMatchIn(folded) }
        return services.takeIf { it.isNotEmpty() || Regex("menetrend\\s?go").containsMatchIn(folded) }
    }

    /** Kuma notes are Markdown; the sheet shows them as one plain paragraph. */
    fun plain(markdown: String): String = markdown
        .replace(Regex("!\\[[^]]*]\\([^)]*\\)"), "")
        .replace(Regex("\\[([^]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("<[^>]+>"), "")
        .replace(Regex("(?m)^\\s{0,3}(#{1,6}|>|[-*+]|\\d+\\.)\\s+"), "")
        .replace(Regex("[*_`~]+"), "")
        .replace(Regex("\\s+"), " ").trim()

    private fun fold(text: String) = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
    private fun normalize(name: String) = name.trim().lowercase().replace(Regex("\\s+"), " ")

    /** The bar's one line: the single item, or a count when there are several. */
    fun headline(issues: List<StatusIssue>): String {
        if (issues.isEmpty()) return ""
        if (issues.size > 1) return when {
            issues.all { it.maintenance } -> "${issues.size} karbantartás"
            issues.all { it.title == null } -> "${issues.size} szolgáltatás zavara"
            else -> "${issues.size} szolgáltatási értesítés"
        }
        val issue = issues[0]
        issue.title?.let { return it }
        val service = issue.service ?: return ""
        if (issue.maintenance) return "Karbantartás: ${service.title}"
        return when (service) {
            StatusService.Mav -> "A MÁV adatai nem érhetők el"
            StatusService.Utas -> "Helyi járműadatok zavara"
            StatusService.Transitous -> "Menetrendletöltés zavara"
            StatusService.Reports -> "A hibabejelentés nem működik"
        }
    }

    fun severity(issues: List<StatusIssue>) = issues.maxOfOrNull { it.severity } ?: StatusSeverity.Maintenance
}
