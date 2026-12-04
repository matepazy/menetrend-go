package hu.matepazy.menetrendgo

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDateTime

class LightVehiclesTest {
    private val catalog = LightCatalog.parse(File("src/main/assets/fenyjarmuvek.json").readText())
    private fun at(value: String) = LocalDateTime.parse(value).atZone(Budapest).toInstant()
    private fun vehicle(mode: String, name: String, plate: String = "", uic: String = "") =
        Vehicle("1:trip", name, "", mode, 47.5, 19.0, registration = plate, uicCode = uic)

    @Test fun bundledRosterParses() {
        assertEquals(LightCatalog.SCHEMA, 1)
        assertTrue(catalog.vehicles.any { it.name == "Fény Szili" && it.trips.size > 20 })
    }

    @Test fun tripKeysDropWordsAndPadding() {
        assertEquals("2617", lightTripKey("2617 személyvonat"))
        assertEquals("318/44", lightTripKey("318/0044"))
        assertEquals("318/44", lightTripKey("318/44"))
        assertEquals("H1328", lightTripKey("H1328 HÉV"))
        assertEquals("", lightTripKey("Vonat"))
    }

    @Test fun rosteredRunMatchesOnItsDayOnly() {
        val train = vehicle("RAIL", "2028 személyvonat")
        assertEquals("Fény Szili", catalog.match(train, at("2026-12-04T19:20"))?.vehicle?.name)
        assertFalse(catalog.match(train, at("2026-12-04T19:20"))!!.confirmed)
        assertNull(catalog.match(train, at("2026-12-05T19:20")))
        // A bus with the same number is not the train.
        assertNull(catalog.match(vehicle("COACH", "2028"), at("2026-12-04T19:20")))
    }

    @Test fun overnightRunStillMatchesAfterMidnight() {
        assertNotNull(catalog.match(vehicle("RAIL", "9068 személyvonat"), at("2026-12-06T00:10")))
    }

    @Test fun reportedLocomotiveConfirmsOrOverridesTheRoster() {
        // As MÁVPlusz reported the Szili on 4 December 2026: UIC 91 55 0431 095-3.
        val szili = catalog.match(vehicle("RAIL", "8218 személyvonat", uic = "915504310953"), at("2026-12-20T10:00"))
        assertEquals("Fény Szili", szili?.vehicle?.name)
        assertTrue(szili!!.confirmed)
        // Another locomotive on a rostered run means the run was swapped.
        assertNull(catalog.match(vehicle("RAIL", "2028 személyvonat", uic = "915504331702"), at("2026-12-04T19:20")))
        // Out of season the number means nothing.
        assertNull(catalog.match(vehicle("RAIL", "2028 személyvonat", uic = "915504310953"), at("2027-03-01T19:20")))
    }

    @Test fun coachRunsMatchByRouteAndRunNumber() {
        assertEquals("Fény Busz", catalog.match(vehicle("COACH", "318/156"), at("2026-12-04T20:45"))?.vehicle?.name)
        assertNull(catalog.match(vehicle("COACH", "318/152"), at("2026-12-04T20:45")))
        // The daily Pécs coach runs every day of its season.
        assertNotNull(catalog.match(vehicle("COACH", "1134/18"), at("2026-12-28T12:00")))
        assertNull(catalog.match(vehicle("COACH", "1134/18"), at("2026-12-28T22:00")))
    }

    @Test fun plateIdentifiesTheSantaBus() {
        val match = catalog.match(vehicle("COACH", "Járat", plate = "JSZ-369"), at("2026-12-05T16:30"))
        assertEquals("Mikulás Busz", match?.vehicle?.name)
    }

    @Test fun legsUseTheirTripShortName() {
        val stop = Station("", "", 0.0, 0.0)
        val start = at("2026-12-04T15:00").toEpochMilli()
        val leg = Leg("COACH", start, start, stop, stop, "318", "hkir:x", false, 0, emptyList(), "", tripShortName = "318/71")
        assertEquals("Fény Busz", catalog.match(leg, null)?.vehicle?.name)
    }

    @Test fun departureBoardRowsMatchByTheirTripLabel() {
        val json = org.json.JSONObject("""{"stop":{"gtfsId":"1:esz","name":"Esztergom","stoptimesWithoutPatterns":[
            {"serviceDay":${at("2026-12-04T00:00").epochSecond},"scheduledDeparture":${20 * 3600 + 35 * 60},"realtimeDeparture":${20 * 3600 + 35 * 60},
             "realtime":false,"realtimeState":"SCHEDULED","pickupType":"SCHEDULED","headsign":"Budapest-Nyugati",
             "trip":{"gtfsId":"1:2061","tripShortName":"2061 személyvonat","route":{"mode":"RAIL","shortName":"Z72"}}}]}}""")
        val departure = parseStopDepartures(json, at("2026-12-04T20:00").toEpochMilli()).single()
        assertEquals("Fény Szili", catalog.match(departure)?.vehicle?.name)
    }

    @Test fun mavTripNoticeNamesTheVehicle() {
        val stop = Station("", "", 0.0, 0.0)
        val start = at("2026-12-20T10:00").toEpochMilli()
        // A run the website roster does not list yet, marked by MÁV's own notice.
        val leg = Leg("RAIL", start, start, stop, stop, "2061 személyvonat", "1:x", false, 0, emptyList(), "",
            alerts = listOf(MavAlert("a", "", "Fénymozdony.")))
        val match = catalog.match(leg, null)
        assertEquals("Fény Szili", match?.vehicle?.name)
        assertEquals(LightEvidence.Notice, match?.evidence)
        // Ordinary notices mention nothing festive.
        assertNull(catalog.match(leg.copy(alerts = listOf(MavAlert("b", "", "Pótlóbusz közlekedik."))), null))
        // The general word picks the in-season vehicle of the same kind.
        assertEquals("Fény Bz", catalog.notice("RAIL", listOf("Fény-Bz közlekedik"), at("2026-12-20T10:00"))?.vehicle?.name)
    }

    @Test fun seasonWordsFindDecoratedVehiclesInMapSearch() {
        val now = at("2026-12-04T19:20")
        val vehicles = listOf(vehicle("RAIL", "2028 személyvonat"), vehicle("RAIL", "2030 személyvonat").copy(id = "1:other"))
        val search = VehicleSearch(vehicles) { v -> catalog.match(v, now)?.let(catalog::searchLabels).orEmpty() }
        assertEquals(listOf("1:trip"), search.filter("fényjárművek").map { it.id })
        assertEquals(listOf("1:trip"), search.filter("fény szili").map { it.id })
    }
}
