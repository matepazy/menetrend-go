package hu.matepazy.menetrendgo

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneOffset

class ErrorLogTest {
    private fun entry(t: Long, message: String, source: String = "Járműtérkép", crash: Boolean = false) =
        ErrorLogEntry(t, crash, source, message)

    @Test fun scrubRemovesCoordinatesAndQueries() {
        val text = ErrorLogFormat.scrub("Failed https://utas.hu/api/x.json?lat=47.49791&lon=19.04023 at 47.4979, 19.0402 code 503")
        assertEquals("Failed https://utas.hu/api/x.json?… at …, … code 503", text)
    }

    @Test fun entryFallsBackToThrowableAndKeepsTrace() {
        val e = ErrorLogFormat.entry(1, false, "Utazástervezés", null, IllegalStateException("A MÁV adatai most nem érhetők el (502)."))
        assertEquals("A MÁV adatai most nem érhetők el (502).", e.message)
        assertTrue(e.trace!!.startsWith("java.lang.IllegalStateException"))
        assertEquals("java.lang.RuntimeException", ErrorLogFormat.entry(1, false, "x", null, RuntimeException()).message)
        assertTrue(ErrorLogFormat.entry(1, false, "x", "y".repeat(2000), null).message.length == ErrorLogFormat.MAX_MESSAGE)
    }

    @Test fun repeatsCollapseButCrashesAndOtherMessagesDoNot() {
        var log = ErrorLogFormat.append(emptyList(), entry(1, "offline"))
        log = ErrorLogFormat.append(log, entry(2, "offline"))
        assertEquals(1, log.size); assertEquals(2, log[0].count); assertEquals(2L, log[0].time)
        log = ErrorLogFormat.append(log, entry(3, "other"))
        log = ErrorLogFormat.append(log, entry(4, "boom", crash = true))
        log = ErrorLogFormat.append(log, entry(5, "boom", crash = true))
        assertEquals(4, log.size)
    }

    @Test fun keepsNewestEntriesOnly() {
        var log = emptyList<ErrorLogEntry>()
        repeat(ErrorLogFormat.MAX_ENTRIES + 5) { log = ErrorLogFormat.append(log, entry(it.toLong(), "m$it")) }
        assertEquals(ErrorLogFormat.MAX_ENTRIES, log.size)
        assertEquals("m5", log.first().message)
    }

    @Test fun tailKeepsWholeNewestEntries() {
        val log = (0 until 10).map { entry(it * 1000L, "message $it") }
        val line = ErrorLogFormat.format(log[0], ZoneOffset.UTC).length
        val tail = ErrorLogFormat.tail(log, line * 3 + 2, ZoneOffset.UTC)
        assertEquals(listOf("message 7", "message 8", "message 9"), tail.lines().map { it.substringAfter(": ") })
        assertEquals(20, ErrorLogFormat.tail(listOf(entry(0, "x".repeat(500))), 20, ZoneOffset.UTC).length)
    }

    @Test fun formatShowsKindAndRepeats() {
        val text = ErrorLogFormat.format(ErrorLogEntry(0, true, "Összeomlás · main", "NPE", "trace\n\tat x", 1), ZoneOffset.UTC)
        assertEquals("1970-01-01 00:00:00 CRASH Összeomlás · main: NPE\ntrace\n\tat x", text)
        assertTrue(ErrorLogFormat.format(entry(0, "m").copy(count = 3), ZoneOffset.UTC).endsWith("(×3)"))
    }

    @Test fun encodeDecodeRoundTrip() {
        val log = listOf(entry(1, "a"), ErrorLogEntry(2, true, "s", "b", "t", 4))
        assertEquals(log, ErrorLogFormat.decode(ErrorLogFormat.encode(log)))
        assertEquals(emptyList<ErrorLogEntry>(), ErrorLogFormat.decode("not json"))
    }

    @Test fun reportParametersFollowTheFormRules() {
        val device = ReportDevice("hu.matepazy.menetrendgo", "v1.5.6", 1, "release", "14", 34, "Xiaomi 23078PND5G™ [5G]", "hu-HU")
        val params = ErrorReport.parameters(device, listOf(entry(0, "hiba")), JSONObject().put("theme", "dark")).toMap()
        assertEquals("menetrend-go", params["service"])
        assertEquals("Xiaomi 23078PND5G 5G", params["device"])
        assertEquals("v1.5.6", params["version"])
        assertEquals("""{"theme":"dark"}""", params["settings"])
        assertTrue(params["logs"]!!.contains("hiba"))
        assertFalse("callback" in params)
        val empty = ErrorReport.parameters(device.copy(locale = "not a locale!"), emptyList(), null).toMap()
        assertFalse("logs" in empty); assertFalse("locale" in empty); assertFalse("settings" in empty)
    }

    @Test fun reportLogsStayUnderTheLimit() {
        val log = (0 until 200).map { ErrorLogEntry(it.toLong(), false, "s", "m$it", "x".repeat(400)) }
        val logs = ErrorReport.parameters(ReportDevice("a.b", "1", 1, "debug", "14", 34, "d", "hu"), log, null).toMap()["logs"]!!
        assertTrue(logs.length <= ErrorReport.LOG_CHARS)
        assertTrue(logs.contains("m199"))
    }
}
