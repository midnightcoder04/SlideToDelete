package app.slidetodelete.data.swipe

import app.slidetodelete.data.db.MediaSql

/** SQL text plus positional bind arguments. Kept free of Room types so the builder is JVM-testable. */
data class SqlQuery(val sql: String, val args: List<Any>)

/**
 * Builds the raw queries behind a deck. All queries alias `media_item` as `m`.
 *
 * "Undecided" means not kept (anywhere) and not staged. "Remaining" additionally excludes items the
 * user skipped with LATER in the deck's current session; that is what the swipe queue shows.
 */
object DeckQueryBuilder {

    private const val NOT_KEPT = "NOT EXISTS (SELECT 1 FROM keep_decision k WHERE k.media_id = m.id)"
    private const val NOT_STAGED = "NOT EXISTS (SELECT 1 FROM staged_deletion s WHERE s.media_id = m.id)"
    private const val NOT_LATER =
        "NOT EXISTS (SELECT 1 FROM swipe_action a WHERE a.media_id = m.id AND a.deck_key = ? AND a.decision = 'LATER')"

    // Screenshot folders across OEMs: DCIM/Screenshots/, Pictures/Screenshots/, or a bucket named so.
    // LIKE is case-insensitive for ASCII in SQLite.
    private const val SCREENSHOTS = "(m.relative_path LIKE '%Screenshots/%' OR m.bucket_name LIKE 'Screenshots')"

    // Multiplicative hashing modulo the prime 2^31-1 with a per-session multiplier: id -> id * k mod p is a
    // bijection whose order differs per k, giving a stable shuffle SQLite can sort by. ids are MediaStore row
    // ids (well below 2^32) and k < 2^31, so the product fits in a signed 64-bit integer.
    private const val RANDOM_ORDER = "((m.id * ?) % 2147483647), m.id"

    /** WHERE fragment (without the keyword) for [filter]; "1" when it matches everything. */
    fun filterClause(filter: MediaFilter): SqlQuery {
        val parts = mutableListOf<String>()
        val args = mutableListOf<Any>()
        if (filter.types.isNotEmpty()) {
            val sorted = filter.types.sortedBy { it.ordinal }
            parts += "m.media_type IN (${placeholders(sorted.size)})"
            args.addAll(sorted.map { it.name })
        }
        if (filter.bucketIds.isNotEmpty()) {
            val sorted = filter.bucketIds.sorted()
            parts += "m.bucket_id IN (${placeholders(sorted.size)})"
            args.addAll(sorted)
        }
        filter.dateFromMillis?.let {
            parts += "${MediaSql.EFFECTIVE_DATE} >= ?"
            args += it
        }
        filter.dateToMillis?.let {
            parts += "${MediaSql.EFFECTIVE_DATE} < ?"
            args += it
        }
        if (filter.screenshotsOnly) parts += SCREENSHOTS
        return SqlQuery(if (parts.isEmpty()) "1" else parts.joinToString(" AND "), args)
    }

    fun orderClause(order: DeckOrder, randomSeed: Long): SqlQuery = when (order) {
        DeckOrder.NEWEST -> SqlQuery("${MediaSql.EFFECTIVE_DATE} DESC, m.id DESC", emptyList())
        DeckOrder.OLDEST -> SqlQuery("${MediaSql.EFFECTIVE_DATE} ASC, m.id ASC", emptyList())
        DeckOrder.LARGEST -> SqlQuery("m.size_bytes DESC, m.id DESC", emptyList())
        DeckOrder.RANDOM -> SqlQuery(RANDOM_ORDER, listOf(randomMultiplier(randomSeed)))
    }

    /** The next [limit] items to swipe in this deck's session, in deck order. */
    fun queue(deck: DeckDefinition, randomSeed: Long, limit: Int): SqlQuery {
        val where = filterClause(deck.filter)
        val order = orderClause(deck.order, randomSeed)
        return SqlQuery(
            "SELECT m.* FROM media_item m WHERE ${where.sql} AND $NOT_KEPT AND $NOT_STAGED AND $NOT_LATER " +
                "ORDER BY ${order.sql} LIMIT ?",
            where.args + deck.id.key + order.args + limit,
        )
    }

    /**
     * One row: item_count/total_bytes over the whole deck, undecided_count/undecided_bytes (not kept, not
     * staged) and remaining_count (also not skipped in this session).
     */
    fun stats(deck: DeckDefinition): SqlQuery {
        val where = filterClause(deck.filter)
        return SqlQuery(
            "SELECT COUNT(*) AS item_count, COALESCE(SUM(m.size_bytes), 0) AS total_bytes, " +
                "COALESCE(SUM(CASE WHEN $NOT_KEPT AND $NOT_STAGED THEN 1 ELSE 0 END), 0) AS undecided_count, " +
                "COALESCE(SUM(CASE WHEN $NOT_KEPT AND $NOT_STAGED THEN m.size_bytes ELSE 0 END), 0) AS undecided_bytes, " +
                "COALESCE(SUM(CASE WHEN $NOT_KEPT AND $NOT_STAGED AND $NOT_LATER THEN 1 ELSE 0 END), 0) AS remaining_count " +
                "FROM media_item m WHERE ${where.sql}",
            listOf<Any>(deck.id.key) + where.args,
        )
    }

    /** Ids of kept items that fall inside the deck, for "reset kept items in this deck". */
    fun keptIds(deck: DeckDefinition): SqlQuery {
        val where = filterClause(deck.filter)
        return SqlQuery(
            "SELECT m.id FROM media_item m WHERE ${where.sql} AND NOT ($NOT_KEPT)",
            where.args,
        )
    }

    /**
     * Maps any seed to a multiplier in 2..p-1 (0 and 1 would not shuffle). The seed is scrambled first
     * (splitmix64 finaliser) so small or similar seeds still give large, unrelated multipliers.
     */
    internal fun randomMultiplier(seed: Long): Long {
        var z = seed + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        z = z xor (z ushr 31)
        return Math.floorMod(z, RANDOM_MODULUS - 2) + 2
    }

    private fun placeholders(n: Int) = List(n) { "?" }.joinToString(",")

    private const val RANDOM_MODULUS = 2_147_483_647L
}
