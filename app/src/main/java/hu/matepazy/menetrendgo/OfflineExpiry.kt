package hu.matepazy.menetrendgo

import java.time.LocalDate

/** Where a downloaded timetable stands; null while it still has more than three days of trips. Matches [offlineValidity]. */
enum class OfflineExpiryStage { Soon, Expired }

internal fun offlineExpiryStage(lastServiceDay: LocalDate, today: LocalDate): OfflineExpiryStage? = when {
    lastServiceDay.isBefore(today) -> OfflineExpiryStage.Expired
    !lastServiceDay.isAfter(today.plusDays(3)) -> OfflineExpiryStage.Soon
    else -> null
}

data class OfflineExpiryItem(val id: String, val name: String, val lastServiceDay: LocalDate, val stage: OfflineExpiryStage)

data class OfflineExpiryNotice(val title: String, val text: String)

object OfflineExpiry {
    fun items(installed: List<InstalledOfflineFeed>, today: LocalDate) = installed.mapNotNull { feed ->
        offlineExpiryStage(feed.lastServiceDay, today)?.let { OfflineExpiryItem(feed.id, feed.name, feed.lastServiceDay, it) }
    }

    /** True when some timetable reached a stage the rider has not yet been told about. */
    fun due(items: List<OfflineExpiryItem>, notified: Map<String, OfflineExpiryStage>) = items.any { notified[it.id] != it.stage }

    /** One notification for every timetable that needs attention: a single one by name, several only as counts. */
    fun notice(items: List<OfflineExpiryItem>): OfflineExpiryNotice? {
        if (items.isEmpty()) return null
        val hint = "Frissítsd, amikor van internet."
        items.singleOrNull()?.let { item ->
            return if (item.stage == OfflineExpiryStage.Expired)
                OfflineExpiryNotice("Lejárt egy offline menetrend", "${item.name}: ${offlineDayLabel(item.lastServiceDay)} óta nincs benne járat. $hint")
            else OfflineExpiryNotice("Hamarosan lejár egy offline menetrend", "${item.name}: ${offlineDayLabel(item.lastServiceDay)} után nincs benne járat. $hint")
        }
        val expired = items.count { it.stage == OfflineExpiryStage.Expired }
        val soon = items.size - expired
        return when {
            soon == 0 -> OfflineExpiryNotice("$expired offline menetrend lejárt", "Ezekben már nincs járat. $hint")
            expired == 0 -> OfflineExpiryNotice("$soon offline menetrend hamarosan lejár", "Legfeljebb 3 napig van bennük járat. $hint")
            else -> OfflineExpiryNotice("${items.size} offline menetrend lejár", "$expired lejárt, $soon hamarosan lejár. $hint")
        }
    }
}
