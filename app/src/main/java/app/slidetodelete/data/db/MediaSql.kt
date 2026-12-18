package app.slidetodelete.data.db

/** SQL fragments shared by DAO annotations and the raw deck queries. Assume `media_item` is aliased `m`. */
object MediaSql {
    /**
     * MediaItem.effectiveDateMillis: date taken, else modified, else added (epoch millis). Stored and indexed since
     * schema v7 (see [EFFECTIVE_DATE_EXPRESSION]), so sorting and filtering by it reads the index.
     */
    const val EFFECTIVE_DATE = "m.effective_date_millis"

    /** How [EFFECTIVE_DATE] is derived from the other columns; used by the v7 migration back-fill (unaliased). */
    const val EFFECTIVE_DATE_EXPRESSION =
        "COALESCE(date_taken_millis, (CASE WHEN date_modified_seconds > 0 THEN date_modified_seconds ELSE date_added_seconds END) * 1000)"
}
