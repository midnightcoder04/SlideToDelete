package app.slidetodelete.data.stats

import app.slidetodelete.data.browse.BrowseRepository
import app.slidetodelete.data.map.StorageMapRepository
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.data.smart.SmartCleanupRepository
import app.slidetodelete.data.swipe.DeckId
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class StatsAttributionTest {

    @Test fun sourceTagsMatchTheScreensThatWriteThem() {
        assertEquals(BrowseRepository.SOURCE_KEY, FreedSource.BROWSE_KEY)
        assertEquals(StorageMapRepository.SOURCE_KEY, FreedSource.MAP_KEY)
        assertEquals(FreedSource.SMART_CLEANUP, FreedSource.fromDeckKey(SmartCleanupRepository.sourceKey(SmartCard.DUPLICATES)))
        assertEquals(FreedSource.BROWSER, FreedSource.fromDeckKey(BrowseRepository.SOURCE_KEY))
        assertEquals(FreedSource.STORAGE_MAP, FreedSource.fromDeckKey(StorageMapRepository.SOURCE_KEY))
        // The Audio screen stages with the audio deck's key, so both count as audio cleanup.
        assertEquals(FreedSource.AUDIO, FreedSource.fromDeckKey(FreedSource.AUDIO_KEY))
        assertEquals(FreedSource.AUDIO_KEY, app.slidetodelete.data.swipe.DeckId.Audio.key)
    }

    @Test fun deckKeysCountAsSwipe() {
        listOf(DeckId.All, DeckId.Screenshots, DeckId.Folder(3), DeckId.Month(2025, 1), DeckId.Custom("filter:abc"))
            .forEach { assertEquals(it.key, FreedSource.SWIPE, FreedSource.fromDeckKey(it.key)) }
        // A staged row that vanished between commit and lookup still counts, as swiping (the default).
        assertEquals(FreedSource.SWIPE, FreedSource.fromDeckKey(null))
    }

    @Test fun removedItemsAreGroupedBySource() {
        val result = FreedAttribution.bySource(
            listOf(100L to "all", 50L to "browse", 25L to "smart:duplicates", 10L to "smart:screenshots", 5L to null, 7L to "map"),
        )
        assertEquals(FreedAmount(105, 2), result[FreedSource.SWIPE])
        assertEquals(FreedAmount(50, 1), result[FreedSource.BROWSER])
        assertEquals(FreedAmount(35, 2), result[FreedSource.SMART_CLEANUP])
        assertEquals(FreedAmount(7, 1), result[FreedSource.STORAGE_MAP])
        assertEquals(null, result[FreedSource.COMPRESSION])
    }

    @Test fun breakdownNeverInventsHistory() {
        // 10 GB lifetime, of which only 3 GB were logged per source: 7 GB stay "before tracking".
        val b = SourceBreakdown.of(10_000, mapOf(FreedSource.SWIPE to 2_000L, FreedSource.COMPRESSION to 1_000L, FreedSource.FILES to 0L))
        assertEquals(mapOf(FreedSource.SWIPE to 2_000L, FreedSource.COMPRESSION to 1_000L), b.bySource)
        assertEquals(7_000L, b.unattributedBytes)
        // After a reset of the lifetime total the log can exceed it; never negative.
        assertEquals(0L, SourceBreakdown.of(500, mapOf(FreedSource.SWIPE to 2_000L)).unattributedBytes)
    }

    // --- Weekly bucketing ---------------------------------------------------------------------------------

    private fun millis(dateTime: String, zone: ZoneId) = LocalDateTime.parse(dateTime).atZone(zone).toInstant().toEpochMilli()

    @Test fun bucketsByLocalCalendarWeekOldestFirst() {
        val zone = ZoneId.of("Europe/Berlin")
        val now = millis("2026-03-18T12:00", zone) // Wednesday
        val events = listOf(
            FreedAt(millis("2026-03-16T00:00", zone), 10), // Monday 00:00, this week
            FreedAt(millis("2026-03-15T23:59", zone), 20), // Sunday before: last week
            FreedAt(millis("2026-03-02T09:00", zone), 30), // two weeks before this one
        )
        val weeks = WeeklyHistory.buckets(events, now, zone, DayOfWeek.MONDAY, weeks = 4)
        assertEquals(
            listOf(LocalDate.parse("2026-02-23"), LocalDate.parse("2026-03-02"), LocalDate.parse("2026-03-09"), LocalDate.parse("2026-03-16")),
            weeks.map { it.start },
        )
        assertEquals(listOf(0L, 30L, 20L, 10L), weeks.map { it.bytes })
    }

    @Test fun dstSpringForwardWeekIsStillOneWeek() {
        // Europe/Berlin jumps 02:00 -> 03:00 on Sunday 2026-03-29: that week has 167 hours.
        val zone = ZoneId.of("Europe/Berlin")
        val now = millis("2026-04-01T12:00", zone)
        val events = listOf(
            FreedAt(millis("2026-03-29T23:30", zone), 1), // last minutes of the short week
            FreedAt(millis("2026-03-30T00:10", zone), 2), // first minutes of the next week
            FreedAt(millis("2026-03-23T00:00", zone), 4), // start of the short week
        )
        val weeks = WeeklyHistory.buckets(events, now, zone, DayOfWeek.MONDAY, weeks = 2)
        assertEquals(listOf(LocalDate.parse("2026-03-23"), LocalDate.parse("2026-03-30")), weeks.map { it.start })
        assertEquals(listOf(5L, 2L), weeks.map { it.bytes })
    }

    @Test fun dstFallBackWeekKeepsTheRepeatedHourInItsWeek() {
        // America/New_York falls back 02:00 -> 01:00 on Sunday 2026-11-01; Sunday-start weeks.
        val zone = ZoneId.of("America/New_York")
        val now = millis("2026-11-04T12:00", zone)
        val repeatedHour = LocalDateTime.parse("2026-11-01T01:30").atZone(zone).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        val events = listOf(FreedAt(repeatedHour, 7), FreedAt(millis("2026-10-31T23:59", zone), 3))
        val weeks = WeeklyHistory.buckets(events, now, zone, DayOfWeek.SUNDAY, weeks = 2)
        assertEquals(listOf(LocalDate.parse("2026-10-25"), LocalDate.parse("2026-11-01")), weeks.map { it.start })
        assertEquals(listOf(3L, 7L), weeks.map { it.bytes })
    }

    @Test fun sameInstantFallsInDifferentWeeksInDifferentZones() {
        // Sunday 23:30 in London is already Monday 07:30 in Tokyo.
        val instant = millis("2026-06-14T23:30", ZoneId.of("Europe/London"))
        val now = instant + 3 * 24 * 3_600_000L
        val london = WeeklyHistory.buckets(listOf(FreedAt(instant, 1)), now, ZoneId.of("Europe/London"), DayOfWeek.MONDAY, 2)
        val tokyo = WeeklyHistory.buckets(listOf(FreedAt(instant, 1)), now, ZoneId.of("Asia/Tokyo"), DayOfWeek.MONDAY, 2)
        assertEquals(listOf(1L, 0L), london.map { it.bytes })
        assertEquals(listOf(0L, 1L), tokyo.map { it.bytes })
    }

    @Test fun futureAndOutOfWindowEventsAreIgnored() {
        val zone = ZoneId.of("UTC")
        val now = millis("2026-01-07T00:00", zone)
        val events = listOf(FreedAt(now + 1, 9), FreedAt(millis("2025-01-01T00:00", zone), 9), FreedAt(now, 1))
        assertEquals(1L, WeeklyHistory.buckets(events, now, zone, DayOfWeek.MONDAY, 3).sumOf { it.bytes })
    }

    @Test fun windowStartCoversTheOldestWeek() {
        val zone = ZoneId.of("Europe/Berlin")
        val now = millis("2026-03-18T12:00", zone)
        val start = WeeklyHistory.windowStartMillis(now, zone, DayOfWeek.MONDAY, 4)
        assertEquals(true, start <= millis("2026-02-23T00:00", zone))
    }
}
