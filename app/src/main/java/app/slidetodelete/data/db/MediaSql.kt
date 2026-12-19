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

    /**
     * Photos and videos, i.e. everything except audio (schema v8). Every query that meant "the library" before audio
     * was indexed uses this. The unary `+` keeps the term off the media_type index: without table statistics SQLite
     * would otherwise read that index and sort every page in a temp B-tree instead of reading the date/size/name
     * index in order.
     */
    const val IS_VISUAL = "+m.media_type IN ('IMAGE', 'VIDEO')"

    /** Audio files (schema v8). May use the media_type index: audio queries are small and sorted in memory anyway. */
    const val IS_AUDIO = "m.media_type = 'AUDIO'"

    /** The "Protect favourites" switch; on when the settings row is missing. */
    const val PROTECT_FAVORITES_ON =
        "COALESCE((SELECT ps.protect_favorites FROM protection_setting ps WHERE ps.id = 1), 1) = 1"

    /** In an album the user protected. A NULL bucket is never protected. */
    const val IN_PROTECTED_BUCKET = "EXISTS (SELECT 1 FROM protected_bucket pb WHERE pb.bucket_id = m.bucket_id)"

    /**
     * A favourite: starred in MediaStore, or favourited from a swipe and not yet (or never, if the user declined the
     * system request) confirmed by MediaStore (`favorite_request`, schema v12).
     */
    const val IS_FAVORITE = "(m.is_favorite = 1 OR EXISTS (SELECT 1 FROM favorite_request fr WHERE fr.media_id = m.id))"

    /**
     * Protected: a favourite ([IS_FAVORITE]) while "Protect favourites" is on, or in a protected album. Never NULL, so
     * NOT(...) is safe. Protected items are never proposed for removal or shrinking (decks, smart cleanup lists, suggestions,
     * compression candidates) and can never be staged ([REFUSE_PROTECTED_STAGING_TRIGGER]). They still count in
     * storage totals, the storage map, stats and the Folders overview, which describe the phone.
     */
    const val IS_PROTECTED = "(($IN_PROTECTED_BUCKET) OR ($IS_FAVORITE AND $PROTECT_FAVORITES_ON))"

    const val NOT_PROTECTED = "NOT $IS_PROTECTED"

    /**
     * Defence in depth for staging: whatever code path writes to `staged_deletion`, SQLite itself drops a row whose
     * item is protected (RAISE(IGNORE) skips just that row, without an error). Created by the v8 migration and, to
     * cover every way a database comes into being, on every open (see AppDatabase.ProtectionCallback). The v12
     * migration drops and recreates it, because its body (through [IS_PROTECTED]) gained pending favourites.
     */
    const val STAGING_TRIGGER_NAME = "staged_deletion_refuse_protected"

    const val REFUSE_PROTECTED_STAGING_TRIGGER =
        "CREATE TRIGGER IF NOT EXISTS `$STAGING_TRIGGER_NAME` BEFORE INSERT ON `staged_deletion` " +
            "WHEN EXISTS (SELECT 1 FROM media_item m WHERE m.id = NEW.media_id AND $IS_PROTECTED) " +
            "BEGIN SELECT RAISE(IGNORE); END"

    /** Un-stages everything that is protected now (an album was protected, a staged item became a favourite, ...). */
    const val UNSTAGE_PROTECTED =
        "DELETE FROM staged_deletion WHERE media_id IN (SELECT m.id FROM media_item m WHERE $IS_PROTECTED)"
}
