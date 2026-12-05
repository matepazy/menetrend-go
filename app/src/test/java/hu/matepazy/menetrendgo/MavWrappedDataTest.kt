package hu.matepazy.menetrendgo

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

class MavWrappedDataTest {
    private val source = File("src/main/assets/mav-wrapped-2026.json").readText()

    @Test fun bundledSnapshotReconcilesAndKeepsTheTwoPopulationsSeparate() {
        val data = MavWrappedSnapshot.parse(source)
        assertEquals(LocalDate.of(2026, 10, 31), data.through)
        assertEquals(929_806, data.railTrips)
        assertEquals(data.railTrips, data.railBands.sum())
        assertEquals(822_821, data.observations.arrivals)
        assertEquals(285, data.observations.observedDays)
        assertEquals(304, data.calendarDays)
        assertEquals(3_476_501, data.observations.delayMinutes)
        assertEquals(6.6143, data.observations.delayYears, 0.0001)
        assertEquals("2026. január–október", data.period)
    }

    @Test fun rejectsAnUpdatedCutoffWithoutTheCorrespondingMonth() {
        val invalid = JSONObject(source).put("through", "2026-11-30")
        assertThrows(IllegalArgumentException::class.java) { MavWrappedSnapshot.parse(invalid.toString()) }
    }

    @Test fun rejectsAReportWhereTheDelayBandsDisagreeWithTheRailTotal() {
        val invalid = JSONObject(source)
        invalid.getJSONArray("months").getJSONObject(0).put("railTrips", 94_284)
        assertThrows(IllegalArgumentException::class.java) { MavWrappedSnapshot.parse(invalid.toString()) }
    }

    @Test fun acceptsMissingSamplingDaysWithoutTreatingThemAsZeroDelay() {
        val partial = JSONObject(source)
        partial.getJSONObject("independent").put("observedThrough", "2026-10-30")
        val snapshot = MavWrappedSnapshot.parse(partial.toString())
        assertEquals(LocalDate.of(2026, 10, 30), snapshot.observations.observedThrough)
        assertEquals(LocalDate.of(2026, 10, 31), snapshot.through)
    }

    @Test fun seasonalBannerRetiresAfterJanuary() {
        assertFalse(wrappedBannerInSeason(LocalDate.of(2026, 11, 30)))
        assertTrue(wrappedBannerInSeason(LocalDate.of(2026, 12, 1)))
        assertTrue(wrappedBannerInSeason(LocalDate.of(2027, 1, 31)))
        assertFalse(wrappedBannerInSeason(LocalDate.of(2027, 2, 1)))
    }

    @Test fun coachPeakUsesTheMonthlyRateAndKeepsTheYearToDateCount() {
        val data = MavWrappedSnapshot.parse(source)
        assertEquals(54_234, data.coachLate20)
        assertEquals("január", data.coachWorstMonth.name)
        assertEquals(1.13, data.coachWorstMonth.coachLateRate, 0.01)
        assertTrue(data.coachRegionalRate > data.coachSuburbanRate)
    }

    @Test fun salesUseSeparateProductTotalsAndIntegerForintScenarios() {
        val sales = checkNotNull(MavWrappedSnapshot.parse(source).fareSales)
        assertEquals(3_527_850, sales.countryPasses)
        assertEquals(6_379_754, sales.countyPasses)
        assertEquals(9_907_604, sales.passes)
        assertEquals(11_778_534, sales.railReservations)
        assertEquals(254_689, sales.countryDayTickets)
        assertEquals(4_041_995, sales.countyDayTickets)
        assertEquals(4_296_684, sales.dayTickets)
        assertEquals(5_311_143_316L, sales.dayTicketListValue)
        assertEquals(12_696_504_030L, sales.reducedPassListValue)
        assertEquals(126_965_040_300L, sales.fullPassListValue)
    }

    @Test fun aLegacyOrPartialSalesSnapshotKeepsTheTransportStoryWithoutADilutedTotal() {
        val legacy = JSONObject(source)
        legacy.remove("archive")
        legacy.remove("fareForecast")
        legacy.getJSONArray("months").getJSONObject(0).remove("fareSales")
        val snapshot = MavWrappedSnapshot.parse(legacy.toString())
        assertEquals(929_806, snapshot.railTrips)
        assertNull(snapshot.fareSales)
        assertNull(snapshot.storyFareSales)
        assertNull(snapshot.archive)
    }

    @Test fun lateYearDelayTotalsIncludeDecemberOnce() {
        val snapshot = MavWrappedSnapshot.parse(source)
        val archive = checkNotNull(snapshot.archive)
        assertEquals(LocalDate.of(2026, 12, 4), archive.through)
        val (november, december) = archive.months
        assertEquals(30, november.days)
        assertEquals(1_265_540, november.stops)
        assertEquals(6.86, november.late15Rate, 0.001)
        assertEquals(4, december.days)
        assertEquals(191_547, december.stops)
        assertEquals(7.04, december.late15Rate, 0.001)
        val estimate = checkNotNull(archive.decemberEstimate)
        assertEquals(27, estimate.estimatedDays)
        assertEquals(91_694, estimate.late15Stops)
        assertEquals(78_217, estimate.estimatedLate15Stops)
        assertEquals(6.89, estimate.late15Rate, 0.001)
        assertTrue(archive.estimated)
        assertEquals(2_596_508, archive.stops)
        assertEquals(178_510, archive.late15Stops)
        assertEquals(6.875, archive.late15Rate, 0.001)
        assertEquals(3_476_501, snapshot.observations.delayMinutes)
    }

    @Test fun fareForecastAddsOnlyMissingMonthsToReportedTotals() {
        val snapshot = MavWrappedSnapshot.parse(source)
        val sales = checkNotNull(snapshot.storyFareSales)
        assertTrue(snapshot.salesEstimated)
        assertEquals(9_907_604, snapshot.fareSales?.passes)
        assertEquals(4_188_595, sales.countryPasses)
        assertEquals(11_850_656, sales.passes)
        assertEquals(5_198_321, sales.dayTickets)
        assertEquals(13_707_429, sales.railReservations)
        assertTrue(sales.dayTicketListValue > checkNotNull(snapshot.fareSales).dayTicketListValue)
    }

    @Test fun rejectsAnEstimateThatOverlapsMeasuredDecemberDays() {
        val invalid = JSONObject(source)
        invalid.getJSONObject("archive").getJSONObject("decemberEstimate").put("estimatedDays", 28)
        assertThrows(IllegalArgumentException::class.java) { MavWrappedSnapshot.parse(invalid.toString()) }
    }

    @Test fun comparisonsAreComputedFromTheSnapshotAndRoundedLikeEstimates() {
        val data = MavWrappedSnapshot.parse(source)
        assertEquals("1", wrappedRoughly(.3))
        assertEquals(wrappedNumber(1_400), wrappedRoughly(1_448.5))
        assertEquals(3, wrappedEveryNth(100 - data.worstLine.rate))
        assertTrue(WrappedQuips.worstLine(data).contains("minden 3. vonat"))
        assertTrue(WrappedQuips.worstTrain(data).startsWith("104 érkezésből egy sem"))
        assertTrue(WrappedQuips.balaton(data).contains("kb. ${wrappedNumber(1_400)} alkalommal"))
        assertTrue(WrappedQuips.hev(data).contains("kb. 2 nap alatt"))
        assertTrue(WrappedQuips.passes(data, checkNotNull(data.storyFareSales)).contains("minden 10. lakosnak"))
    }
}
