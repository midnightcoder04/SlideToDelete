package app.slidetodelete.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Runs [Migration2To3] on a database built from the exported v2 schema and checks that the result has exactly
 * the tables, columns and indices of the exported v3 schema (what Room validates on open), with old rows intact.
 */
class MigrationTest {

    private val migrated = SchemaDb(2)
    private val fresh: SQLiteConnection = BundledSQLiteDriver().open(":memory:").also { SchemaDb.create(it, 3) }

    @After fun tearDown() {
        migrated.close()
        fresh.close()
    }

    @Test fun versions() {
        assertEquals(2, Migration2To3.startVersion)
        assertEquals(3, Migration2To3.endVersion)
    }

    @Test fun migratedSchemaMatchesExportedV3() {
        Migration2To3.migrate(migrated.connection)
        assertEquals(describe(fresh), describe(migrated.connection))
    }

    @Test fun existingRowsSurviveAndNewTableWorks() {
        migrated.media(1, size = 123)
        migrated.keep(1, deck = "folder:9")
        migrated.stage(1, deck = "custom:filter:abc")
        migrated.exec("INSERT INTO swipe_action (deck_key, media_id, decision, created_at_millis) VALUES ('all', 1, 'LATER', 5)")
        migrated.exec("INSERT INTO swipe_session (deck_key, started_at_millis, random_seed) VALUES ('all', 1, 2)")

        Migration2To3.migrate(migrated.connection)

        assertEquals(listOf(123L), migrated.longs("SELECT size_bytes FROM media_item"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM keep_decision WHERE deck_key = 'folder:9'"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM staged_deletion WHERE deck_key = 'custom:filter:abc'"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM swipe_action"))
        assertEquals(listOf(2L), migrated.longs("SELECT random_seed FROM swipe_session"))
        migrated.exec("INSERT INTO custom_deck (deck_key, name, spec_json, created_at_millis) VALUES ('custom:saved:x', 'Big', '{}', 1)")
        migrated.exec("INSERT INTO custom_deck (deck_key, name, spec_json, created_at_millis) VALUES ('custom:filter:y', NULL, '{}', 2)")
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM custom_deck WHERE name IS NOT NULL"))
    }

    /** Tables with their columns and indices, as SQLite reports them. */
    private fun describe(db: SQLiteConnection): Map<String, List<String>> {
        val tables = rows(db, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name") { getText(0) }
        return tables.associateWith { table ->
            val columns = rows(db, "PRAGMA table_info(`$table`)") {
                // name, type, notnull, default, pk position
                listOf(getText(1), getText(2), getLong(3), if (isNull(4)) null else getText(4), getLong(5)).joinToString("|")
            }
            val indices = rows(db, "PRAGMA index_list(`$table`)") { getText(1) to getLong(2) }
                .filterNot { (name, _) -> name.startsWith("sqlite_autoindex") }
                .map { (name, unique) ->
                    val cols = rows(db, "PRAGMA index_info(`$name`)") { getText(2) }
                    "index $name unique=$unique on $cols"
                }
                .sorted()
            columns + indices
        }
    }

    private fun <T> rows(db: SQLiteConnection, sql: String, row: androidx.sqlite.SQLiteStatement.() -> T): List<T> =
        db.prepare(sql).use { st -> buildList { while (st.step()) add(st.row()) } }
}
