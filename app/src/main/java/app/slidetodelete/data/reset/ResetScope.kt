package app.slidetodelete.data.reset

/**
 * What "Reset all app data" clears. Only this app's own database rows and preferences; it never touches user
 * photos, videos or files, and never empties either trash.
 *
 * Kept on purpose:
 * - `file_trash`: the records of files in the app-managed trash. Without them those files could no longer be
 *   restored from the Trash screen and the 30-day purge would lose track of them, so they stay restorable and keep
 *   their original expiry. Emptying that trash is a separate, explicit action on the Trash screen.
 * - `media_permission_requested` and `audio_permission_requested`: mirror what Android already knows (the dialog
 *   was shown), needed to tell "never asked" from "permanently denied".
 * Permissions and folder access granted in Android settings are not app data and stay as they are.
 */
object ResetScope {

    /** Every table of the current schema except [TABLES_KEPT], children before parents (there are no foreign keys). */
    val TABLES_CLEARED: List<String> = listOf(
        "media_item",
        "staged_deletion",
        "keep_decision",
        "swipe_action",
        "swipe_session",
        "custom_deck",
        "media_analysis",
        "smart_set_member",
        "staged_file",
        "compress_job",
        "freed_event",
        "trash_credit",
        "protected_bucket",
        "protection_setting",
        "auto_shrink_attempt",
        "move_item",
        "file_hash",
        "favorite_request",
        "album_move",
    )

    val TABLES_KEPT: Set<String> = setOf("file_trash")

    val PREFERENCES_KEPT: Set<String> = setOf("media_permission_requested", "audio_permission_requested")

    /** The statements the reset runs, in one transaction. */
    val statements: List<String> = TABLES_CLEARED.map { "DELETE FROM `$it`" }

    /** Preference keys that survive a reset, out of [keys]. */
    fun keptPreferences(keys: Collection<String>): Set<String> = keys.filterTo(HashSet()) { it in PREFERENCES_KEPT }
}
