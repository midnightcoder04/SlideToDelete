package app.slidetodelete.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs [Migration9To10] on the exported v9 schema and compares the result with the exported v10 schema. */
class Migration9To10Test {

    private val migrated = SchemaDb(9)
    private val fresh: SQLiteConnection = BundledSQLiteDriver().open(":memory:").also { SchemaDb.create(it, 10) }

    @After fun tearDown() {
        migrated.close()
        fresh.close()
    }

    @Test fun versions() {
        assertEquals(9, Migration9To10.startVersion)
        assertEquals(10, Migration9To10.endVersion)
    }

    @Test fun migratedSchemaMatchesExportedV10() {
        Migration9To10.migrate(migrated.connection)
        assertEquals(SchemaDb.describe(fresh), SchemaDb.describe(migrated.connection))
    }

    @Test fun existingTrashRecordsCountAsDeletedFilesAndNewTablesStartEmpty() {
        migrated.exec(
            "INSERT INTO file_trash (backend, state, tree_uri, original_parent, original_name, trashed_location, size_bytes, " +
                "trashed_at_millis) VALUES ('LOCAL', 'TRASHED', NULL, '/a', 'b.pdf', '/t/b.pdf', 10, 5)",
        )

        Migration9To10.migrate(migrated.connection)

        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM file_trash WHERE source = 'FILES' AND size_bytes = 10"))
        assertEquals(listOf(0L), migrated.longs("SELECT COUNT(*) FROM move_item"))
        assertEquals(listOf(0L), migrated.longs("SELECT COUNT(*) FROM file_hash"))
        migrated.exec(
            "INSERT INTO move_item (kind, source_location, display_name, relative_path, size_bytes, modified_millis, source_key, state, " +
                "created_at_millis, updated_at_millis) VALUES ('MEDIA', 'content://m/1', 'a.jpg', 'DCIM/', 5, 0, 'browse', 'QUEUED', 0, 0)",
        )
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM move_item WHERE state = 'QUEUED'"))
    }
}
