package hu.matepazy.menetrendgo

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class MoreSummaryTest {
    private val today = LocalDate.of(2026, 12, 14)
    private fun pass(expires: LocalDate) = Pass("p$expires", "", today.minusDays(30), expires)

    @Test fun passSummaries() {
        assertEquals("Nincs bérlet", passesSummary(emptyList(), today))
        assertEquals("Nincs érvényes bérlet", passesSummary(listOf(pass(today.minusDays(1))), today))
        assertEquals("1 érvényes · lejár: ma", passesSummary(listOf(pass(today), pass(today.minusDays(3))), today))
        assertEquals("2 érvényes · lejár: holnap", passesSummary(listOf(pass(today.plusDays(1)), pass(today.plusDays(9))), today))
        assertEquals("1 érvényes · lejár: dec. 31.", passesSummary(listOf(pass(LocalDate.of(2026, 12, 31))), today))
    }

    @Test fun savedSummaries() {
        assertEquals("Még üres", savedSummary(0, 0))
        assertEquals("3 utazás · 2 útvonal", savedSummary(3, 2))
        assertEquals("1 útvonal", savedSummary(0, 1))
    }
}
