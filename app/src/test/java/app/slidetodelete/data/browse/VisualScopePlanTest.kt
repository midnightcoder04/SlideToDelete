package app.slidetodelete.data.browse

import app.slidetodelete.data.db.SchemaDb
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.swipe.DeckDefinition
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.DeckQueryBuilder
import app.slidetodelete.data.swipe.MediaFilter
import app.slidetodelete.data.swipe.SqlQuery
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The photo-and-video scope (MediaSql.IS_VISUAL) and the protection fragment must not change how the default pages are
 * read. On a phone there are no table statistics (the app never runs ANALYZE), which is when SQLite would most like to
 * use the media_type index for a type filter and then sort every page; the `+` in IS_VISUAL prevents that.
 */
class VisualScopePlanTest {

    private val db = SchemaDb(12)

    @After fun tearDown() = db.close()

    private fun plan(q: SqlQuery): List<String> = db.query(SqlQuery("EXPLAIN QUERY PLAN " + q.sql, q.args)) { getText(3) }

    @Test fun defaultOrdersStayIndexOrderedWithoutStatistics() {
        (1L..50L).forEach { db.media(it, type = if (it % 5 == 0L) MediaType.AUDIO else MediaType.IMAGE) }
        for (order in listOf(DeckOrder.NEWEST, DeckOrder.OLDEST, DeckOrder.LARGEST, DeckOrder.NAME)) {
            val browse = plan(BrowseQueryBuilder.rows(MediaFilter(), order))
            assertFalse("browse $order: $browse", browse.any { "TEMP B-TREE" in it })
            val deck = plan(DeckQueryBuilder.queue(DeckDefinition(DeckId.All, MediaFilter(), order), 0, 50))
            assertFalse("deck $order: $deck", deck.any { "TEMP B-TREE" in it })
        }
    }
}
