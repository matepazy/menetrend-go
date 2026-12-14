package hu.matepazy.menetrendgo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DevSimulationTest {
    private val stop = Station("dev:a", "A", 47.5, 19.0)
    private val leg = Leg("BUS", 0, 600_000, stop, stop.copy(id = "dev:b"), "1", "trip", false, 0, emptyList(), "")
    private fun departure(i: Int, offline: Boolean = false) =
        StopDeparture("t$i", "B", ServiceTime(i * 60_000L, i * 60_000L, false), "", false, leg, offline = offline)

    @Test fun hostsAreClassifiedByDomain() {
        assertEquals(DevHost.Mav, DevHost.of("https://mavplusz.hu/otp2-backend/otp/routers/default/index/graphql"))
        assertEquals(DevHost.Utas, DevHost.of("https://utas.hu/api/query/v1/ws"))
        assertEquals(DevHost.Other, DevHost.of("https://evilmavplusz.hu/"))
        assertEquals(DevHost.Other, DevHost.of("not a url"))
    }

    @Test fun faultsFollowTheChosenProvider() {
        assertEquals(DevFault.Unreachable, DevSimulation.fault(DevSettings(deviceOffline = true), DevHost.Other, 99))
        assertEquals(DevFault.Unreachable, DevSimulation.fault(DevSettings(mavDown = true), DevHost.Mav, 99))
        assertNull(DevSimulation.fault(DevSettings(mavDown = true), DevHost.Utas, 99))
        assertEquals(DevFault.Unreachable, DevSimulation.fault(DevSettings(othersDown = true), DevHost.Other, 99))
        assertNull(DevSimulation.fault(DevSettings(othersDown = true), DevHost.Mav, 0))
    }

    @Test fun errorRateUsesTheRoll() {
        val settings = DevSettings(errorPercent = 10)
        assertEquals(DevFault.ServerError, DevSimulation.fault(settings, DevHost.Mav, 9))
        assertNull(DevSimulation.fault(settings, DevHost.Mav, 10))
        assertNull(DevSimulation.fault(DevSettings(), DevHost.Mav, 0))
        assertEquals(DevFault.ServerError, DevSimulation.fault(DevSettings(errorPercent = 100), DevHost.Mav, 99))
    }

    @Test fun delayBecomesALiveEstimateButNotOnOfflineRows() {
        val out = DevSimulation.departures(listOf(departure(0), departure(1, offline = true)), DevSettings(delayMinutes = 5))
        assertEquals(300_000L, out[0].time.estimate)
        assertTrue(out[0].time.realtime && out[0].time.changed)
        assertEquals(60_000L, out[1].time.estimate)
        assertFalse(out[1].time.realtime)
    }

    @Test fun everyNthServiceIsCancelledAndKeepsItsTime() {
        val out = DevSimulation.departures((0 until 6).map { departure(it) }, DevSettings(delayMinutes = 3, cancelEvery = 3))
        assertEquals(listOf(false, false, true, false, false, true), out.map { it.cancelled })
        assertEquals(2 * 60_000L, out[2].time.estimate)
        assertTrue(DevSimulation.departures(listOf(departure(0)), DevSettings(cancelEvery = 1)).single().cancelled)
    }

    @Test fun noSimulationLeavesTheListUntouched() {
        val list = listOf(departure(0))
        assertTrue(DevSimulation.departures(list, DevSettings(mavDown = true)) === list)
    }

    @Test fun statusSamplesMatchTheirSeverity() {
        StatusSeverity.entries.forEach { severity ->
            val issues = DevSimulation.statusIssues(severity)
            assertEquals(severity, ServiceStatus.severity(issues))
            assertTrue(ServiceStatus.headline(issues).isNotBlank())
        }
    }

    @Test fun summaryNamesEveryActiveSimulation() {
        assertFalse(DevSettings().active)
        assertTrue(DevSettings().summary().isEmpty())
        val all = DevSettings(true, true, true, true, 500, 10, StatusSeverity.Major, 1440, 5, 2, DevLocation.Keleti)
        assertTrue(all.active)
        assertEquals(11, all.summary().size)
    }

    @Test fun offsetLabelsReadNaturally() {
        assertEquals("nincs", DevSimulation.offsetLabel(0))
        assertEquals("+1 óra", DevSimulation.offsetLabel(60))
        assertEquals("−1 nap", DevSimulation.offsetLabel(-1440))
        assertEquals("+3 nap 2 óra 5 perc", DevSimulation.offsetLabel(3 * 1440 + 125))
    }

    @Test fun networkLogIsBoundedAndCapped() {
        val entry = NetLogEntry(1, 0, "GET", "https://mavplusz.hu/a?lat=47.5", DevHost.Mav, 200, 5, 10, null, null, null, null)
        val log = (1..NetLogFormat.MAX_ENTRIES + 5).fold(emptyList<NetLogEntry>()) { acc, i -> NetLogFormat.append(acc, entry.copy(id = i.toLong())) }
        assertEquals(NetLogFormat.MAX_ENTRIES, log.size)
        assertEquals((NetLogFormat.MAX_ENTRIES + 5).toLong(), log.last().id)
        assertEquals("mavplusz.hu/a", NetLogFormat.shortUrl(entry.url))
        assertTrue(NetLogFormat.cap("x".repeat(20), 10)!!.startsWith("x".repeat(10) + "\n…"))
        assertEquals("1.5 MB", NetLogFormat.size(1_572_864))
        assertEquals("2 KB", NetLogFormat.size(2000))
    }
}
