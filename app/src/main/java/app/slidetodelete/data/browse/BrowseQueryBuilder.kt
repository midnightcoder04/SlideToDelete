package app.slidetodelete.data.browse

import app.slidetodelete.data.db.MediaSql
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.DeckQueryBuilder
import app.slidetodelete.data.swipe.MediaFilter
import app.slidetodelete.data.swipe.SqlQuery

/**
 * Raw queries behind the browser. The WHERE and ORDER BY parts come from [DeckQueryBuilder], so the browser,
 * its "swipe this filter" deck and saved-filter decks always agree on what a filter matches. The browser lists
 * protected items (with a flag for the shield badge); only staging refuses them.
 */
object BrowseQueryBuilder {

    private const val IS_KEPT = "EXISTS (SELECT 1 FROM keep_decision k WHERE k.media_id = m.id)"
    private const val IS_STAGED = "EXISTS (SELECT 1 FROM staged_deletion s WHERE s.media_id = m.id)"

    /**
     * Every matching row with its kept/staged flags, in [order]. Unbounded: Room's paging source wraps it in
     * `SELECT * FROM (...) LIMIT ? OFFSET ?`, which preserves this order.
     */
    fun rows(filter: MediaFilter, order: DeckOrder): SqlQuery {
        val where = DeckQueryBuilder.filterClause(filter)
        val sort = DeckQueryBuilder.orderClause(order, randomSeed = 0)
        return SqlQuery(
            "SELECT m.*, $IS_KEPT AS is_kept, $IS_STAGED AS is_staged, ${MediaSql.IS_PROTECTED} AS is_protected " +
                "FROM media_item m WHERE ${where.sql} ORDER BY ${sort.sql}",
            where.args + sort.args,
        )
    }

    /** One row: item_count and total_bytes over everything matching [filter]. */
    fun summary(filter: MediaFilter): SqlQuery {
        val where = DeckQueryBuilder.filterClause(filter)
        return SqlQuery(
            "SELECT COUNT(*) AS item_count, COALESCE(SUM(m.size_bytes), 0) AS total_bytes FROM media_item m WHERE ${where.sql}",
            where.args,
        )
    }

    /** Ids of everything matching [filter], in [order] (used to resolve a select-all selection). */
    fun matchingIds(filter: MediaFilter, order: DeckOrder = DeckOrder.NEWEST): SqlQuery {
        val where = DeckQueryBuilder.filterClause(filter)
        val sort = DeckQueryBuilder.orderClause(order, randomSeed = 0)
        return SqlQuery("SELECT m.id FROM media_item m WHERE ${where.sql} ORDER BY ${sort.sql}", where.args + sort.args)
    }
}
