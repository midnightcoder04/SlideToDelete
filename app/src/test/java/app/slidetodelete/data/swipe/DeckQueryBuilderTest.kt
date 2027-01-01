package app.slidetodelete.data.swipe

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.slidetodelete.data.db.MediaSql
import app.slidetodelete.data.media.MediaType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Runs the generated deck SQL against a real SQLite database built from the exported Room schema, so filters,
 * exclusions, ordering and bind-argument order are all checked end to end.
 */
class DeckQueryBuilderTest {

    private lateinit var db: SQLiteConnection

    @Before fun setUp() {
        db = BundledSQLiteDriver().open(":memory:")
        val schema = Json.parseToJsonElement(File(SCHEMA).readText()).jsonObject.getValue("database").jsonObject
        for (entity in schema.getValue("entities").jsonArray) {
            val e = entity.jsonObject
            val table = e.getValue("tableName").jsonPrimitive.content
            db.execSQL(e.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            e["indices"]?.jsonArray?.forEach {
                db.execSQL(it.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            }
        }
    }

    @After fun tearDown() = db.close()

    // --- fixtures --------------------------------------------------------------------------------

    private fun media(
        id: Long,
        type: MediaType = MediaType.IMAGE,
        size: Long = 100,
        takenMillis: Long? = 1_000_000L + id,
        modifiedSeconds: Long = 0,
        addedSeconds: Long = 500,
        bucketId: Long? = 1,
        bucketName: String? = "Camera",
        path: String? = "DCIM/Camera/",
    ) {
        db.prepare(
            "INSERT INTO media_item (id, media_type, uri, display_name, size_bytes, date_taken_millis, date_added_seconds, " +
                "date_modified_seconds, bucket_id, bucket_name, relative_path, mime_type, width, height, duration_millis, effective_date_millis) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, NULL, NULL, NULL, ?)",
        ).use { st ->
            st.bindLong(1, id)
            st.bindText(2, type.name)
            st.bindText(3, "content://media/external/images/media/$id")
            st.bindText(4, "IMG_$id.jpg")
            st.bindLong(5, size)
            if (takenMillis == null) st.bindNull(6) else st.bindLong(6, takenMillis)
            st.bindLong(7, addedSeconds)
            st.bindLong(8, modifiedSeconds)
            if (bucketId == null) st.bindNull(9) else st.bindLong(9, bucketId)
            if (bucketName == null) st.bindNull(10) else st.bindText(10, bucketName)
            if (path == null) st.bindNull(11) else st.bindText(11, path)
            // As MediaEntity derives it: date taken, else modified, else added.
            st.bindLong(12, takenMillis ?: ((if (modifiedSeconds > 0) modifiedSeconds else addedSeconds) * 1000))
            st.step()
        }
    }

    private fun keep(id: Long, deck: String = "all") =
        db.execSQL("INSERT INTO keep_decision (media_id, decided_at_millis, deck_key) VALUES ($id, 1, '$deck')")

    private fun stage(id: Long, deck: String = "all") =
        db.execSQL("INSERT INTO staged_deletion (media_id, staged_at_millis, deck_key) VALUES ($id, 1, '$deck')")

    private fun later(id: Long, deck: String) =
        db.execSQL("INSERT INTO swipe_action (deck_key, media_id, decision, created_at_millis) VALUES ('$deck', $id, 'LATER', 1)")

    private fun ids(q: SqlQuery): List<Long> = db.prepare(q.sql).use { st ->
        q.args.forEachIndexed { i, a -> st.bind(i + 1, a) }
        buildList { while (st.step()) add(st.getLong(0)) }
    }

    private fun stats(q: SqlQuery): List<Long> = db.prepare(q.sql).use { st ->
        q.args.forEachIndexed { i, a -> st.bind(i + 1, a) }
        check(st.step())
        List(st.getColumnCount()) { st.getLong(it) }
    }

    private fun androidx.sqlite.SQLiteStatement.bind(index: Int, arg: Any) = when (arg) {
        is Long -> bindLong(index, arg)
        is Int -> bindLong(index, arg.toLong())
        is String -> bindText(index, arg)
        else -> error("unexpected arg type ${arg::class}")
    }

    private fun deck(id: DeckId, filter: MediaFilter = MediaFilter(), order: DeckOrder = DeckOrder.NEWEST) =
        DeckDefinition(id, filter, order)

    // --- tests -----------------------------------------------------------------------------------

    @Test fun queueExcludesKeptStagedAndSkippedInThisSession() {
        (1L..6L).forEach { media(it) }
        keep(1, deck = "folder:9") // kept in another deck: still hidden everywhere
        stage(2)
        later(3, deck = "all")
        later(4, deck = "videos") // skipped in a different deck's session: still shown here
        val all = deck(DeckId.All, order = DeckOrder.OLDEST)
        assertEquals(listOf(4L, 5L, 6L), ids(DeckQueryBuilder.queue(all, 0, 10)))
    }

    @Test fun statsCountWholeDeckUndecidedAndRemaining() {
        media(1, size = 10); media(2, size = 20); media(3, size = 30); media(4, size = 40)
        keep(1); stage(2); later(3, "all")
        // item_count, total_bytes, undecided_count, undecided_bytes, remaining_count
        assertEquals(listOf(4L, 100L, 2L, 70L, 1L), stats(DeckQueryBuilder.stats(deck(DeckId.All))))
    }

    @Test fun emptyDeckStatsAreZero() {
        assertEquals(listOf(0L, 0L, 0L, 0L, 0L), stats(DeckQueryBuilder.stats(deck(DeckId.All))))
    }

    @Test fun ordersAreDeterministic() {
        media(1, size = 300, takenMillis = 3_000)
        media(2, size = 100, takenMillis = 1_000)
        media(3, size = 300, takenMillis = 2_000)
        media(4, size = 200, takenMillis = 2_000)
        assertEquals(listOf(1L, 4L, 3L, 2L), ids(DeckQueryBuilder.queue(deck(DeckId.All, order = DeckOrder.NEWEST), 0, 10)))
        assertEquals(listOf(2L, 3L, 4L, 1L), ids(DeckQueryBuilder.queue(deck(DeckId.All, order = DeckOrder.OLDEST), 0, 10)))
        assertEquals(listOf(3L, 1L, 4L, 2L), ids(DeckQueryBuilder.queue(deck(DeckId.Largest, order = DeckOrder.LARGEST), 0, 10)))
    }

    @Test fun effectiveDateFallsBackToModifiedThenAdded() {
        media(1, takenMillis = null, modifiedSeconds = 5, addedSeconds = 1) // 5_000 ms
        media(2, takenMillis = null, modifiedSeconds = 0, addedSeconds = 3) // 3_000 ms
        media(3, takenMillis = 4_000)
        assertEquals(listOf(2L, 3L, 1L), ids(DeckQueryBuilder.queue(deck(DeckId.All, order = DeckOrder.OLDEST), 0, 10)))
        val window = MediaFilter(dateFromMillis = 3_000, dateToMillis = 5_000)
        assertEquals(listOf(2L, 3L), ids(DeckQueryBuilder.queue(deck(DeckId.All, window, DeckOrder.OLDEST), 0, 10)))
    }

    @Test fun randomOrderIsAStableShuffleOfTheWholeDeck() {
        (1L..50L).forEach { media(it) }
        val random = deck(DeckId.Random, order = DeckOrder.RANDOM)
        val a = ids(DeckQueryBuilder.queue(random, 12345, 100))
        assertEquals((1L..50L).toList(), a.sorted())
        assertEquals(a, ids(DeckQueryBuilder.queue(random, 12345, 100)))
        assertNotEquals(a, ids(DeckQueryBuilder.queue(random, 999, 100)))
        assertNotEquals((1L..50L).toList(), a)
        // Negative or huge seeds are normalised rather than overflowing.
        assertEquals(50, ids(DeckQueryBuilder.queue(random, Long.MIN_VALUE, 100)).size)
    }

    @Test fun randomMultiplierIsInRangeForAnySeed() {
        listOf(0L, 1L, 2L, -1L, 12345L, Long.MIN_VALUE, Long.MAX_VALUE, Int.MAX_VALUE.toLong()).forEach { seed ->
            val k = DeckQueryBuilder.randomMultiplier(seed)
            assertTrue("seed $seed -> $k", k in 2L..2_147_483_646L)
        }
        assertNotEquals(DeckQueryBuilder.randomMultiplier(1), DeckQueryBuilder.randomMultiplier(2))
    }

    @Test fun undoneItemReturnsToTheFrontInEveryOrder() {
        (1L..5L).forEach { media(it, size = 100 * it) }
        for (order in DeckOrder.entries) {
            val d = deck(DeckId.All, order = order)
            val before = ids(DeckQueryBuilder.queue(d, 77, 10))
            stage(before[0])
            assertEquals(before.drop(1), ids(DeckQueryBuilder.queue(d, 77, 10)))
            db.execSQL("DELETE FROM staged_deletion")
            assertEquals(before, ids(DeckQueryBuilder.queue(d, 77, 10)))
        }
    }

    @Test fun queueIdsIsTheWholeQueueInTheSameOrder() {
        (1L..12L).forEach { media(it, size = 100 * (it % 5), takenMillis = 1_000 * (it % 4)) }
        keep(3); stage(5); later(7, "all"); later(8, "videos")
        for (order in DeckOrder.entries) {
            val d = deck(DeckId.All, order = order)
            val queue = ids(DeckQueryBuilder.queue(d, 77, 100))
            assertEquals(9, queue.size)
            assertEquals(queue, ids(DeckQueryBuilder.queueIds(d, 77)))
        }
        val videos = deck(DeckId.All, MediaFilter(types = setOf(MediaType.VIDEO)))
        assertEquals(emptyList<Long>(), ids(DeckQueryBuilder.queueIds(videos, 77)))
    }

    @Test fun itemsByIdSkipsTheOnesThatAreGone() {
        (1L..4L).forEach { media(it) }
        assertEquals(listOf(2L, 4L), ids(DeckQueryBuilder.items(listOf(4, 2, 99))).sorted())
    }

    @Test fun limitIsApplied() {
        (1L..10L).forEach { media(it) }
        assertEquals(3, ids(DeckQueryBuilder.queue(deck(DeckId.All), 0, 3)).size)
    }

    @Test fun typeBucketAndScreenshotFilters() {
        media(1, type = MediaType.VIDEO, bucketId = 2)
        media(2, bucketId = 2, bucketName = "Screenshots", path = "Pictures/Screenshots/")
        media(3, bucketId = 3, bucketName = "Shots", path = "DCIM/Screenshots/")
        media(4, bucketId = 3, bucketName = "screenshots", path = null)
        media(5, bucketId = 4)
        fun q(f: MediaFilter) = ids(DeckQueryBuilder.queue(deck(DeckId.All, f, DeckOrder.OLDEST), 0, 10))
        assertEquals(listOf(1L), q(MediaFilter(types = setOf(MediaType.VIDEO))))
        assertEquals(listOf(1L, 2L), q(MediaFilter(bucketIds = setOf(2))))
        assertEquals(listOf(1L, 2L, 3L, 4L), q(MediaFilter(bucketIds = setOf(3, 2))))
        assertEquals(listOf(2L, 3L, 4L), q(MediaFilter(screenshotsOnly = true)))
        assertEquals(listOf(2L), q(MediaFilter(bucketIds = setOf(2), screenshotsOnly = true, types = setOf(MediaType.IMAGE))))
    }

    @Test fun keptIdsAreLimitedToTheDeck() {
        media(1, bucketId = 1); media(2, bucketId = 2); media(3, bucketId = 2)
        keep(1); keep(2)
        val folder2 = deck(DeckId.Folder(2), MediaFilter(bucketIds = setOf(2)))
        assertEquals(listOf(2L), ids(DeckQueryBuilder.keptIds(folder2)))
    }

    @Test fun filterClauseForEmptyFilterMatchesAllPhotosAndVideos() {
        // Since schema v8 audio shares media_item; "no type restriction" means photos and videos, never audio.
        val clause = DeckQueryBuilder.filterClause(MediaFilter())
        assertEquals(MediaSql.IS_VISUAL, clause.sql)
        assertTrue(clause.args.isEmpty())
    }

    @Test fun filterArgsFollowPlaceholderOrder() {
        val clause = DeckQueryBuilder.filterClause(
            MediaFilter(types = setOf(MediaType.VIDEO, MediaType.IMAGE), bucketIds = setOf(9, 3), dateFromMillis = 10, dateToMillis = 20),
        )
        assertEquals(listOf<Any>("IMAGE", "VIDEO", 3L, 9L, 10L, 20L), clause.args)
        assertEquals(clause.args.size, clause.sql.count { it == '?' })
    }

    private companion object {
        // Unit tests run with the module directory as working directory.
        const val SCHEMA = "schemas/app.slidetodelete.data.db.AppDatabase/12.json"
    }
}
