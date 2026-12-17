package app.slidetodelete.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs [Migration5To6] on the exported v5 schema and compares the result with the exported v6 schema. */
class Migration5To6Test {

    private val migrated = SchemaDb(5)
    private val fresh: SQLiteConnection = BundledSQLiteDriver().open(":memory:").also { SchemaDb.create(it, 6) }

    @After fun tearDown() {
        migrated.close()
        fresh.close()
    }

    @Test fun versions() {
        assertEquals(5, Migration5To6.startVersion)
        assertEquals(6, Migration5To6.endVersion)
    }

    @Test fun migratedSchemaMatchesExportedV6() {
        Migration5To6.migrate(migrated.connection)
        assertEquals(SchemaDb.describe(fresh), SchemaDb.describe(migrated.connection))
    }

    @Test fun existingRowsSurviveAndNoHistoryIsInvented() {
        migrated.media(1, size = 123)
        migrated.stage(1, deck = "browse")
        migrated.keep(2)
        migrated.exec(
            "INSERT INTO file_trash (backend, state, tree_uri, original_parent, original_name, trashed_location, size_bytes, " +
                "trashed_at_millis) VALUES ('LOCAL', 'TRASHED', NULL, '/a', 'b.pdf', '/t/b.pdf', 10, 5)",
        )

        Migration5To6.migrate(migrated.connection)

        assertEquals(listOf(123L), migrated.longs("SELECT size_bytes FROM media_item"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM staged_deletion"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM keep_decision"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM file_trash"))
        // Past activity is never back-filled into the per-source log.
        assertEquals(listOf(0L), migrated.longs("SELECT COUNT(*) FROM freed_event"))

        migrated.exec("INSERT INTO freed_event (at_millis, source, bytes, items) VALUES (1, 'SWIPE', 100, 2)")
        assertEquals(listOf(100L), migrated.longs("SELECT bytes FROM freed_event"))
    }
}
