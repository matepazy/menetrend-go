package hu.matepazy.menetrendgo

import org.junit.Assert.*
import org.junit.Test

class PayAndGoTest {
    private fun bus(plate: String, lat: Double = 47.19, lon: Double = 18.41, mode: String = "BUS") =
        Vehicle("1:trip", "32", "", mode, lat, lon, registration = plate)

    @Test fun platesOfBothSeriesMatchInAnySpelling() {
        assertTrue(PayAndGo.plate("RVY-123"))
        assertTrue(PayAndGo.plate("rvy 007"))
        assertTrue(PayAndGo.plate("AA CM-512"))
        assertTrue(PayAndGo.plate("AACM599"))
        assertFalse(PayAndGo.plate("AA CM-612"))
        assertFalse(PayAndGo.plate("RVZ-123"))
        assertFalse(PayAndGo.plate("RVY-12"))
        assertFalse(PayAndGo.plate(""))
    }

    @Test fun onlyBusesInSzekesfehervarCount() {
        assertTrue(PayAndGo.supports(bus("RVY-123")))
        assertTrue(PayAndGo.supports(bus("AA CM-501", mode = "COACH")))
        // The same bus in Budapest, or a train with a matching number, is not a Pay&Go ride.
        assertFalse(PayAndGo.supports(bus("RVY-123", 47.50, 19.04)))
        assertFalse(PayAndGo.supports(bus("RVY-123", mode = "RAIL")))
        assertFalse(PayAndGo.supports(bus("ABC-123")))
    }

    @Test fun searchFindsThemByName() {
        assertTrue("Pay&Go" in PayAndGo.searchLabels(bus("RVY-123")))
        assertTrue(PayAndGo.searchLabels(bus("ABC-123")).isEmpty())
    }

    private fun leg(mode: String = "BUS", lat: Double = 47.19, lon: Double = 18.41) =
        Leg(mode, 0, 0, Station("", "Székesfehérvár, autóbusz-állomás", lat, lon), Station("", "Székesfehérvár, Hadiárva utca", lat, lon),
            "14", "1:trip", true, 0, emptyList(), "",
            services = listOf(MavService("Alacsonypadlós", 65, "MNR2007", null, null, "", "")))

    @Test fun legGainsAnOnboardServiceOnlyWithAKnownPlate() {
        val services = PayAndGo.services(leg(), "AA CM-512")
        assertEquals(2, services.size)
        val payAndGo = services.last()
        assertEquals(R.drawable.ic_pay_and_go, payAndGo.icon)
        assertFalse(payAndGo.ticketRule)
        assertEquals(AmenityPriority.CardPayment, AmenityPriority.of(payAndGo))
        assertTrue(payAndGo in departureAmenities(services))
        assertEquals("Székesfehérvár, autóbusz-állomás – Székesfehérvár, Hadiárva utca", payAndGo.section)
        // An unassigned vehicle stays unknown; other plates, places and modes get nothing.
        assertEquals(1, PayAndGo.services(leg(), null).size)
        assertEquals(1, PayAndGo.services(leg(), "ABC-123").size)
        assertEquals(1, PayAndGo.services(leg(lat = 47.5, lon = 19.04), "RVY-123").size)
        assertEquals(1, PayAndGo.services(leg("RAIL"), "RVY-123").size)
    }
}
