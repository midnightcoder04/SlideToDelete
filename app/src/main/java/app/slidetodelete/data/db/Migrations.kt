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
