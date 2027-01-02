package app.slidetodelete.data.smart

import app.slidetodelete.data.categories.CategoryRegistry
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

    /**
     * Every indexed item with its change stamp and whether it gets visual signals. Newest first. Audio is included
     * on purpose so exact-duplicate hashing (size, then partial, then full hash) also covers it; only photos
     * (`is_photo`, which requires media_type IMAGE) are ever decoded for visual signals.
     */
    fun analysisTargets(): SqlQuery = SqlQuery(
        "SELECT m.id AS id, m.media_type AS media_type, m.uri AS uri, m.size_bytes AS size_bytes, " +
            "m.date_modified_seconds AS date_modified_seconds, ${MediaSql.EFFECTIVE_DATE} AS effective_date, " +
            "$IS_PHOTO AS is_photo, m.mime_type AS mime_type FROM media_item m WHERE m.media_type IN ('IMAGE', 'VIDEO', 'AUDIO') " +
            "ORDER BY effective_date DESC, m.id DESC",
        emptyList(),
    )

    /**
     * Every indexed photo and video with its analysis, kind flags, decisions and protection. The analysis join requires
     * an equal change stamp, so signals of a file that changed since it was analysed are never used. Audio is left out
     * (the Audio screen has its own query).
     */
    fun rows(categoryVersion: Int = CategoryRegistry.version): SqlQuery = SqlQuery(
        // A full hash only counts when it was read from original bytes (HashSource.ORIGINAL = 1).
        "SELECT m.*, CASE WHEN a.hash_source = 1 THEN a.full_hash END AS full_hash, a.hash_source AS hash_source, a.dhash AS dhash, a.sharpness AS sharpness, a.luminance AS luminance, " +
            "a.visual_state AS visual_state, $IS_PHOTO AS is_photo, " +
            "${DeckQueryBuilder.kindClause(MediaKind.SCREENSHOT)} AS is_screenshot, " +
            "${DeckQueryBuilder.kindClause(MediaKind.SCREEN_RECORDING)} AS is_recording, " +
            "EXISTS (SELECT 1 FROM keep_decision k WHERE k.media_id = m.id) AS is_kept, " +
            "EXISTS (SELECT 1 FROM staged_deletion s WHERE s.media_id = m.id) AS is_staged, " +
            "a.motion_state AS motion_state, a.motion_video_bytes AS motion_video_bytes, " +
            // Categories count only under the current classifier version (bound below).
            "CASE WHEN a.category_version = ? THEN a.category END AS category, " +
            "CASE WHEN a.category_version = ? THEN a.category_score END AS category_score, " +
            "COALESCE(a.category_version = ?, 0) AS is_categorised, " +
            "a.partial_hash AS partial_hash, COALESCE(a.hash_failed, 0) AS hash_failed, " +
            // Last column on purpose (tests read it by position).
            "${MediaSql.IS_PROTECTED} AS is_protected " +
            "FROM media_item m LEFT JOIN media_analysis a ON a.media_id = m.id " +
            "AND a.size_bytes = m.size_bytes AND a.date_modified_seconds = m.date_modified_seconds " +
            "WHERE ${MediaSql.IS_VISUAL}",
        listOf(categoryVersion, categoryVersion, categoryVersion),
    )

    /** The photos of [rows] only: all that similar-photo groups are made of. */
    fun photoRows(categoryVersion: Int = CategoryRegistry.version): SqlQuery =
        rows(categoryVersion).let { it.copy(sql = "${it.sql} AND $IS_PHOTO") }
}
