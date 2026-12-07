package hu.matepazy.menetrendgo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FooterVehicleTest {
    private val festive = FooterVehicle.entries.filter { it.festive }.toSet()

    @Test fun festiveVehiclesRunFromDecemberToTheThirdOfJanuary() {
        listOf("2026-12-01", "2026-12-24", "2026-12-31", "2027-01-01", "2027-01-03").map(LocalDate::parse).forEach {
            assertTrue("$it", FooterVehicle.rotation(it).containsAll(festive))
        }
        listOf("2026-11-30", "2027-01-04", "2027-07-15").map(LocalDate::parse).forEach {
            assertFalse("$it", FooterVehicle.rotation(it).any { v -> v.festive })
            assertEquals(FooterVehicle.entries.size - festive.size, FooterVehicle.rotation(it).size)
        }
    }

    @Test fun threeFestiveVehicles() = assertEquals(setOf(FooterVehicle.FenyHev, FooterVehicle.FenySzili, FooterVehicle.FenyBzmot), festive)
}
