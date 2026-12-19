package app.slidetodelete.data.browse

import app.slidetodelete.data.db.SchemaDb
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.swipe.DeckDefinition
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.DeckQueryBuilder
import app.slidetodelete.data.swipe.MediaFilter
import app.slidetodelete.data.swipe.MediaKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Every browser filter clause, their combination, the browser sort orders and bind-argument order, run as real
 * SQL against a database built from the current exported schema.
 */
class BrowseFilterQueryTest {

    private val db = SchemaDb(12)
    private val zone = ZoneOffset.UTC
    private val now = Instant.parse("2025-06-15T12:00:00Z")

    @After fun tearDown() = db.close()

    private fun matching(spec: FilterSpec): List<Long> =
        db.longs(BrowseQueryBuilder.matchingIds(spec.toMediaFilter(now, zone))).sorted()

    private fun ordered(order: DeckOrder, spec: FilterSpec = FilterSpec()): List<Long> =
        db.longs(BrowseQueryBuilder.matchingIds(spec.toMediaFilter(now, zone), order))

    private fun millisAgo(days: Long) = now.minus(Duration.ofDays(days)).toEpochMilli()

    // --- type -------------------------------------------------------------------------------------

    @Test fun kindsPartitionTheLibrary() {
        db.media(1)
        db.media(2, path = "Pictures/Screenshots/")
        db.media(3, mime = "image/gif", name = "funny.gif")
        db.media(4, type = MediaType.VIDEO)
        db.media(5, type = MediaType.VIDEO, path = "DCIM/Screen recordings/")
        db.media(6, type = MediaType.VIDEO, name = "Screen_recording_20240101_101010.mp4", path = "Movies/")
        db.media(7, type = MediaType.VIDEO, name = "screen-20240101-101010.mp4", path = "Movies/")
        db.media(8, path = null, bucketName = null, mime = null) // unknown path and MIME: still a photo
        db.media(9, type = MediaType.VIDEO, path = "DCIM/ScreenRecorder/")
        db.media(10, bucketName = "Screenshots", path = null)

        fun of(vararg kinds: MediaKind) = matching(FilterSpec(kinds = kinds.toSet()))
        assertEquals(listOf(1L, 8L), of(MediaKind.PHOTO))
        assertEquals(listOf(2L, 10L), of(MediaKind.SCREENSHOT))
        assertEquals(listOf(3L), of(MediaKind.ANIMATED))
        assertEquals(listOf(4L), of(MediaKind.VIDEO))
        assertEquals(listOf(5L, 6L, 7L, 9L), of(MediaKind.SCREEN_RECORDING))
        assertEquals(listOf(1L, 4L, 8L), of(MediaKind.PHOTO, MediaKind.VIDEO))

        // Every item is in exactly one kind.
        val all = (1L..10L).toList()
        assertEquals(all, of(*MediaKind.entries.toTypedArray()))
        assertEquals(all.size, MediaKind.entries.sumOf { of(it).size })
    }

    // --- size -------------------------------------------------------------------------------------

    @Test fun sizePresetsAndCustomRange() {
        db.media(1, size = 5_000_000)
        db.media(2, size = 10_000_000)
        db.media(3, size = 50_000_000)
        db.media(4, size = 150_000_000)
        db.media(5, size = 2_000_000_000)
        fun preset(p: SizePreset) = matching(FilterSpec(minSizeBytes = p.minBytes))
        assertEquals(listOf(2L, 3L, 4L, 5L), preset(SizePreset.OVER_10_MB))
        assertEquals(listOf(4L, 5L), preset(SizePreset.OVER_100_MB))
        assertEquals(listOf(5L), preset(SizePreset.OVER_1_GB))
        // Lower bound inclusive, upper bound exclusive.
        assertEquals(listOf(2L, 3L), matching(FilterSpec(minSizeBytes = 10_000_000, maxSizeBytes = 150_000_000)))
        assertEquals(listOf(1L), matching(FilterSpec(maxSizeBytes = 10_000_000)))
        assertEquals(SizePreset.OVER_100_MB, FilterSpec(minSizeBytes = 100_000_000).sizePreset)
    }

    // --- date -------------------------------------------------------------------------------------

    @Test fun relativeDatePresets() {
        listOf(3L, 20L, 100L, 200L, 400L, 800L).forEachIndexed { i, days -> db.media(i + 1L, takenMillis = millisAgo(days)) }
        fun preset(p: DatePreset) = matching(FilterSpec(date = DateRule(preset = p)))
        assertEquals(listOf(1L), preset(DatePreset.LAST_7_DAYS))
        assertEquals(listOf(1L, 2L), preset(DatePreset.LAST_30_DAYS))
        assertEquals(listOf(4L, 5L, 6L), preset(DatePreset.OLDER_THAN_6_MONTHS))
        assertEquals(listOf(5L, 6L), preset(DatePreset.OLDER_THAN_1_YEAR))
        assertEquals(listOf(6L), preset(DatePreset.OLDER_THAN_2_YEARS))
    }

    @Test fun yearMonthAndCustomRange() {
        db.media(1, takenMillis = Instant.parse("2024-01-01T00:00:00Z").toEpochMilli())
        db.media(2, takenMillis = Instant.parse("2024-02-29T23:59:59Z").toEpochMilli())
        db.media(3, takenMillis = Instant.parse("2024-03-01T00:00:00Z").toEpochMilli())
        db.media(4, takenMillis = Instant.parse("2023-12-31T23:59:59Z").toEpochMilli())
        db.media(5, takenMillis = Instant.parse("2025-01-01T00:00:00Z").toEpochMilli())
        fun date(rule: DateRule) = matching(FilterSpec(date = rule))
        assertEquals(listOf(1L, 2L, 3L), date(DateRule(year = 2024)))
        assertEquals(listOf(2L), date(DateRule(year = 2024, month = 2)))
        assertEquals(listOf(2L, 3L), date(DateRule(fromDay = "2024-02-29", toDay = "2024-03-01")))
        assertEquals(listOf(3L, 5L), date(DateRule(fromDay = "2024-03-01")))
        assertEquals(listOf(4L), date(DateRule(toDay = "2023-12-31")))
        // Malformed bounds and an out-of-range month are ignored rather than failing.
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), date(DateRule(fromDay = "garbage")))
        assertEquals(listOf(1L, 2L, 3L), date(DateRule(year = 2024, month = 13)))
        // A preset wins over a year, a year over a custom range.
        assertEquals(listOf(1L, 2L, 3L, 4L), date(DateRule(preset = DatePreset.OLDER_THAN_6_MONTHS, year = 2030)))
        assertEquals(listOf(5L), date(DateRule(year = 2025, fromDay = "2024-01-01")))
    }

    @Test fun calendarDatesUseTheGivenZone() {
        // 23:30 UTC on 31 Jan is already 1 Feb in Berlin.
        db.media(1, takenMillis = Instant.parse("2024-01-31T23:30:00Z").toEpochMilli())
        val spec = FilterSpec(date = DateRule(year = 2024, month = 2))
        assertEquals(emptyList<Long>(), db.longs(BrowseQueryBuilder.matchingIds(spec.toMediaFilter(now, ZoneOffset.UTC))))
        val berlin = ZoneId.of("Europe/Berlin")
        assertEquals(listOf(1L), db.longs(BrowseQueryBuilder.matchingIds(spec.toMediaFilter(now, berlin))))
    }

    // --- folder, duration, resolution, name ------------------------------------------------------

    @Test fun folderMultiSelect() {
        db.media(1, bucketId = 1); db.media(2, bucketId = 2); db.media(3, bucketId = 3); db.media(4, bucketId = null)
        assertEquals(listOf(1L, 3L), matching(FilterSpec(bucketIds = setOf(3, 1))))
        assertEquals(listOf(2L), matching(FilterSpec(bucketIds = setOf(2))))
    }

    @Test fun durationMatchesVideosOnly() {
        db.media(1) // image: no duration
        db.media(2, type = MediaType.VIDEO, durationMillis = 5_000)
        db.media(3, type = MediaType.VIDEO, durationMillis = 10_000)
        db.media(4, type = MediaType.VIDEO, durationMillis = 59_000)
        db.media(5, type = MediaType.VIDEO, durationMillis = 60_000)
        db.media(6, type = MediaType.VIDEO, durationMillis = 360_000)
        fun preset(p: DurationPreset) = matching(FilterSpec(minDurationMillis = p.minMillis, maxDurationMillis = p.maxMillis))
        assertEquals(listOf(2L), preset(DurationPreset.UNDER_10_SECONDS))
        assertEquals(listOf(5L, 6L), preset(DurationPreset.OVER_1_MINUTE))
        assertEquals(listOf(6L), preset(DurationPreset.OVER_5_MINUTES))
        assertEquals(listOf(3L, 4L), matching(FilterSpec(minDurationMillis = 10_000, maxDurationMillis = 60_000)))
    }

    @Test fun resolutionPresets() {
        db.media(1, type = MediaType.VIDEO, width = 3840, height = 2160)
        db.media(2, type = MediaType.VIDEO, width = 2160, height = 3840) // portrait 4K
        db.media(3, type = MediaType.VIDEO, width = 1920, height = 1080)
        db.media(4, type = MediaType.VIDEO, width = null, height = null)
        db.media(5, width = 6000, height = 4000) // 24 MP
        db.media(6, width = 4000, height = 3000) // 12 MP
        db.media(7, width = 800, height = 600)
        db.media(8, width = 0, height = 0) // unknown
        db.media(9, width = null, height = null)
        db.media(10, width = 8000, height = 4000) // large but checked against 4K video: an image
        fun preset(p: ResolutionPreset) = matching(FilterSpec(resolution = p))
        assertEquals(listOf(1L, 2L), preset(ResolutionPreset.VIDEO_4K))
        assertEquals(listOf(5L, 10L), preset(ResolutionPreset.PHOTO_LARGE))
        assertEquals(listOf(7L), preset(ResolutionPreset.IMAGE_SMALL))
    }

    @Test fun nameSearchIsLiteralAndCaseInsensitive() {
        db.media(1, name = "IMG_2024.jpg")
        db.media(2, name = "img2024.jpg")
        db.media(3, name = "100%_done.png")
        db.media(4, name = "a_b.png")
        db.media(5, name = "axb.png")
        db.media(6, name = "back\\slash.png")
        db.media(7, name = "it's.png")
        fun name(q: String) = matching(FilterSpec(nameQuery = q))
        assertEquals(listOf(1L), name("img_")) // '_' is not a wildcard
        assertEquals(listOf(3L), name("100%"))
        assertEquals(listOf(4L), name("a_b"))
        assertEquals(listOf(6L), name("\\"))
        assertEquals(listOf(7L), name("it's")) // quotes are bound, not concatenated
        assertEquals(listOf(1L, 2L), name("  IMG  "))
        assertEquals((1L..7L).toList(), name("   "))
    }

    @Test fun keptAndStagedAreShownByDefaultAndCanBeHidden() {
        (1L..4L).forEach { db.media(it) }
        db.keep(1)
        db.stage(2)
        assertEquals(listOf(1L, 2L, 3L, 4L), matching(FilterSpec()))
        assertEquals(listOf(2L, 3L, 4L), matching(FilterSpec(hideKept = true)))
        assertEquals(listOf(1L, 3L, 4L), matching(FilterSpec(hideStaged = true)))
        assertEquals(listOf(3L, 4L), matching(FilterSpec(hideKept = true, hideStaged = true)))

        // The grid query flags them for badges (is_kept, is_staged; is_protected follows since schema v8).
        val flags = db.query(BrowseQueryBuilder.rows(MediaFilter(), DeckOrder.NAME)) {
            Triple(getLong(0), getLong(getColumnCount() - 3), getLong(getColumnCount() - 2))
        }
        assertEquals(listOf(Triple(1L, 1L, 0L), Triple(2L, 0L, 1L), Triple(3L, 0L, 0L), Triple(4L, 0L, 0L)), flags)
    }

    @Test fun everyFilterCombined() {
        val bigLongTrip = { id: Long, change: (MutableMap<String, Any?>) -> Unit ->
            val p = mutableMapOf<String, Any?>(
                "type" to MediaType.VIDEO, "size" to 200_000_000L, "taken" to millisAgo(10), "name" to "trip_$id.mp4",
                "bucket" to 2L, "duration" to 120_000L, "w" to 3840, "h" to 2160,
            )
            change(p)
            db.media(
                id, type = p["type"] as MediaType, size = p["size"] as Long, takenMillis = p["taken"] as Long,
                name = p["name"] as String, bucketId = p["bucket"] as Long, durationMillis = p["duration"] as Long?,
                width = p["w"] as Int, height = p["h"] as Int, path = "DCIM/Camera/",
            )
        }
        bigLongTrip(1) {}
        bigLongTrip(2) { it["size"] = 50_000_000L }
        bigLongTrip(3) { it["taken"] = millisAgo(60) }
        bigLongTrip(4) { it["bucket"] = 3L }
        bigLongTrip(5) { it["duration"] = 30_000L }
        bigLongTrip(6) { it["w"] = 1920; it["h"] = 1080 }
        bigLongTrip(7) { it["name"] = "holiday_7.mp4" }
        bigLongTrip(8) { it["type"] = MediaType.IMAGE; it["duration"] = null }
        bigLongTrip(9) {}
        db.keep(9)
        val spec = FilterSpec(
            kinds = setOf(MediaKind.VIDEO),
            minSizeBytes = SizePreset.OVER_100_MB.minBytes,
            date = DateRule(preset = DatePreset.LAST_30_DAYS),
            bucketIds = setOf(2),
            minDurationMillis = DurationPreset.OVER_1_MINUTE.minMillis,
            resolution = ResolutionPreset.VIDEO_4K,
            nameQuery = "TRIP",
            hideKept = true,
        )
        assertEquals(listOf(1L), matching(spec))
        assertEquals(8, spec.activeCount)
    }

    // --- sorting ----------------------------------------------------------------------------------

    @Test fun browserSortOrders() {
        db.media(1, size = 300, name = "b.jpg", bucketName = "Camera", bucketId = 1, takenMillis = 1_000)
        db.media(2, size = 100, name = "A.jpg", bucketName = "camera roll", bucketId = 2, takenMillis = 3_000)
        db.media(3, type = MediaType.VIDEO, size = 300, name = "c.mp4", bucketName = null, bucketId = null, durationMillis = 5_000, takenMillis = 2_000)
        db.media(4, type = MediaType.VIDEO, size = 200, name = "a.mp4", bucketName = "Camera", bucketId = 1, durationMillis = 9_000, takenMillis = 4_000)
        db.media(5, size = 100, name = "B.png", bucketName = "Downloads", bucketId = 3, takenMillis = 5_000)
        assertEquals(listOf(5L, 4L, 2L, 3L, 1L), ordered(DeckOrder.NEWEST))
        assertEquals(listOf(1L, 3L, 2L, 4L, 5L), ordered(DeckOrder.OLDEST))
        assertEquals(listOf(3L, 1L, 4L, 5L, 2L), ordered(DeckOrder.LARGEST))
        assertEquals(listOf(2L, 5L, 4L, 1L, 3L), ordered(DeckOrder.SMALLEST))
        // Case-insensitive, ties broken by id.
        assertEquals(listOf(2L, 4L, 1L, 5L, 3L), ordered(DeckOrder.NAME))
        // Videos by length, then images (largest first).
        assertEquals(listOf(4L, 3L, 1L, 5L, 2L), ordered(DeckOrder.LONGEST))
        // Folders A-Z (case-insensitive), newest first inside, items without a folder last.
        assertEquals(listOf(4L, 1L, 2L, 5L, 3L), ordered(DeckOrder.FOLDER))
    }

    @Test fun gridRowsUseTheSameOrderAsSelectAll() {
        (1L..30L).forEach { db.media(it, size = (it * 37) % 11, name = "n${(it * 7) % 5}.jpg", takenMillis = (it * 13) % 7, bucketId = it % 4) }
        for (order in DeckOrder.entries.filter { it != DeckOrder.RANDOM }) {
            val rows = db.longs(BrowseQueryBuilder.rows(MediaFilter(), order))
            assertEquals(order.name, ordered(order), rows)
            assertEquals(order.name, (1L..30L).toList(), rows.sorted())
        }
    }

    // --- bind arguments ---------------------------------------------------------------------------

    private val fullFilter = MediaFilter(
        types = setOf(MediaType.VIDEO, MediaType.IMAGE),
        bucketIds = setOf(9, 3),
        dateFromMillis = 10,
        dateToMillis = 20,
        screenshotsOnly = true,
        kinds = setOf(MediaKind.SCREEN_RECORDING, MediaKind.PHOTO),
        minSizeBytes = 30,
        maxSizeBytes = 40,
        minDurationMillis = 50,
        maxDurationMillis = 60,
        minLongEdgePx = 70,
        minPixels = 80,
        maxPixels = 90,
        nameContains = "x%y",
        excludeKept = true,
        excludeStaged = true,
    )

    @Test fun bindArgumentsFollowPlaceholderOrder() {
        val clause = DeckQueryBuilder.filterClause(fullFilter)
        assertEquals(
            listOf<Any>("IMAGE", "VIDEO", 3L, 9L, 10L, 20L, 30L, 40L, 50L, 60L, 70, 80L, 90L, "%x\\%y%"),
            clause.args,
        )
        assertEquals(clause.args.size, clause.sql.count { it == '?' })
    }

    @Test fun everyQueryBindsCleanlyWithAFullFilter() {
        db.media(1)
        val deck = DeckDefinition(DeckId.Custom("filter:x"), fullFilter, DeckOrder.RANDOM)
        val queries = listOf(
            BrowseQueryBuilder.rows(fullFilter, DeckOrder.FOLDER),
            BrowseQueryBuilder.summary(fullFilter),
            BrowseQueryBuilder.matchingIds(fullFilter, DeckOrder.NAME),
            DeckQueryBuilder.queue(deck, randomSeed = 5, limit = 10),
            DeckQueryBuilder.stats(deck),
            DeckQueryBuilder.keptIds(deck),
        )
        for (q in queries) {
            assertEquals(q.sql, q.args.size, q.sql.count { it == '?' })
            db.query(q) { getColumnCount() } // binds every argument and runs
        }
    }

    @Test fun summaryCountsAndSums() {
        db.media(1, size = 10, bucketId = 1); db.media(2, size = 20, bucketId = 2); db.media(3, size = 30, bucketId = 2)
        val sum = db.query(BrowseQueryBuilder.summary(FilterSpec(bucketIds = setOf(2)).toMediaFilter(now, zone))) { getLong(0) to getLong(1) }
        assertEquals(listOf(2L to 50L), sum)
        val empty = db.query(BrowseQueryBuilder.summary(FilterSpec(bucketIds = setOf(99)).toMediaFilter(now, zone))) { getLong(0) to getLong(1) }
        assertEquals(listOf(0L to 0L), empty)
    }

    @Test fun deckOfAFilterAlwaysHidesKeptAndStaged() {
        (1L..4L).forEach { db.media(it) }
        db.keep(1)
        db.stage(2)
        val query = BrowseQuery(filter = FilterSpec(), sort = DeckOrder.OLDEST)
        val deck = query.toDeckDefinition(DeckId.Custom("filter:abc"), now, zone)
        assertEquals(listOf(3L, 4L), db.longs(DeckQueryBuilder.queue(deck, 0, 10)))
        assertTrue(query.filter.toMediaFilter(now, zone).let { !it.excludeKept && !it.excludeStaged })
    }
}
