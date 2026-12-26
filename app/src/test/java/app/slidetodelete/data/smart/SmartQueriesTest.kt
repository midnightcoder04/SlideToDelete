package app.slidetodelete.data.smart

import app.slidetodelete.data.browse.BrowseQuery
import app.slidetodelete.data.browse.BrowseQueryBuilder
import app.slidetodelete.data.browse.BrowseQueryCodec
import app.slidetodelete.data.browse.FilterSpec
import app.slidetodelete.data.db.MediaEntity
import app.slidetodelete.data.db.SchemaDb
import app.slidetodelete.data.db.SmartRow
import app.slidetodelete.data.db.VisualState
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.swipe.DeckDefinition
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.DeckQueryBuilder
import app.slidetodelete.data.swipe.MediaFilter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/** The id-set filter and the smart-cleanup row query, run against the exported v5 schema. */
class SmartQueriesTest {

    private val db = SchemaDb(12)

    @After fun tearDown() = db.close()

    private fun member(set: String, id: Long) = db.exec("INSERT INTO smart_set_member (set_key, media_id) VALUES ('$set', $id)")

    @Test fun smartSetFilterMatchesOnlyMembersOfThatSet() {
        (1L..5L).forEach { db.media(it) }
        member("smart:duplicates", 2)
        member("smart:duplicates", 4)
        member("smart:blurry", 3)
        val spec = FilterSpec(smartSet = "smart:duplicates")
        val filter = spec.toMediaFilter(Instant.EPOCH, ZoneOffset.UTC)
        assertEquals(listOf(2L, 4L), db.longs(BrowseQueryBuilder.matchingIds(filter)).sorted())
        assertEquals(1, spec.activeCount)
        // As a deck it also excludes kept and staged items.
        db.keep(4)
        val deck = DeckDefinition(DeckId.Custom("filter:x"), filter, DeckOrder.NEWEST)
        assertEquals(listOf(2L), db.longs(DeckQueryBuilder.queue(deck, 0, 10)))
    }

    @Test fun photoRowsLeaveOutVideos() {
        db.media(1)
        db.media(2, type = MediaType.VIDEO)
        assertEquals(listOf(1L), db.longs(SmartQueries.photoRows()))
    }

    @Test fun smartSetArgFollowsPlaceholderOrder() {
        val clause = DeckQueryBuilder.filterClause(MediaFilter(minSizeBytes = 5, nameContains = "a", smartSetKey = "smart:x"))
        assertEquals(listOf<Any>(5L, "%a%", "smart:x"), clause.args)
        assertEquals(clause.args.size, clause.sql.count { it == '?' })
    }

    @Test fun existingFiltersSerialiseExactlyAsBefore() {
        // smartSet is null by default and omitted from JSON, so saved filters and deck hashes do not change.
        val encoded = BrowseQueryCodec.encode(BrowseQuery(filter = FilterSpec(minSizeBytes = 10)))
        assertFalse(encoded.contains("smartSet"))
        assertNull(BrowseQueryCodec.decode(encoded)!!.filter.smartSet)
        val withSet = BrowseQuery(filter = FilterSpec(smartSet = "smart:dark"))
        assertEquals("smart:dark", BrowseQueryCodec.decode(BrowseQueryCodec.encode(withSet))!!.filter.smartSet)
    }

    @Test fun rowsJoinAnalysisOnlyWhenTheChangeStampMatches() {
        db.media(1, size = 100, modifiedSeconds = 10)
        db.media(2, size = 200, modifiedSeconds = 20, path = "Pictures/Screenshots/")
        db.exec(
            "INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, full_hash, hash_failed, hash_source, visual_state, dhash, " +
                "sharpness, luminance, updated_at_millis) VALUES (1, 100, 10, 'F', 0, 1, 1, 7, 50.0, 90.0, 1)",
        )
        // Stale: the file changed after analysis.
        db.exec(
            "INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, full_hash, hash_failed, visual_state, " +
                "updated_at_millis) VALUES (2, 200, 19, 'G', 0, 1, 1)",
        )
        db.stage(2)
        val rows = db.query(SmartQueries.rows()) {
            listOf(getLong(0), if (isNull(columnIndex("full_hash"))) null else getText(columnIndex("full_hash")),
                getLong(columnIndex("is_photo")), getLong(columnIndex("is_screenshot")), getLong(columnIndex("is_staged")))
        }.sortedBy { it[0] as Long }
        assertEquals(listOf(listOf(1L, "F", 1L, 0L, 0L), listOf(2L, null, 0L, 1L, 1L)), rows)
    }

    @Test fun fullHashIsOnlyExposedWhenReadFromOriginalBytes() {
        db.media(1, size = 100)
        db.media(2, size = 100)
        db.media(3, size = 100)
        // 1: original bytes; 2: legacy/unknown source; 3: original withheld.
        listOf(1 to 1, 2 to 0, 3 to 2).forEach { (id, source) ->
            db.exec(
                "INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, full_hash, hash_failed, hash_source, " +
                    "visual_state, updated_at_millis) VALUES ($id, 100, 0, 'F', 0, $source, 1, 1)",
            )
        }
        val rows = db.query(SmartQueries.rows()) {
            listOf(getLong(0), if (isNull(columnIndex("full_hash"))) null else getText(columnIndex("full_hash")), getLong(columnIndex("hash_source")))
        }.sortedBy { it[0] as Long }
        assertEquals(listOf(listOf(1L, "F", 1L), listOf(2L, null, 0L), listOf(3L, null, 2L)), rows)
    }

    private fun androidx.sqlite.SQLiteStatement.columnIndex(name: String): Int =
        (0 until getColumnCount()).first { getColumnName(it) == name }
}

class SmartAnalysisTest {

    private var nextId = 1L

    private fun row(
        size: Long = 100,
        hash: String? = null,
        path: String = "DCIM/Camera/",
        added: Long = 1000,
        type: MediaType = MediaType.IMAGE,
        photo: Boolean = true,
        dhash: Long? = null,
        sharpness: Double? = null,
        luminance: Double? = null,
        visual: Int? = VisualState.DONE,
        kept: Boolean = false,
        staged: Boolean = false,
        taken: Long? = 1_000_000L,
        duration: Long? = null,
        screenshot: Boolean = false,
    ): SmartRow {
        val id = nextId++
        return SmartRow(
            MediaEntity(
                id, type, "content://x/$id", "f$id.jpg", size, taken, added, 0, 1, "b", path,
                if (type == MediaType.IMAGE) "image/jpeg" else "video/mp4", 100, 100, duration,
            ),
            fullHash = hash, hashSource = if (hash != null) 1 else null, dhash = dhash, sharpness = sharpness, luminance = luminance, visualState = visual,
            isPhoto = photo, isScreenshot = screenshot, isRecording = false, isKept = kept, isStaged = staged,
        )
    }

    @Test fun duplicateGroupsPreselectAllButTheKeeperAndNeverKeptOrStagedItems() {
        val rows = listOf(
            row(hash = "A", path = "Download/", added = 10),
            row(hash = "A", path = "DCIM/Camera/", added = 50), // keeper: camera folder
            row(hash = "A", path = "Pictures/", added = 60, kept = true), // kept: never pre-selected
            row(hash = "A", staged = true), // already staged: not shown
            row(hash = "B", size = 5),
            row(hash = "B", size = 5, kept = true), // keeper by the rules is 5, and 6 is kept: nothing to remove
            row(hash = "C", size = 7, kept = true),
            row(hash = "C", size = 7, kept = true), // nothing left to remove: group hidden
            row(hash = null),
        )
        val snapshot = SmartAnalysis.compute(rows)
        val groups = snapshot.duplicates.associateBy { it.hash }
        assertEquals(setOf("A"), groups.keys)
        assertEquals(2L, groups.getValue("A").defaultKeeperId)
        assertEquals(listOf(1L), groups.getValue("A").removable().map { it.id })
        // Changing the keeper re-selects the others (kept still excluded).
        assertEquals(listOf(2L), groups.getValue("A").removable(keeperId = 1L).map { it.id })
        val summary = SmartAnalysis.summary(SmartCard.DUPLICATES, snapshot, Instant.EPOCH, ZoneOffset.UTC)!!
        assertEquals(1, summary.count)
        assertEquals(100L, summary.bytes)
    }

    @Test fun similarGroupsSuggestTheSharpestAndSelectNothingByDefault() {
        val rows = listOf(
            row(dhash = 0L, sharpness = 10.0, taken = 1000),
            row(dhash = 1L, sharpness = 90.0, taken = 2000),
            row(dhash = 3L, sharpness = 40.0, taken = 3000, kept = true),
            row(dhash = 0L, sharpness = 50.0, taken = 9_000_000, photo = true), // far away in time
        )
        val group = SmartAnalysis.compute(rows).similar.single()
        assertEquals(listOf(1L, 2L, 3L), group.items.map { it.id })
        assertEquals(2L, group.bestId)
        assertEquals(listOf(1L), group.allButBest().map { it.id })
    }

    @Test fun homeSummaryCountsWhatAllButTheBestWouldStage() {
        val rows = listOf(
            row(dhash = 0L, sharpness = 10.0, taken = 1000),
            row(dhash = 1L, sharpness = 90.0, taken = 2000),
            row(dhash = 3L, sharpness = 40.0, taken = 3000, kept = true),
            row(dhash = 0L, sharpness = 50.0, taken = 9_000_000), // alone
            row(photo = false, screenshot = true, dhash = 0L, taken = 1500), // screenshots are not compared
        )
        val summary = SmartAnalysis.similarSummary(rows)
        val staged = SmartAnalysis.compute(rows).similar.flatMap { it.allButBest() }
        assertEquals(listOf(1L), staged.map { it.id })
        assertEquals(1, summary.groups)
        assertEquals(staged.size, summary.count)
        assertEquals(staged.sumOf { it.item.sizeBytes }, summary.bytes)
        assertTrue(summary.complete)
        assertTrue(summary.worthShowing)
    }

    @Test fun homeSummaryInvitesUntilEveryPhotoIsChecked() {
        val pending = SmartAnalysis.similarSummary(listOf(row(visual = VisualState.PENDING)))
        assertFalse(pending.complete)
        assertTrue(pending.worthShowing)
        assertFalse(SmartAnalysis.similarSummary(listOf(row(dhash = 0L))).worthShowing) // checked, nothing found
        assertFalse(SmartAnalysis.similarSummary(emptyList()).worthShowing) // no photos at all
    }

    @Test fun rankingsThresholdsAndExclusions() {
        val rows = listOf(
            row(sharpness = 5.0, luminance = 100.0),
            row(sharpness = 500.0, luminance = 100.0),
            row(sharpness = 1.0, luminance = 3.0), // dark: not in the blurry ranking
            row(sharpness = 2.0, luminance = 100.0, kept = true), // kept: not listed
            row(sharpness = 2.0, luminance = 100.0, visual = VisualState.PENDING), // not analysed yet
            row(photo = false, screenshot = true, sharpness = 1.0, luminance = 100.0),
            row(sharpness = 5_000.0, luminance = 10.0), // white text on black: dark but full of detail, not "dark"
        )
        val snapshot = SmartAnalysis.compute(rows)
        assertEquals(listOf(1L, 2L), snapshot.bySharpness.map { it.item.id })
        assertEquals(listOf(1L), SmartAnalysis.blurry(snapshot, Sensitivity.DEFAULT_BLUR).map { it.item.id })
        assertEquals(listOf(3L), SmartAnalysis.dark(snapshot, Sensitivity.DEFAULT_DARK).map { it.item.id })
        assertEquals(listOf(6L), snapshot.screenshots.map { it.id })
        assertEquals(6, snapshot.photoCount)
        assertEquals(5, snapshot.photosAnalyzed)
        assertFalse(snapshot.analysisComplete)
        assertTrue(Sensitivity.blurThreshold(1f) > Sensitivity.blurThreshold(0f))
    }

    @Test fun videosChatAndAge() {
        val rows = listOf(
            row(type = MediaType.VIDEO, photo = false, size = 60_000_000, duration = 30_000),
            row(type = MediaType.VIDEO, photo = false, size = 10_000_000, duration = 120_000),
            row(type = MediaType.VIDEO, photo = false, size = 70_000_000, duration = 90_000, path = "WhatsApp/Media/WhatsApp Video/Sent/"),
            row(screenshot = true, photo = false, taken = Instant.parse("2020-01-01T00:00:00Z").toEpochMilli()),
            row(screenshot = true, photo = false, taken = Instant.parse("2025-06-10T00:00:00Z").toEpochMilli()),
        )
        val snapshot = SmartAnalysis.compute(rows)
        assertEquals(listOf(3L, 1L), snapshot.largeVideos.map { it.id })
        assertEquals(listOf(2L, 3L), snapshot.longVideos.map { it.id })
        assertEquals(listOf(3L), snapshot.chat.map { it.item.id })
        val now = Instant.parse("2025-06-15T00:00:00Z")
        assertEquals(listOf(4L), SmartAnalysis.olderThan(snapshot.screenshots, AgePreset.DAYS_30, now, ZoneOffset.UTC).map { it.id })
        assertEquals(SmartCard.DUPLICATES, SmartCard.fromSetKey(SmartCard.DUPLICATES.setKey))
    }
}
