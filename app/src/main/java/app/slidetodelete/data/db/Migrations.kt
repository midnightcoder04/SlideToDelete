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
