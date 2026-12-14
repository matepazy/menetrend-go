package hu.matepazy.menetrendgo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceStatusTest {
    private val page = """{"publicGroupList":[
        {"id":5,"name":"Portfolio","monitorList":[{"id":10,"name":"Error reporting API"}]},
        {"id":2,"name":"MenetrendGO","monitorList":[{"id":4,"name":"MenetrendGO Website"},{"id":2,"name":"MÁV Live GraphQL API"},
            {"id":3,"name":"utas.hu Live API"},{"id":11,"name":"Transitous API"}]}]}"""

    private fun beats(vararg status: Pair<Int, Int>) = """{"heartbeatList":{${status.joinToString(",") { (id, s) ->
        "\"$id\":[{\"status\":1},{\"status\":$s}]" }}}}"""

    @Test fun allUpMeansNoIssues() =
        assertTrue(ServiceStatus.parse(page, beats(2 to 1, 3 to 1, 4 to 0, 10 to 1, 11 to 1)).isEmpty())

    @Test fun mavDownIsMajorOthersMinor() {
        val issues = ServiceStatus.parse(page, beats(2 to 0, 3 to 0, 10 to 0, 11 to 1))
        assertEquals(listOf(StatusService.Mav, StatusService.Utas, StatusService.Reports), issues.map { it.service })
        assertEquals(StatusSeverity.Major, ServiceStatus.severity(issues))
        assertEquals(StatusSeverity.Minor, issues[1].severity)
        assertEquals("3 szolgáltatás zavara", ServiceStatus.headline(issues))
    }

    @Test fun pendingCountsOnlyForMavAndMaintenanceIsBlue() {
        val issues = ServiceStatus.parse(page, beats(2 to 2, 3 to 2, 11 to 3))
        assertEquals(listOf(StatusService.Mav, StatusService.Transitous), issues.map { it.service })
        assertEquals(listOf(StatusSeverity.Minor, StatusSeverity.Maintenance), issues.map { it.severity })
        assertTrue(issues[1].maintenance)
    }

    private fun withNotes(incidents: String = "[]", maintenance: String = "[]") =
        page.replaceFirst("{", """{"incidents":$incidents,"maintenanceList":$maintenance,""")

    @Test fun incidentsNamingTheAppShowByStyle() {
        val notes = withNotes(incidents = """[
            {"style":"danger","title":"MÁV adatforrás leállt","content":"A **MÁVPlusz** API nem válaszol. [Részletek](https://x)"},
            {"style":"info","title":"MenetrendGO frissítés","content":"Rövid kimaradás"},
            {"style":"danger","title":"Fridge Derby down","content":"Game server restarting"}]""")
        val issues = ServiceStatus.parse(notes, beats(2 to 1))
        assertEquals(listOf("MÁV adatforrás leállt", "MenetrendGO frissítés"), issues.map { it.title })
        assertEquals(listOf(StatusSeverity.Major, StatusSeverity.Minor), issues.map { it.severity })
        assertEquals("A MÁVPlusz API nem válaszol. Részletek", issues[0].text)
        assertEquals(listOf(StatusService.Mav), issues[0].services)
        assertTrue(issues[1].services.isEmpty())
    }

    @Test fun maintenanceIsBlueAndReplacesTheMonitorBeat() {
        val notes = withNotes(maintenance = """[{"title":"Transitous maintenance","description":"Feed rebuild","status":"under-maintenance"},
            {"title":"Still Website migration","description":""}]""")
        val issues = ServiceStatus.parse(notes, beats(11 to 3, 10 to 0))
        assertEquals(listOf(StatusService.Reports, null), issues.map { it.service })
        assertEquals(StatusSeverity.Maintenance, issues[1].severity)
        assertEquals(listOf(StatusService.Transitous), issues[1].services)
        assertEquals("2 szolgáltatási értesítés", ServiceStatus.headline(issues))
        assertEquals(StatusSeverity.Minor, ServiceStatus.severity(issues))
    }

    @Test fun notesSurviveMissingHeartbeatsAndBrokenParts() {
        val notes = withNotes(incidents = "\"oops\"", maintenance = """[{"title":"utas.hu karbantartás"}]""")
        val issues = ServiceStatus.parse(notes, null)
        assertEquals("utas.hu karbantartás", ServiceStatus.headline(issues))
        assertEquals(StatusSeverity.Maintenance, ServiceStatus.severity(issues))
    }

    @Test fun mentionsNeedAWholeWord() {
        assertEquals(null, ServiceStatus.mentions("Caveman website down"))
        assertEquals(listOf(StatusService.Mav), ServiceStatus.mentions("MÁV-adatok"))
        assertEquals(listOf(StatusService.Reports), ServiceStatus.mentions("Hibabejelentő leállás"))
    }

    @Test fun missingMonitorsAndBrokenPagesAreIgnored() {
        val renamed = page.replace("MÁV Live GraphQL API", "Something else")
        assertTrue(ServiceStatus.parse(renamed, beats(2 to 0)).isEmpty())
        assertTrue(ServiceStatus.parse("<html>404</html>", beats(2 to 0)).isEmpty())
        assertTrue(ServiceStatus.parse(page, "{}").isEmpty())
        assertTrue(ServiceStatus.parse(page, """{"heartbeatList":{"2":[]}}""").isEmpty())
    }

    @Test fun singleIssueHeadline() =
        assertEquals("A MÁV adatai nem érhetők el", ServiceStatus.headline(ServiceStatus.parse(page, beats(2 to 0))))
}
