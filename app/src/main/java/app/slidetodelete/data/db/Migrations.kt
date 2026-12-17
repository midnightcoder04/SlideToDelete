package app.slidetodelete.data.db

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.execSQL

/**
 * v2 -> v3: adds `custom_deck` (saved browser filters and "swipe this filter" decks). Purely additive; existing
 * tables and rows are untouched. Written by hand (rather than as an AutoMigration) so the JVM tests can run
 * exactly these statements against the exported v2 schema and compare the result with the exported v3 schema.
 */
object Migration2To3 : Migration(2, 3) {

    val statements: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `custom_deck` (`deck_key` TEXT NOT NULL, `name` TEXT, `spec_json` TEXT NOT NULL, " +
            "`created_at_millis` INTEGER NOT NULL, PRIMARY KEY(`deck_key`))",
    )

    override fun migrate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)

    override fun migrate(connection: SQLiteConnection) = statements.forEach(connection::execSQL)
}

/**
 * v3 -> v4: adds `media_analysis`, `smart_set_member`, `staged_file` and `file_trash`. Purely additive. The
 * statements are copied from the exported v4 schema and checked against it by MigrationTest.
 */
object Migration3To4 : Migration(3, 4) {

    val statements: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `media_analysis` (`media_id` INTEGER NOT NULL, `size_bytes` INTEGER NOT NULL, " +
            "`date_modified_seconds` INTEGER NOT NULL, `partial_hash` TEXT, `full_hash` TEXT, `hash_failed` INTEGER NOT NULL, " +
            "`visual_state` INTEGER NOT NULL, `dhash` INTEGER, `sharpness` REAL, `luminance` REAL, " +
            "`updated_at_millis` INTEGER NOT NULL, PRIMARY KEY(`media_id`))",
        "CREATE TABLE IF NOT EXISTS `smart_set_member` (`set_key` TEXT NOT NULL, `media_id` INTEGER NOT NULL, " +
            "PRIMARY KEY(`set_key`, `media_id`))",
        "CREATE TABLE IF NOT EXISTS `staged_file` (`location` TEXT NOT NULL, `backend` TEXT NOT NULL, `tree_uri` TEXT, " +
            "`parent_location` TEXT NOT NULL, `display_name` TEXT NOT NULL, `size_bytes` INTEGER NOT NULL, " +
            "`modified_millis` INTEGER NOT NULL, `staged_at_millis` INTEGER NOT NULL, `source_key` TEXT NOT NULL, " +
            "PRIMARY KEY(`location`))",
        "CREATE INDEX IF NOT EXISTS `index_staged_file_staged_at_millis` ON `staged_file` (`staged_at_millis`)",
        "CREATE TABLE IF NOT EXISTS `file_trash` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `backend` TEXT NOT NULL, " +
            "`state` TEXT NOT NULL, `tree_uri` TEXT, `original_parent` TEXT NOT NULL, `original_name` TEXT NOT NULL, " +
            "`trashed_location` TEXT NOT NULL, `size_bytes` INTEGER NOT NULL, `trashed_at_millis` INTEGER NOT NULL)",
        "CREATE INDEX IF NOT EXISTS `index_file_trash_trashed_at_millis` ON `file_trash` (`trashed_at_millis`)",
    )

    override fun migrate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)

    override fun migrate(connection: SQLiteConnection) = statements.forEach(connection::execSQL)
}

/**
 * v4 -> v5:
 * - `media_analysis.hash_source` (default 0 = not hashed under the current rules). Every existing partial and full
 *   hash is wiped, because they were read without ACCESS_MEDIA_LOCATION and so possibly from location-redacted
 *   bytes; the analyzer re-hashes from original bytes. Visual signals are kept.
 * - `compress_job`, the compression queue.
 * Statements copied from the exported v5 schema and checked against it by Migration4To5Test.
 */
object Migration4To5 : Migration(4, 5) {

    val statements: List<String> = listOf(
        "ALTER TABLE `media_analysis` ADD COLUMN `hash_source` INTEGER NOT NULL DEFAULT 0",
        "UPDATE `media_analysis` SET `partial_hash` = NULL, `full_hash` = NULL, `hash_failed` = 0, `hash_source` = 0",
        "CREATE TABLE IF NOT EXISTS `compress_job` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `media_id` INTEGER NOT NULL, " +
            "`media_type` TEXT NOT NULL, `uri` TEXT NOT NULL, `display_name` TEXT NOT NULL, `original_size_bytes` INTEGER NOT NULL, " +
            "`original_modified_seconds` INTEGER NOT NULL, `preset` TEXT NOT NULL, `max_dimension` TEXT NOT NULL, `state` TEXT NOT NULL, " +
            "`reason` TEXT, `estimated_bytes` INTEGER NOT NULL, `output_uri` TEXT, `output_size_bytes` INTEGER, " +
            "`original_state` TEXT NOT NULL, `attempts` INTEGER NOT NULL, `created_at_millis` INTEGER NOT NULL, " +
            "`updated_at_millis` INTEGER NOT NULL)",
        "CREATE INDEX IF NOT EXISTS `index_compress_job_state` ON `compress_job` (`state`)",
        "CREATE INDEX IF NOT EXISTS `index_compress_job_media_id` ON `compress_job` (`media_id`)",
    )

    override fun migrate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)

    override fun migrate(connection: SQLiteConnection) = statements.forEach(connection::execSQL)
}

/**
 * v5 -> v6: adds `freed_event` (space freed per source, for the stats screen and weekly history). Purely additive;
 * no history is back-filled. Statements copied from the exported v6 schema and checked against it by
 * Migration5To6Test.
 */
object Migration5To6 : Migration(5, 6) {

    val statements: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `freed_event` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at_millis` INTEGER NOT NULL, " +
            "`source` TEXT NOT NULL, `bytes` INTEGER NOT NULL, `items` INTEGER NOT NULL)",
        "CREATE INDEX IF NOT EXISTS `index_freed_event_at_millis` ON `freed_event` (`at_millis`)",
    )

    override fun migrate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)

    override fun migrate(connection: SQLiteConnection) = statements.forEach(connection::execSQL)
}
