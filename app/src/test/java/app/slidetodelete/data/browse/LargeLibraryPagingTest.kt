package app.slidetodelete.data.browse

import app.slidetodelete.data.db.SchemaDb
import app.slidetodelete.data.swipe.DeckDefinition
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.DeckQueryBuilder
import app.slidetodelete.data.swipe.MediaFilter
import app.slidetodelete.data.swipe.SqlQuery
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * The browser and deck queries on a library of [ROWS] items in real SQLite (current schema): the sort orders must be
 * read from an index (no temp B-tree re-sorting the whole filtered set for every page), and a page deep into the
 * grid must not cost dramatically more than the first one.
 */
class LargeLibraryPagingTest {

    companion object {
        const val ROWS = 60_000
        private const val PAGE = BrowseRepository.PAGE_SIZE
        private lateinit var db: SchemaDb

        @BeforeClass @JvmStatic fun seed() {
            db = SchemaDb(12)
            db.exec("BEGIN")
            // ~10% videos, many folders, dates spread over ~10 years with some missing date-taken, 1% kept and staged.
            db.exec(
                """
                WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $ROWS)
                INSERT INTO media_item (id, media_type, uri, display_name, size_bytes, date_taken_millis, date_added_seconds,
                    date_modified_seconds, bucket_id, bucket_name, relative_path, mime_type, width, height, duration_millis,
                    effective_date_millis)
                SELECT i, CASE WHEN i % 10 = 0 THEN 'VIDEO' ELSE 'IMAGE' END, 'content://media/external/images/media/' || i,
                    'IMG_' || ((i * 7919) % $ROWS) || '.jpg', 100000 + (i * 104729) % 9000000,
                    CASE WHEN i % 13 = 0 THEN NULL ELSE 1400000000000 + ((i * 15485863) % 315360000) * 1000 END,
                    1400000000 + (i * 7) % 315360000, CASE WHEN i % 26 = 0 THEN 0 ELSE 1400000000 + (i * 11) % 315360000 END,
                    i % 40, 'Folder ' || (i % 40), 'DCIM/Folder ' || (i % 40) || '/',
                    CASE WHEN i % 10 = 0 THEN 'video/mp4' ELSE 'image/jpeg' END, 4000, 3000,
                    CASE WHEN i % 10 = 0 THEN (i * 31) % 600000 ELSE NULL END, 0
                FROM n
                """.trimIndent(),
            )
            // Derived exactly as MediaEntity does.
            db.exec(
                "UPDATE media_item SET effective_date_millis = COALESCE(date_taken_millis, " +
                    "(CASE WHEN date_modified_seconds > 0 THEN date_modified_seconds ELSE date_added_seconds END) * 1000)",
            )
            db.exec("INSERT INTO keep_decision (media_id, decided_at_millis, deck_key) SELECT id, 1, 'all' FROM media_item WHERE id % 100 = 1")
            db.exec("INSERT INTO staged_deletion (media_id, staged_at_millis, deck_key) SELECT id, 1, 'all' FROM media_item WHERE id % 100 = 2")
            db.exec("COMMIT")
            db.exec("ANALYZE")
        }

        @AfterClass @JvmStatic fun close() = db.close()
    }

    /** What Room's limit/offset paging source runs for one page of [q]. */
    private fun page(q: SqlQuery, offset: Int) = SqlQuery("SELECT * FROM ( ${q.sql} ) LIMIT ? OFFSET ?", q.args + PAGE + offset)

    private fun plan(q: SqlQuery): List<String> = db.query(SqlQuery("EXPLAIN QUERY PLAN " + q.sql, q.args)) { getText(3) }

    private fun assertIndexOrdered(name: String, q: SqlQuery) {
        val plan = plan(q)
        assertFalse("$name sorts in a temp B-tree: $plan", plan.any { "TEMP B-TREE" in it })
        assertTrue("$name does not read an index of media_item: $plan", plan.any { "USING INDEX" in it || "USING COVERING INDEX" in it })
    }

    private fun browse(order: DeckOrder, filter: MediaFilter = MediaFilter()) = BrowseQueryBuilder.rows(filter, order)

    @Test fun defaultBrowsePageIsReadInIndexOrder() {
        assertIndexOrdered("browse newest", page(browse(DeckOrder.NEWEST), 0))
        assertIndexOrdered("browse newest, deep page", page(browse(DeckOrder.NEWEST), ROWS - PAGE))
    }

    @Test fun defaultDeckQueueIsReadInIndexOrder() {
        assertIndexOrdered("deck all", DeckQueryBuilder.queue(DeckDefinition(DeckId.All, MediaFilter(), DeckOrder.NEWEST), 0, 50))
    }

    @Test fun otherSortOrdersAreIndexBacked() {
        for (order in listOf(DeckOrder.OLDEST, DeckOrder.LARGEST, DeckOrder.SMALLEST, DeckOrder.NAME, DeckOrder.LONGEST)) {
            assertIndexOrdered("browse $order", page(browse(order), 0))
            assertIndexOrdered("deck $order", DeckQueryBuilder.queue(DeckDefinition(DeckId.All, MediaFilter(), order), 0, 50))
        }
    }

    @Test fun dateFiltersUseTheDateIndex() {
        val year = MediaFilter(dateFromMillis = 1_500_000_000_000, dateToMillis = 1_530_000_000_000)
        val plan = plan(page(browse(DeckOrder.NEWEST, year), 0))
        assertTrue(plan.toString(), plan.any { "index_media_item_effective_date_millis" in it })
        assertFalse(plan.toString(), plan.any { "TEMP B-TREE" in it })
    }

    @Test fun pagesComeOutInTheSameOrderAsTheWholeQuery() {
        val all = db.longs(BrowseQueryBuilder.matchingIds(MediaFilter(), DeckOrder.NEWEST))
        assertEquals(ROWS, all.size)
        val deepOffset = ROWS - 3 * PAGE
        assertEquals(all.subList(0, PAGE), db.longs(page(browse(DeckOrder.NEWEST), 0)))
        assertEquals(all.subList(deepOffset, deepOffset + PAGE), db.longs(page(browse(DeckOrder.NEWEST), deepOffset)))
        // The stored column orders exactly like the expression the queries used before schema v7.
        val legacy = db.longs(
            "SELECT m.id FROM media_item m ORDER BY COALESCE(m.date_taken_millis, (CASE WHEN m.date_modified_seconds > 0 " +
                "THEN m.date_modified_seconds ELSE m.date_added_seconds END) * 1000) DESC, m.id DESC",
        )
        assertEquals(legacy, all)
    }

    @Test fun aDeepPageIsNotDramaticallySlowerThanTheFirst() {
        val q = browse(DeckOrder.NEWEST)
        fun medianNanos(offset: Int): Long {
            val runs = (1..9).map {
                val start = System.nanoTime()
                assertEquals(PAGE, db.query(page(q, offset)) { getLong(0) }.size)
                System.nanoTime() - start
            }
            return runs.sorted()[runs.size / 2]
        }
        medianNanos(0) // warm up
        val first = medianNanos(0)
        val deep = medianNanos(ROWS - PAGE)
        println("page 1: ${first / 1000} us, page at offset ${ROWS - PAGE}: ${deep / 1000} us")
        // For comparison only: the same deep page ordered by the pre-v7 computed expression (no index).
        val legacySql = q.sql.replace(
            "m.effective_date_millis",
            "COALESCE(m.date_taken_millis, (CASE WHEN m.date_modified_seconds > 0 THEN m.date_modified_seconds ELSE m.date_added_seconds END) * 1000)",
        )
        val legacyStart = System.nanoTime()
        db.query(page(SqlQuery(legacySql, q.args), ROWS - PAGE)) { getLong(0) }
        println("pre-v7 expression sort, same deep page: ${(System.nanoTime() - legacyStart) / 1000} us")
        // Before schema v7 every page sorted all rows, so each cost about as much as a full sort and grew with the
        // offset. With the index a deep page only steps over index entries. Generous bound against slow CI machines.
        assertTrue("deep page ${deep / 1000} us vs first ${first / 1000} us", deep < maxOf(first * 50, 100_000_000L))
        assertTrue("deep page took ${deep / 1_000_000} ms", deep < 250_000_000L)
    }
}
