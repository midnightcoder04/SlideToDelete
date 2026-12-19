package app.slidetodelete.data.audio

import app.slidetodelete.data.db.MediaSql
import app.slidetodelete.data.swipe.SqlQuery

/** Raw queries behind the Audio screen. Alias `m` for `media_item`, like every other builder. */
object AudioQueries {

    /**
     * Every indexed audio file with its decisions and protection. The analysis join requires an equal change stamp,
     * and a full hash only counts when it was read from original bytes (hash_source = 1), as for photo duplicates.
     */
    fun rows(): SqlQuery = SqlQuery(
        "SELECT m.*, CASE WHEN a.hash_source = 1 THEN a.full_hash END AS full_hash, " +
            "EXISTS (SELECT 1 FROM keep_decision k WHERE k.media_id = m.id) AS is_kept, " +
            "EXISTS (SELECT 1 FROM staged_deletion s WHERE s.media_id = m.id) AS is_staged, " +
            "${MediaSql.IS_PROTECTED} AS is_protected " +
            "FROM media_item m LEFT JOIN media_analysis a ON a.media_id = m.id " +
            "AND a.size_bytes = m.size_bytes AND a.date_modified_seconds = m.date_modified_seconds " +
            "WHERE ${MediaSql.IS_AUDIO}",
        emptyList(),
    )
}
