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

/**
 * v6 -> v7:
 * - `media_item` is rebuilt: `display_name` becomes COLLATE NOCASE (so the case-insensitive name sort can use an
 *   index) and the new `effective_date_millis` (date taken, else modified, else added) is back-filled with exactly
 *   the expression the queries used before ([MediaSql.EFFECTIVE_DATE_EXPRESSION]), so every date sort, filter and
 *   month group returns the same rows in the same order. New indices back the date, name and duration sorts.
 *   Rows keep their ids, so staged, kept and analysed items are untouched.
 * - `trash_credit` (what was counted as freed for media moved to the system trash). Nothing is back-filled.
 * Statements copied from the exported v7 schema and checked against it by Migration6To7Test.
 */
object Migration6To7 : Migration(6, 7) {

    private const val COLUMNS = "`id`, `media_type`, `uri`, `display_name`, `size_bytes`, `date_taken_millis`, `date_added_seconds`, " +
        "`date_modified_seconds`, `bucket_id`, `bucket_name`, `relative_path`, `mime_type`, `width`, `height`, `duration_millis`"

    val statements: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `_new_media_item` (`id` INTEGER NOT NULL, `media_type` TEXT NOT NULL, `uri` TEXT NOT NULL, " +
            "`display_name` TEXT NOT NULL COLLATE NOCASE, `size_bytes` INTEGER NOT NULL, `date_taken_millis` INTEGER, " +
            "`date_added_seconds` INTEGER NOT NULL, `date_modified_seconds` INTEGER NOT NULL, `bucket_id` INTEGER, `bucket_name` TEXT, " +
            "`relative_path` TEXT, `mime_type` TEXT, `width` INTEGER, `height` INTEGER, `duration_millis` INTEGER, " +
            "`effective_date_millis` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "INSERT INTO `_new_media_item` ($COLUMNS, `effective_date_millis`) SELECT $COLUMNS, ${MediaSql.EFFECTIVE_DATE_EXPRESSION} FROM `media_item`",
        "DROP TABLE `media_item`",
        "ALTER TABLE `_new_media_item` RENAME TO `media_item`",
        "CREATE INDEX IF NOT EXISTS `index_media_item_bucket_id` ON `media_item` (`bucket_id`)",
        "CREATE INDEX IF NOT EXISTS `index_media_item_size_bytes` ON `media_item` (`size_bytes`)",
        "CREATE INDEX IF NOT EXISTS `index_media_item_media_type` ON `media_item` (`media_type`)",
        "CREATE INDEX IF NOT EXISTS `index_media_item_effective_date_millis` ON `media_item` (`effective_date_millis`)",
        "CREATE INDEX IF NOT EXISTS `index_media_item_display_name` ON `media_item` (`display_name`)",
        "CREATE INDEX IF NOT EXISTS `index_media_item_duration_millis_size_bytes` ON `media_item` (`duration_millis`, `size_bytes`)",
        "CREATE TABLE IF NOT EXISTS `trash_credit` (`media_id` INTEGER NOT NULL, `source` TEXT NOT NULL, `bytes` INTEGER NOT NULL, " +
            "`items` INTEGER NOT NULL, `freed_at_millis` INTEGER NOT NULL, PRIMARY KEY(`media_id`))",
    )

    override fun migrate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)

    override fun migrate(connection: SQLiteConnection) = statements.forEach(connection::execSQL)
}

/**
 * v7 -> v8 (protection and audio), purely additive:
 * - `media_item` gains `is_favorite` (MediaStore IS_FAVORITE, 0 until the next index sync reads it) and the audio
 *   columns `audio_kind`, `title`, `artist`, `album` (NULL for every existing row, which are all photos and videos).
 *   No re-index is forced: the sync that runs on every app resume compares each scanned item with its row, sees the
 *   new favourite flag differ and rewrites just those rows; audio rows are simply added.
 * - `protected_bucket` (albums the user protected) and `protection_setting` (the "Protect favourites" switch; no row
 *   means on).
 * - The trigger that refuses to stage protected items ([MediaSql.REFUSE_PROTECTED_STAGING_TRIGGER]). Triggers are not
 *   part of Room's exported schema, so AppDatabase also creates it on open.
 * Statements copied from the exported v8 schema and checked against it by Migration7To8Test.
 */
object Migration7To8 : Migration(7, 8) {

    /**
     * The staging guard exactly as v8 created it. Frozen here: the current [MediaSql.REFUSE_PROTECTED_STAGING_TRIGGER]
     * reads `favorite_request` (v12), which does not exist yet at v8. [Migration11To12] replaces it.
     */
    const val V8_STAGING_TRIGGER =
        "CREATE TRIGGER IF NOT EXISTS `staged_deletion_refuse_protected` BEFORE INSERT ON `staged_deletion` " +
            "WHEN EXISTS (SELECT 1 FROM media_item m WHERE m.id = NEW.media_id AND " +
            "((EXISTS (SELECT 1 FROM protected_bucket pb WHERE pb.bucket_id = m.bucket_id)) OR (m.is_favorite = 1 AND " +
            "COALESCE((SELECT ps.protect_favorites FROM protection_setting ps WHERE ps.id = 1), 1) = 1))) " +
            "BEGIN SELECT RAISE(IGNORE); END"

    val statements: List<String> = listOf(
        "ALTER TABLE `media_item` ADD COLUMN `is_favorite` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `media_item` ADD COLUMN `audio_kind` TEXT",
        "ALTER TABLE `media_item` ADD COLUMN `title` TEXT",
        "ALTER TABLE `media_item` ADD COLUMN `artist` TEXT",
        "ALTER TABLE `media_item` ADD COLUMN `album` TEXT",
        "CREATE TABLE IF NOT EXISTS `protected_bucket` (`bucket_id` INTEGER NOT NULL, `bucket_name` TEXT, " +
            "`added_at_millis` INTEGER NOT NULL, PRIMARY KEY(`bucket_id`))",
        "CREATE TABLE IF NOT EXISTS `protection_setting` (`id` INTEGER NOT NULL, `protect_favorites` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        V8_STAGING_TRIGGER,
    )

    override fun migrate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)

    override fun migrate(connection: SQLiteConnection) = statements.forEach(connection::execSQL)
}

/**
 * v8 -> v9 (shrink without deleting), purely additive:
 * - `compress_job.kind` (every existing job is a compression), the trim range and `automatic` (auto-shrink).
 * - `media_analysis.motion_state` (0 = not checked yet, so every photo is checked once on the next analysis run),
 *   `motion_video_bytes` and `motion_unsupported`. Other cached signals are kept.
 * - `auto_shrink_attempt`, what auto-shrink already queued once.
 * Statements copied from the exported v9 schema and checked against it by Migration8To9Test.
 */
object Migration8To9 : Migration(8, 9) {

    val statements: List<String> = listOf(
        "ALTER TABLE `compress_job` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'COMPRESS'",
        "ALTER TABLE `compress_job` ADD COLUMN `trim_start_millis` INTEGER",
        "ALTER TABLE `compress_job` ADD COLUMN `trim_end_millis` INTEGER",
        "ALTER TABLE `compress_job` ADD COLUMN `automatic` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `media_analysis` ADD COLUMN `motion_state` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `media_analysis` ADD COLUMN `motion_video_bytes` INTEGER",
        "ALTER TABLE `media_analysis` ADD COLUMN `motion_unsupported` TEXT",
        "CREATE TABLE IF NOT EXISTS `auto_shrink_attempt` (`media_id` INTEGER NOT NULL, `size_bytes` INTEGER NOT NULL, " +
            "`date_modified_seconds` INTEGER NOT NULL, `attempted_at_millis` INTEGER NOT NULL, PRIMARY KEY(`media_id`))",
    )

    override fun migrate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)

    override fun migrate(connection: SQLiteConnection) = statements.forEach(connection::execSQL)
}

/**
 * v9 -> v10 (files), purely additive:
 * - `move_item`: the move-to-SD/USB queue ("Move instead of delete").
 * - `file_hash`: the duplicate-file hash cache, keyed by file identity and valid only for the recorded size and date.
 * - `file_trash.source`: what a trashed file was counted as (every existing record is a deleted file, `FILES`).
 * Statements copied from the exported v10 schema and checked against it by Migration9To10Test.
 */
object Migration9To10 : Migration(9, 10) {

    val statements: List<String> = listOf(
        "ALTER TABLE `file_trash` ADD COLUMN `source` TEXT NOT NULL DEFAULT 'FILES'",
        "CREATE TABLE IF NOT EXISTS `move_item` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `kind` TEXT NOT NULL, " +
            "`media_id` INTEGER, `media_type` TEXT, `backend` TEXT, `source_location` TEXT NOT NULL, `tree_uri` TEXT, " +
            "`parent_location` TEXT, `display_name` TEXT NOT NULL, `relative_path` TEXT NOT NULL, `source_volume` TEXT, " +
            "`mime_type` TEXT, `size_bytes` INTEGER NOT NULL, `modified_millis` INTEGER NOT NULL, `source_key` TEXT NOT NULL, " +
            "`removal` TEXT, `state` TEXT NOT NULL, `result` TEXT, `destination_tree` TEXT, `temp_uri` TEXT, " +
            "`destination_uri` TEXT, `destination_name` TEXT, `sha256` TEXT, `created_at_millis` INTEGER NOT NULL, " +
            "`updated_at_millis` INTEGER NOT NULL)",
        "CREATE INDEX IF NOT EXISTS `index_move_item_state` ON `move_item` (`state`)",
        "CREATE INDEX IF NOT EXISTS `index_move_item_media_id` ON `move_item` (`media_id`)",
        "CREATE TABLE IF NOT EXISTS `file_hash` (`location` TEXT NOT NULL, `size_bytes` INTEGER NOT NULL, " +
            "`modified_millis` INTEGER NOT NULL, `partial_hash` TEXT, `full_hash` TEXT, `hash_failed` INTEGER NOT NULL, " +
            "`updated_at_millis` INTEGER NOT NULL, PRIMARY KEY(`location`))",
    )

    override fun migrate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)

    override fun migrate(connection: SQLiteConnection) = statements.forEach(connection::execSQL)
}

/**
 * v10 -> v11 (on-device photo categories), purely additive: `media_analysis` gains the category, its score and the
 * classifier/rules version it was computed with. Every existing row starts unclassified (version 0), so the next
 * analysis run classifies the library. Statements copied from the exported v11 schema and checked against it by
 * Migration10To11Test.
 */
object Migration10To11 : Migration(10, 11) {

    val statements: List<String> = listOf(
        "ALTER TABLE `media_analysis` ADD COLUMN `category` TEXT",
        "ALTER TABLE `media_analysis` ADD COLUMN `category_score` REAL",
        "ALTER TABLE `media_analysis` ADD COLUMN `category_version` INTEGER NOT NULL DEFAULT 0",
    )

    override fun migrate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)

    override fun migrate(connection: SQLiteConnection) = statements.forEach(connection::execSQL)
}

/**
 * v11 -> v12 (configurable swipe actions), additive:
 * - `favorite_request`: favourites asked for by a swipe, applied later in one batched system request. Pending (and
 *   declined) rows count as favourites for protection ([MediaSql.IS_FAVORITE]).
 * - `album_move`: "Move to an album" swipes, applied later in one batched write request.
 * - The staging guard is dropped and recreated so its body includes pending favourites (`IF NOT EXISTS` on open would
 *   otherwise keep the v8 body forever).
 * Statements copied from the exported v12 schema and checked against it by Migration11To12Test.
 */
object Migration11To12 : Migration(11, 12) {

    val statements: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `favorite_request` (`media_id` INTEGER NOT NULL, `deck_key` TEXT NOT NULL, `state` TEXT NOT NULL, " +
            "`queued_at_millis` INTEGER NOT NULL, PRIMARY KEY(`media_id`))",
        "CREATE INDEX IF NOT EXISTS `index_favorite_request_state` ON `favorite_request` (`state`)",
        "CREATE TABLE IF NOT EXISTS `album_move` (`media_id` INTEGER NOT NULL, `deck_key` TEXT NOT NULL, `relative_path` TEXT NOT NULL, " +
            "`album_name` TEXT NOT NULL, `queued_at_millis` INTEGER NOT NULL, PRIMARY KEY(`media_id`))",
        "DROP TRIGGER IF EXISTS `${MediaSql.STAGING_TRIGGER_NAME}`",
        MediaSql.REFUSE_PROTECTED_STAGING_TRIGGER,
    )

    override fun migrate(db: SupportSQLiteDatabase) = statements.forEach(db::execSQL)

    override fun migrate(connection: SQLiteConnection) = statements.forEach(connection::execSQL)
}
