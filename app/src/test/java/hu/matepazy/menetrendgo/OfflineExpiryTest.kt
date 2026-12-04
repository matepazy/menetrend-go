package hu.matepazy.menetrendgo

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class OfflineExpiryTest {
    private val today = LocalDate.of(2026, 12, 4)
    private fun feed(id: String, last: LocalDate) = InstalledOfflineFeed(id, "Feed $id", OfflineFeedGroup.entries.first(), null, 1, 0, 0, 0, today, last, 1, 1)
    private fun item(id: String, stage: OfflineExpiryStage, last: LocalDate = today) = OfflineExpiryItem(id, "Feed $id", last, stage)

    @Test fun stagesMatchTheOfflineScreen() {
        assertNull(offlineExpiryStage(today.plusDays(4), today))
        assertEquals(OfflineExpiryStage.Soon, offlineExpiryStage(today.plusDays(3), today))
        assertEquals(OfflineExpiryStage.Soon, offlineExpiryStage(today, today))
        assertEquals(OfflineExpiryStage.Expired, offlineExpiryStage(today.minusDays(1), today))
        for (days in -2L..6L) assertEquals(offlineValidity(today.plusDays(days), today).second, offlineExpiryStage(today.plusDays(days), today) != null)
    }

    @Test fun itemsSkipValidFeeds() {
        val items = OfflineExpiry.items(listOf(feed("a", today.plusDays(20)), feed("b", today.plusDays(1)), feed("c", today.minusDays(2))), today)
        assertEquals(listOf("b" to OfflineExpiryStage.Soon, "c" to OfflineExpiryStage.Expired), items.map { it.id to it.stage })
    }

    @Test fun announcesOnlyNewStages() {
        val items = listOf(item("a", OfflineExpiryStage.Soon), item("b", OfflineExpiryStage.Expired))
        assertFalse(OfflineExpiry.due(items, mapOf("a" to OfflineExpiryStage.Soon, "b" to OfflineExpiryStage.Expired)))
        assertTrue(OfflineExpiry.due(items, mapOf("a" to OfflineExpiryStage.Soon, "b" to OfflineExpiryStage.Soon)))
        assertTrue(OfflineExpiry.due(items, mapOf("a" to OfflineExpiryStage.Soon)))
        assertFalse(OfflineExpiry.due(emptyList(), emptyMap()))
    }

    @Test fun singleFeedIsNamed() {
        val soon = OfflineExpiry.notice(listOf(item("a", OfflineExpiryStage.Soon, LocalDate.of(2026, 12, 6))))!!
        assertEquals("Hamarosan lejár egy offline menetrend", soon.title)
        assertTrue(soon.text.startsWith("Feed a: dec. 6. után"))
        assertEquals("Lejárt egy offline menetrend", OfflineExpiry.notice(listOf(item("a", OfflineExpiryStage.Expired)))!!.title)
    }

    @Test fun severalFeedsAreCountedNotListed() {
        val soon = OfflineExpiry.notice(listOf(item("a", OfflineExpiryStage.Soon), item("b", OfflineExpiryStage.Soon)))!!
        assertEquals("2 offline menetrend hamarosan lejár", soon.title)
        val expired = OfflineExpiry.notice(listOf(item("a", OfflineExpiryStage.Expired), item("b", OfflineExpiryStage.Expired)))!!
        assertEquals("2 offline menetrend lejárt", expired.title)
        val mixed = OfflineExpiry.notice(listOf(item("a", OfflineExpiryStage.Expired), item("b", OfflineExpiryStage.Soon), item("c", OfflineExpiryStage.Soon)))!!
        assertEquals("3 offline menetrend lejár", mixed.title)
        assertTrue(mixed.text.startsWith("1 lejárt, 2 hamarosan lejár."))
        for (notice in listOf(soon, expired, mixed)) assertFalse("Feed" in notice.title + notice.text)
        assertNull(OfflineExpiry.notice(emptyList()))
    }
}
