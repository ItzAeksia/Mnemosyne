package io.github.itzaeksia.mnemosyne.data

import java.time.LocalDate
import java.time.ZoneId

/** A stretch of time to look in, from the start of [from] to the end of [to]. */
data class Dates(val label: String, val from: LocalDate, val to: LocalDate)

data class Filter(val screenshots: Boolean? = null, val dates: Dates? = null, val album: Album? = null, val app: String? = null) {
    val any get() = this != Filter()

    fun keep(pics: List<Pic>, zone: ZoneId = ZoneId.systemDefault()): List<Pic> {
        if (!any) return pics
        val from = dates?.from?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: Long.MIN_VALUE
        val to = dates?.to?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: Long.MAX_VALUE
        return pics.filter { (screenshots == null || it.screenshot == screenshots) && it.taken in from until to && (album == null || it.albumId == album.id) && (app == null || it.app == app) }
    }

    companion object {
        /** The last week and month, then each year there are pictures from. */
        fun dates(pics: List<Pic>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Dates> =
            listOf(Dates("Today", today, today), Dates("Last 7 days", today.minusDays(6), today), Dates("Last 30 days", today.minusDays(29), today)) +
                pics.mapTo(sortedSetOf(reverseOrder())) { java.time.Instant.ofEpochMilli(it.taken).atZone(zone).year }.map { Dates("$it", LocalDate.of(it, 1, 1), LocalDate.of(it, 12, 31)) }

        /** The apps screenshots came from, the most common first. */
        fun apps(pics: List<Pic>): List<String> = pics.mapNotNull { it.app }.groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }
    }
}
