package io.github.itzaeksia.mnemosyne.data

import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.assertEquals

class FilterTest {
    private val zone = ZoneId.of("Europe/London")
    private val today = LocalDate.parse("2027-01-03")
    private fun pic(id: Long, at: String, shot: Boolean = true, album: String = "a", app: String? = "Chrome") = Pic(id, LocalDateTime.parse(at).atZone(zone).toInstant().toEpochMilli(), shot, album, album, app, 1, 1)
    private val pics = listOf(
        pic(1, "2027-01-03T00:00:00"), pic(2, "2027-01-02T23:59:59", app = "Maps"), pic(3, "2026-12-31T23:59:59", shot = false, album = "b", app = null),
        pic(4, "2026-06-01T00:30:00"), pic(5, "2024-01-01T00:00:00", app = null),
    )
    private fun ids(filter: Filter) = filter.keep(pics, zone).map { it.id }
    private val dates = Filter.dates(pics, today, zone).associateBy { it.label }

    @Test
    fun byDate() {
        assertEquals(listOf("Today", "Last 7 days", "Last 30 days", "2027", "2026", "2024"), dates.keys.toList())
        assertEquals(listOf(1L), ids(Filter(dates = dates["Today"])))
        assertEquals(listOf(1L, 2L, 3L), ids(Filter(dates = dates["Last 7 days"])))
        assertEquals(listOf(3L, 4L), ids(Filter(dates = dates["2026"])), "To the last second of the year")
    }

    @Test
    fun byKindAlbumAndApp() {
        assertEquals(pics, Filter().keep(pics, zone))
        assertEquals(listOf(3L), ids(Filter(screenshots = false)))
        assertEquals(listOf(3L), ids(Filter(album = Album("b", "Camera", 1, 3))))
        assertEquals(listOf(1L, 4L), ids(Filter(app = "Chrome")))
        assertEquals(emptyList(), ids(Filter(screenshots = false, app = "Chrome")))
        assertEquals(listOf("Chrome", "Maps"), Filter.apps(pics))
    }
}
