package app.slidetodelete.data.swipe

import app.slidetodelete.data.db.MediaSql

/** SQL text plus positional bind arguments. Kept free of Room types so the builder is JVM-testable. */
data class SqlQuery(val sql: String, val args: List<Any>)

/**
 * Builds the raw queries behind a deck. All queries alias `media_item` as `m`.
 *
 * "Undecided" means not kept (anywhere), not staged and not protected (a favourite or in a protected album, see
 * [MediaSql.IS_PROTECTED]). "Remaining" additionally excludes items the user skipped with LATER in the deck's current
 * session; that is what the swipe queue shows. Decks never offer protected items; the browser lists them.
 *
 * A filter without types means photos and videos ([MediaSql.IS_VISUAL]); audio is only matched when asked for by type.
 */
object DeckQueryBuilder {

    private const val NOT_KEPT = "NOT EXISTS (SELECT 1 FROM keep_decision k WHERE k.media_id = m.id)"
    private const val NOT_STAGED = "NOT EXISTS (SELECT 1 FROM staged_deletion s WHERE s.media_id = m.id)"
    private const val NOT_LATER =
        "NOT EXISTS (SELECT 1 FROM swipe_action a WHERE a.media_id = m.id AND a.deck_key = ? AND a.decision = 'LATER')"

    // The fragments below are fixed SQL; every user-supplied value is bound as an argument. Nullable columns
    // are COALESCEd so a NOT(...) around them never turns into NULL and silently drops rows.

    // Screenshot folders across OEMs: DCIM/Screenshots/, Pictures/Screenshots/, or a bucket named so.
    // LIKE is case-insensitive for ASCII in SQLite.
    private const val SCREENSHOTS =
        "(COALESCE(m.relative_path, '') LIKE '%Screenshots/%' OR COALESCE(m.bucket_name, '') LIKE 'Screenshots')"

    // Screen recordings: Samsung "DCIM/Screen recordings/", Xiaomi/OnePlus "ScreenRecorder"/"Screenrecords",
    // Pixel "Screen_recording_YYYYMMDD_..." or "screen-YYYYMMDD-HHMMSS..." in Movies/.
    private const val SCREEN_RECORDINGS =
        "(COALESCE(m.relative_path, '') LIKE '%Screen recordings/%' OR COALESCE(m.relative_path, '') LIKE '%ScreenRecord%' " +
            "OR COALESCE(m.bucket_name, '') LIKE 'Screen recordings' OR m.display_name LIKE 'Screen_recording%' " +
            "OR m.display_name LIKE 'screen-________-______%')"

    private const val ANIMATED = "(COALESCE(m.mime_type, '') = 'image/gif')"

    /** SQL condition (over alias `m`) for one content kind; shared with the smart-cleanup queries. */
    fun kindClause(kind: MediaKind): String = when (kind) {
        MediaKind.PHOTO -> "(m.media_type = 'IMAGE' AND NOT $SCREENSHOTS AND NOT $ANIMATED)"
        MediaKind.VIDEO -> "(m.media_type = 'VIDEO' AND NOT $SCREEN_RECORDINGS)"
        MediaKind.SCREENSHOT -> "(m.media_type = 'IMAGE' AND $SCREENSHOTS)"
        MediaKind.SCREEN_RECORDING -> "(m.media_type = 'VIDEO' AND $SCREEN_RECORDINGS)"
        MediaKind.ANIMATED -> "(m.media_type = 'IMAGE' AND $ANIMATED)"
    }

    // Multiplicative hashing modulo the prime 2^31-1 with a per-session multiplier: id -> id * k mod p is a
    // bijection whose order differs per k, giving a stable shuffle SQLite can sort by. ids are MediaStore row
    // ids (well below 2^32) and k < 2^31, so the product fits in a signed 64-bit integer.
    private const val RANDOM_ORDER = "((m.id * ?) % 2147483647), m.id"

    /** Not kept and not staged: undecided apart from protection. */
    private const val UNDECIDED = "$NOT_KEPT AND $NOT_STAGED AND ${MediaSql.NOT_PROTECTED}"

    /**
     * WHERE fragment (without the keyword) for [filter]. Clauses appear in a fixed order and [SqlQuery.args] follow
     * their placeholders left to right. Without [MediaFilter.types] it matches photos and videos only, never audio.
     */
    fun filterClause(filter: MediaFilter): SqlQuery {
        val parts = mutableListOf<String>()
        val args = mutableListOf<Any>()
        fun bound(sql: String, value: Any?) {
            if (value != null) {
                parts += sql
                args += value
            }
        }
        if (filter.types.isNotEmpty()) {
            val sorted = filter.types.sortedBy { it.ordinal }
            parts += "m.media_type IN (${placeholders(sorted.size)})"
            args.addAll(sorted.map { it.name })
        } else {
            parts += MediaSql.IS_VISUAL
        }
        if (filter.bucketIds.isNotEmpty()) {
            val sorted = filter.bucketIds.sorted()
            parts += "m.bucket_id IN (${placeholders(sorted.size)})"
            args.addAll(sorted)
        }
        bound("${MediaSql.EFFECTIVE_DATE} >= ?", filter.dateFromMillis)
        bound("${MediaSql.EFFECTIVE_DATE} < ?", filter.dateToMillis)
        if (filter.dateRanges.isNotEmpty()) {
            parts += filter.dateRanges.joinToString(" OR ", prefix = "(", postfix = ")") {
                "(${MediaSql.EFFECTIVE_DATE} >= ? AND ${MediaSql.EFFECTIVE_DATE} < ?)"
            }
            filter.dateRanges.forEach {
                args += it.fromMillis
                args += it.toMillis
            }
        }
        if (filter.screenshotsOnly) parts += SCREENSHOTS
        if (filter.kinds.isNotEmpty()) {
            parts += filter.kinds.sortedBy { it.ordinal }.joinToString(" OR ", prefix = "(", postfix = ")", transform = ::kindClause)
        }
        bound("m.size_bytes >= ?", filter.minSizeBytes)
        bound("m.size_bytes < ?", filter.maxSizeBytes)
        bound("m.duration_millis >= ?", filter.minDurationMillis)
        bound("m.duration_millis < ?", filter.maxDurationMillis)
        // Multi-argument MAX() is NULL when either dimension is unknown, so unknown sizes never match.
        bound("MAX(m.width, m.height) >= ?", filter.minLongEdgePx)
        bound("m.width * m.height >= ?", filter.minPixels)
        bound("(m.width > 0 AND m.height > 0 AND m.width * m.height < ?)", filter.maxPixels)
        filter.nameContains?.trim()?.takeIf { it.isNotEmpty() }?.let {
            parts += "m.display_name LIKE ? ESCAPE '\\'"
            args += "%" + escapeLike(it) + "%"
        }
        // Smart-cleanup results that are id-sets (duplicate groups, ranked lists) join their stored members.
        bound("EXISTS (SELECT 1 FROM smart_set_member x WHERE x.set_key = ? AND x.media_id = m.id)", filter.smartSetKey)
        filter.category?.let { c ->
            parts += categoryClause()
            args += c.version
            args += c.key
            args += c.minScore
        }
        if (filter.excludeKept) parts += NOT_KEPT
        if (filter.excludeStaged) parts += NOT_STAGED
        return SqlQuery(parts.joinToString(" AND "), args)
    }

    fun orderClause(order: DeckOrder, randomSeed: Long): SqlQuery = when (order) {
        DeckOrder.NEWEST -> SqlQuery("${MediaSql.EFFECTIVE_DATE} DESC, m.id DESC", emptyList())
        DeckOrder.OLDEST -> SqlQuery("${MediaSql.EFFECTIVE_DATE} ASC, m.id ASC", emptyList())
        DeckOrder.LARGEST -> SqlQuery("m.size_bytes DESC, m.id DESC", emptyList())
        DeckOrder.SMALLEST -> SqlQuery("m.size_bytes ASC, m.id ASC", emptyList())
        DeckOrder.NAME -> SqlQuery("m.display_name COLLATE NOCASE ASC, m.id ASC", emptyList())
        // Images (no duration) sort after every video: SQLite puts NULLs last in a descending order. Written without
        // COALESCE so the (duration_millis, size_bytes) index provides the order.
        DeckOrder.LONGEST -> SqlQuery("m.duration_millis DESC, m.size_bytes DESC, m.id DESC", emptyList())
        // Named folders A-Z, items without a folder last; newest first inside a folder.
        DeckOrder.FOLDER -> SqlQuery(
            "(m.bucket_name IS NULL), m.bucket_name COLLATE NOCASE ASC, m.bucket_id ASC, ${MediaSql.EFFECTIVE_DATE} DESC, m.id DESC",
            emptyList(),
        )
        DeckOrder.RANDOM -> SqlQuery(RANDOM_ORDER, listOf(randomMultiplier(randomSeed)))
    }

    /**
     * Photos with a stored category (bind: version, key, minimum score). The analysis row only counts while its change
     * stamp equals the item's, like every other analysis read; only images are ever classified.
     */
    private fun categoryClause() =
        "(m.media_type = 'IMAGE' AND EXISTS (SELECT 1 FROM media_analysis ca WHERE ca.media_id = m.id " +
            "AND ca.size_bytes = m.size_bytes AND ca.date_modified_seconds = m.date_modified_seconds " +
            "AND ca.category_version = ? AND ca.category = ? AND ca.category_score >= ?))"

    /** Escapes LIKE wildcards so user text matches literally (used with `ESCAPE '\'`). */
    internal fun escapeLike(text: String): String = buildString(text.length) {
        for (c in text) {
            if (c == '\\' || c == '%' || c == '_') append('\\')
            append(c)
        }
    }

    /** The next [limit] items to swipe in this deck's session, in deck order. */
    fun queue(deck: DeckDefinition, randomSeed: Long, limit: Int): SqlQuery {
        val where = filterClause(deck.filter)
        val order = orderClause(deck.order, randomSeed)
        return SqlQuery(
            "SELECT m.* FROM media_item m WHERE ${where.sql} AND $UNDECIDED AND $NOT_LATER " +
                "ORDER BY ${order.sql} LIMIT ?",
            where.args + deck.id.key + order.args + limit,
        )
    }

    /** Every id [queue] would offer, in the same order: what swiping sideways moves through. */
    fun queueIds(deck: DeckDefinition, randomSeed: Long): SqlQuery {
        val where = filterClause(deck.filter)
        val order = orderClause(deck.order, randomSeed)
        return SqlQuery(
            "SELECT m.id FROM media_item m WHERE ${where.sql} AND $UNDECIDED AND $NOT_LATER ORDER BY ${order.sql}",
            where.args + deck.id.key + order.args,
        )
    }

    /** The items with these [ids], in no particular order. */
    fun items(ids: List<Long>): SqlQuery = SqlQuery("SELECT m.* FROM media_item m WHERE m.id IN (${placeholders(ids.size)})", ids)

    /**
     * One row: item_count/total_bytes over the whole deck, undecided_count/undecided_bytes (not kept, not
     * staged, not protected) and remaining_count (also not skipped in this session).
     */
    fun stats(deck: DeckDefinition): SqlQuery {
        val where = filterClause(deck.filter)
        return SqlQuery(
            "SELECT COUNT(*) AS item_count, COALESCE(SUM(m.size_bytes), 0) AS total_bytes, " +
                "COALESCE(SUM(CASE WHEN $UNDECIDED THEN 1 ELSE 0 END), 0) AS undecided_count, " +
                "COALESCE(SUM(CASE WHEN $UNDECIDED THEN m.size_bytes ELSE 0 END), 0) AS undecided_bytes, " +
                "COALESCE(SUM(CASE WHEN $UNDECIDED AND $NOT_LATER THEN 1 ELSE 0 END), 0) AS remaining_count " +
                "FROM media_item m WHERE ${where.sql}",
            listOf<Any>(deck.id.key) + where.args,
        )
    }

    /** Up to [limit] undecided photos and videos picked at random: the items of a quick round. */
    fun randomUndecidedIds(randomSeed: Long, limit: Int): SqlQuery {
        val order = orderClause(DeckOrder.RANDOM, randomSeed)
        return SqlQuery(
            "SELECT m.id FROM media_item m WHERE ${MediaSql.IS_VISUAL} AND $UNDECIDED ORDER BY ${order.sql} LIMIT ?",
            order.args + limit,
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
