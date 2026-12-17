package app.slidetodelete.data.smart

import app.slidetodelete.data.db.MediaSql
import app.slidetodelete.data.swipe.DeckQueryBuilder
import app.slidetodelete.data.swipe.MediaKind
import app.slidetodelete.data.swipe.SqlQuery

/**
 * Raw queries for the analyzer and the cleanup hub. Kinds come from [DeckQueryBuilder.kindClause] so "photo",
 * "screenshot" and "screen recording" mean exactly what the browser filters mean.
 */
object SmartQueries {

    private val IS_PHOTO = DeckQueryBuilder.kindClause(MediaKind.PHOTO)

    /** Every indexed item with its change stamp and whether it gets visual signals. Newest first. */
    fun analysisTargets(): SqlQuery = SqlQuery(
        "SELECT m.id AS id, m.media_type AS media_type, m.uri AS uri, m.size_bytes AS size_bytes, " +
            "m.date_modified_seconds AS date_modified_seconds, ${MediaSql.EFFECTIVE_DATE} AS effective_date, " +
            "$IS_PHOTO AS is_photo FROM media_item m ORDER BY effective_date DESC, m.id DESC",
        emptyList(),
    )

    /**
     * Every indexed item with its analysis, kind flags and decisions. The analysis join requires an equal change
     * stamp, so signals of a file that changed since it was analysed are never used.
     */
    fun rows(): SqlQuery = SqlQuery(
        // A full hash only counts when it was read from original bytes (HashSource.ORIGINAL = 1).
        "SELECT m.*, CASE WHEN a.hash_source = 1 THEN a.full_hash END AS full_hash, a.hash_source AS hash_source, a.dhash AS dhash, a.sharpness AS sharpness, a.luminance AS luminance, " +
            "a.visual_state AS visual_state, $IS_PHOTO AS is_photo, " +
            "${DeckQueryBuilder.kindClause(MediaKind.SCREENSHOT)} AS is_screenshot, " +
            "${DeckQueryBuilder.kindClause(MediaKind.SCREEN_RECORDING)} AS is_recording, " +
            "EXISTS (SELECT 1 FROM keep_decision k WHERE k.media_id = m.id) AS is_kept, " +
            "EXISTS (SELECT 1 FROM staged_deletion s WHERE s.media_id = m.id) AS is_staged " +
            "FROM media_item m LEFT JOIN media_analysis a ON a.media_id = m.id " +
            "AND a.size_bytes = m.size_bytes AND a.date_modified_seconds = m.date_modified_seconds",
        emptyList(),
    )
}
