package app.slidetodelete.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.slidetodelete.data.media.MediaType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs [Migration7To8] on the exported v7 schema and compares the result with the exported v8 schema. */
class Migration7To8Test {

    private val migrated = SchemaDb(7)
    private val fresh: SQLiteConnection = BundledSQLiteDriver().open(":memory:").also { SchemaDb.create(it, 8) }

    @After fun tearDown() {
        migrated.close()
        fresh.close()
    }

    @Test fun versions() {
        assertEquals(7, Migration7To8.startVersion)
        assertEquals(8, Migration7To8.endVersion)
    }

    @Test fun migratedSchemaMatchesExportedV8() {
        Migration7To8.migrate(migrated.connection)
        assertEquals(SchemaDb.describe(fresh), SchemaDb.describe(migrated.connection))
    }

    @Test fun existingRowsStayValidWithDefaultsAndNoReindex() {
        migrated.media(1, size = 11, name = "a.jpg")
        migrated.media(2, type = MediaType.VIDEO, durationMillis = 5_000)
        migrated.stage(1)
        migrated.keep(2)

        Migration7To8.migrate(migrated.connection)

        assertEquals(listOf(1L, 2L), migrated.longs("SELECT id FROM media_item ORDER BY id"))
        assertEquals(listOf(0L, 0L), migrated.longs("SELECT is_favorite FROM media_item ORDER BY id"))
        assertEquals(listOf(2L), migrated.longs("SELECT COUNT(*) FROM media_item WHERE audio_kind IS NULL AND title IS NULL AND artist IS NULL AND album IS NULL"))
        assertEquals(listOf(11L, 100L), migrated.longs("SELECT size_bytes FROM media_item ORDER BY id"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM staged_deletion"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM keep_decision"))
        assertEquals(listOf(0L), migrated.longs("SELECT COUNT(*) FROM protected_bucket"))
        assertEquals(listOf(0L), migrated.longs("SELECT COUNT(*) FROM protection_setting"))
    }

    @Test fun migrationInstallsTheStagingGuard() {
        Migration7To8.migrate(migrated.connection)
        assertEquals(
            listOf(1L),
            migrated.longs("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' AND name = 'staged_deletion_refuse_protected'"),
        )
        migrated.media(5, bucketId = 9)
        migrated.protectBucket(9)
        migrated.stage(5)
        assertEquals(listOf(0L), migrated.longs("SELECT COUNT(*) FROM staged_deletion"))
        // Creating it again (as AppDatabase does on every open) is a no-op.
        migrated.installStagingGuard()
    }
}
