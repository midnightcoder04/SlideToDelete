package app.slidetodelete.data.db

/** SQL fragments shared by DAO annotations and the raw deck queries. Assume `media_item` is aliased `m`. */
object MediaSql {
    /** Mirrors MediaItem.effectiveDateMillis: date taken, else modified, else added (epoch millis). */
    const val EFFECTIVE_DATE =
        "COALESCE(m.date_taken_millis, (CASE WHEN m.date_modified_seconds > 0 THEN m.date_modified_seconds ELSE m.date_added_seconds END) * 1000)"
}
