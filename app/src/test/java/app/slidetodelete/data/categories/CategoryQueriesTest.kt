package app.slidetodelete.data.categories

import app.slidetodelete.data.browse.BrowseQuery
import app.slidetodelete.data.browse.BrowseQueryCodec
import app.slidetodelete.data.browse.FilterSpec
import app.slidetodelete.data.db.SchemaDb
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.smart.SmartQueries
import app.slidetodelete.data.swipe.DeckDefinition
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.DeckQueryBuilder
import app.slidetodelete.data.swipe.SqlQuery
import app.slidetodelete.data.swipe.definition
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/**
 * Category decks, the Browse category filter and the smart rows, as real SQL on the exported v11 schema.
 *
 * Fixture (all food at 0.8 unless noted): 1 plain, 2 favourite (protected), 3 in protected album 9, 4 kept, 5 staged,
 * 6 food at 0.5 (below the 0.6 default), 7 classified by an older version, 8 changed since it was classified,
 * 9 a video with a (bogus) food row, 10 an animal, 11 "none".
 */
class CategoryQueriesTest {

    private val db = SchemaDb(12)
    private val v = CategoryRegistry.version

    @After fun tearDown() = db.close()

    private fun classify(id: Long, category: String?, score: Double?, version: Int = v, size: Long = 100) =
        db.exec(
            "INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, hash_failed, hash_source, visual_state, " +
                "updated_at_millis, category, category_score, category_version) VALUES ($id, $size, 0, 0, 0, 1, 0, " +
                "${category?.let { "'$it'" } ?: "NULL"}, ${score ?: "NULL"}, $version)",
        )

    private fun library() {
        for (id in 1L..8L) db.media(id, favorite = id == 2L, bucketId = if (id == 3L) 9 else 1)
        db.protectBucket(9)
        db.media(9, type = MediaType.VIDEO)
        db.media(10)
        db.media(11)
        for (id in 1L..5L) classify(id, "food", 0.8)
        classify(6, "food", 0.5)
        classify(7, "food", 0.8, version = v + 1)
        classify(8, "food", 0.8, size = 99)
        classify(9, "food", 0.9)
        classify(10, "animals", 0.9)
        classify(11, null, null)
        db.keep(4)
        db.stage(5)
    }

    private fun foodDeck(): DeckDefinition = requireNotNull(DeckId.Category("food").definition(ZoneOffset.UTC))

    @Test fun categoryDeckOffersOnlyUndecidedUnprotectedCurrentPhotosAboveTheDefault() {
        library()
        assertEquals(listOf(1L), db.longs(DeckQueryBuilder.queue(foodDeck(), 0, 100)))
        val stats = db.query(DeckQueryBuilder.stats(foodDeck())) { listOf(getLong(0), getLong(2)) }.single()
        // item_count covers protected, kept and staged photos too (it describes the deck); only 1 is undecided.
        assertEquals(listOf(5L, 1L), stats)
        assertEquals(listOf(10L), db.longs(DeckQueryBuilder.queue(requireNotNull(DeckId.Category("animals").definition(ZoneOffset.UTC)), 0, 100)))
    }

    @Test fun unknownCategoriesHaveNoDeck() {
        assertNull(DeckId.Category("retired").definition(ZoneOffset.UTC))
    }

    @Test fun browseFilterShowsKeptAndStagedUnlessHiddenButNeverOtherVersionsOrStaleRows() {
        library()
        fun ids(spec: FilterSpec): List<Long> {
            val where = DeckQueryBuilder.filterClause(spec.toMediaFilter(Instant.EPOCH, ZoneOffset.UTC))
            return db.longs(SqlQuery("SELECT m.id FROM media_item m WHERE ${where.sql} ORDER BY m.id", where.args))
        }
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), ids(FilterSpec(category = "food")))
        assertEquals(listOf(1L, 2L, 3L), ids(FilterSpec(category = "food", hideKept = true, hideStaged = true)))
        assertEquals(emptyList<Long>(), ids(FilterSpec(category = "retired")))
    }

    @Test fun ordinaryFiltersAreUnchangedOnDisk() {
        // No category: nothing new in the JSON, so saved filters and their deck hashes stay the same.
        val q = BrowseQuery(filter = FilterSpec(minSizeBytes = 5))
        assertFalse(BrowseQueryCodec.encode(q).contains("category"))
        assertEquals(FilterSpec(category = "food"), BrowseQueryCodec.decode(BrowseQueryCodec.encode(BrowseQuery(filter = FilterSpec(category = "food"))))!!.filter)
    }

    @Test fun smartRowsExposeOnlyCurrentStampValidCategories() {
        library()
        val q = SmartQueries.rows()
        val sql = "SELECT id, category, category_score, is_categorised FROM (${q.sql}) ORDER BY id"
        val rows = db.query(SqlQuery(sql, q.args)) {
            listOf(getLong(0), if (isNull(1)) null else getText(1), if (isNull(2)) null else getDouble(2), getLong(3))
        }.associateBy { it[0] as Long }
        assertEquals(listOf(1L, "food", 0.8, 1L), rows.getValue(1))
        assertEquals(listOf(7L, null, null, 0L), rows.getValue(7)) // older version: to be redone
        assertEquals(listOf(8L, null, null, 0L), rows.getValue(8)) // file changed since
        assertEquals(listOf(11L, null, null, 1L), rows.getValue(11)) // classified, no category
    }

    @Test fun categoryDeckOrderIsNewestFirst() {
        assertEquals(DeckOrder.NEWEST, foodDeck().order)
    }
}
