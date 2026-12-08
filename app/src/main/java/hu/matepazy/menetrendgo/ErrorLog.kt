package hu.matepazy.menetrendgo

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/** One stored failure; [count] collapses identical repeats (a refresh failing every 15 s while offline) into one entry. */
internal data class ErrorLogEntry(val time: Long, val crash: Boolean, val source: String, val message: String, val trace: String? = null, val count: Int = 1) {
    fun json(): JSONObject = JSONObject().put("t", time).put("c", crash).put("s", source).put("m", message).put("n", count)
        .apply { if (trace != null) put("x", trace) }

    companion object {
        fun parse(o: JSONObject) = ErrorLogEntry(o.getLong("t"), o.optBoolean("c"), o.getString("s"), o.getString("m"),
            o.optString("x").ifEmpty { null }, o.optInt("n", 1).coerceAtLeast(1))
    }
}

/** Pure log rules: privacy scrubbing, size limits, repeat collapsing and the text form used for copying and reports. */
internal object ErrorLogFormat {
    const val MAX_ENTRIES = 200
    const val MAX_MESSAGE = 500
    const val MAX_TRACE = 4000
    private val Time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    // Coordinates (47.49791, 19.04023) and URL query strings may reveal where the rider is; neither helps debugging.
    private val Coordinate = Regex("""-?\d{1,3}\.\d{3,}""")
    private val Query = Regex("""(https?://[^\s?#]+)\?[^\s]*""")

    fun scrub(text: String) = text.replace(Query, "$1?…").replace(Coordinate, "…")

    fun entry(time: Long, crash: Boolean, source: String, message: String?, error: Throwable?): ErrorLogEntry {
        val text = message?.takeIf { it.isNotBlank() } ?: error?.let { it.message?.takeIf(String::isNotBlank) ?: it.javaClass.name } ?: "Ismeretlen hiba"
        return ErrorLogEntry(time, crash, source, scrub(text.trim()).take(MAX_MESSAGE), error?.let { scrub(it.stackTraceToString()).take(MAX_TRACE) })
    }

    /** Adds [entry] newest-last, merging it into the latest entry when source, message and kind repeat. */
    fun append(entries: List<ErrorLogEntry>, entry: ErrorLogEntry): List<ErrorLogEntry> {
        val last = entries.lastOrNull()
        val merged = if (last != null && !entry.crash && !last.crash && last.source == entry.source && last.message == entry.message)
            entries.dropLast(1) + last.copy(time = entry.time, count = last.count + 1, trace = entry.trace ?: last.trace)
        else entries + entry
        return merged.takeLast(MAX_ENTRIES)
    }

    fun format(entry: ErrorLogEntry, zone: ZoneId = Budapest): String = buildString {
        append(Time.format(Instant.ofEpochMilli(entry.time).atZone(zone)))
        append(if (entry.crash) " CRASH " else " E ").append(entry.source).append(": ").append(entry.message)
        if (entry.count > 1) append(" (×").append(entry.count).append(')')
        entry.trace?.let { append('\n').append(it.trimEnd()) }
    }

    fun format(entries: List<ErrorLogEntry>, zone: ZoneId = Budapest) = entries.joinToString("\n") { format(it, zone) }

    /** The newest whole entries that fit in [max] characters, oldest first; a single oversized entry keeps its newest tail. */
    fun tail(entries: List<ErrorLogEntry>, max: Int, zone: ZoneId = Budapest): String {
        val kept = ArrayDeque<String>()
        var size = 0
        for (entry in entries.asReversed()) {
            val text = format(entry, zone)
            val cost = text.length + if (kept.isEmpty()) 0 else 1
            if (size + cost > max) {
                if (kept.isEmpty()) kept.addFirst(text.takeLast(max))
                break
            }
            kept.addFirst(text); size += cost
        }
        return kept.joinToString("\n")
    }

    fun encode(entries: List<ErrorLogEntry>) = JSONArray().apply { entries.forEach { put(it.json()) } }.toString()
    fun decode(text: String): List<ErrorLogEntry> = runCatching {
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { runCatching { ErrorLogEntry.parse(array.getJSONObject(it)) }.getOrNull() }
    }.getOrDefault(emptyList()).takeLast(MAX_ENTRIES)
}

/**
 * Device-local error log: uncaught crashes and the handled failures riders see (provider requests, timetable loads,
 * offline downloads, widget refreshes). It never leaves the device by itself; Hibát észleltem attaches its newest
 * entries to a report the rider can still strip before sending.
 */
internal object ErrorLog {
    private const val FILE = "error-log.json"
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "error-log").apply { isDaemon = true } }
    private val lock = Any()
    private var file: File? = null

    /** Oldest first; Compose reads this to show the count and the log sheet. */
    var entries by mutableStateOf<List<ErrorLogEntry>>(emptyList()); private set

    fun init(context: Context) = synchronized(lock) {
        if (file != null) return
        val target = File(context.filesDir, FILE).also { file = it }
        entries = if (target.exists()) ErrorLogFormat.decode(runCatching { target.readText() }.getOrDefault("")) else emptyList()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Written synchronously: the process ends as soon as the previous handler returns.
            runCatching { record(ErrorLogFormat.entry(System.currentTimeMillis(), true, "Összeomlás · ${thread.name}", null, error), sync = true) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Records a handled failure from [source] (a short Hungarian area name). Cancellations are not failures and are ignored. */
    fun error(source: String, error: Throwable? = null, message: String? = null) {
        if (error is kotlinx.coroutines.CancellationException) return
        // Unit tests run without android.util.Log.
        runCatching { Log.w("MenetrendGO", "$source: ${message ?: error?.message}", error) }
        record(ErrorLogFormat.entry(System.currentTimeMillis(), false, source, message, error), sync = false)
    }

    fun clear() {
        synchronized(lock) { entries = emptyList() }
        writer.execute(::save)
    }

    fun text() = ErrorLogFormat.format(entries.asReversed())

    private fun record(entry: ErrorLogEntry, sync: Boolean) {
        synchronized(lock) { entries = ErrorLogFormat.append(entries, entry) }
        if (sync) save() else writer.execute(::save)
    }

    /** Writes the current list, so a late write never restores an older state. */
    private fun save() = synchronized(lock) {
        runCatching { val e = entries; if (e.isEmpty()) file?.delete() else file?.writeText(ErrorLogFormat.encode(e)) }
        Unit
    }
}
