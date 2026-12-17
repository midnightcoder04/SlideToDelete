package app.slidetodelete.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Runs [Migration3To4] on a database built from the exported v3 schema and checks the result against the
 * exported v4 schema (tables, columns, indices), with every v3 row intact and the new tables usable.
 */
class Migration3To4Test {

    private val migrated = SchemaDb(3)
    private val fresh: SQLiteConnection = BundledSQLiteDriver().open(":memory:").also { SchemaDb.create(it, 4) }

    @After fun tearDown() {
        migrated.close()
        fresh.close()
    }

    @Test fun versions() {
        assertEquals(3, Migration3To4.startVersion)
        assertEquals(4, Migration3To4.endVersion)
    }

    @Test fun migratedSchemaMatchesExportedV4() {
        Migration3To4.migrate(migrated.connection)
        assertEquals(SchemaDb.describe(fresh), SchemaDb.describe(migrated.connection))
    }

    @Test fun existingRowsSurviveAndNewTablesWork() {
        migrated.media(1, size = 123)
        migrated.keep(1, deck = "folder:9")
        migrated.stage(1, deck = "custom:filter:abc")
        migrated.exec("INSERT INTO swipe_action (deck_key, media_id, decision, created_at_millis) VALUES ('all', 1, 'LATER', 5)")
        migrated.exec("INSERT INTO swipe_session (deck_key, started_at_millis, random_seed) VALUES ('all', 1, 2)")
        migrated.exec("INSERT INTO custom_deck (deck_key, name, spec_json, created_at_millis) VALUES ('custom:saved:x', 'Big', '{}', 1)")

        Migration3To4.migrate(migrated.connection)

        assertEquals(listOf(123L), migrated.longs("SELECT size_bytes FROM media_item"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM keep_decision WHERE deck_key = 'folder:9'"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM staged_deletion"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM swipe_action"))
        assertEquals(listOf(2L), migrated.longs("SELECT random_seed FROM swipe_session"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM custom_deck"))

        migrated.exec(
            "INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, hash_failed, visual_state, updated_at_millis) " +
                "VALUES (1, 123, 0, 0, 0, 1)",
        )
        migrated.exec("INSERT INTO smart_set_member (set_key, media_id) VALUES ('smart:duplicates', 1)")
        migrated.exec(
            "INSERT INTO staged_file (location, backend, tree_uri, parent_location, display_name, size_bytes, modified_millis, " +
                "staged_at_millis, source_key) VALUES ('/d/a.pdf', 'LOCAL', NULL, '/d', 'a.pdf', 1, 1, 1, 'smart:downloads')",
        )
        migrated.exec(
            "INSERT INTO file_trash (backend, state, tree_uri, original_parent, original_name, trashed_location, size_bytes, " +
                "trashed_at_millis) VALUES ('LOCAL', 'TRASHED', NULL, '/d', 'a.pdf', '/t/1', 1, 1)",
        )
        assertEquals(listOf(1L), migrated.longs("SELECT id FROM file_trash"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM smart_set_member"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM staged_file"))
    }
}
