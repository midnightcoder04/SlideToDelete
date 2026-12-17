package app.slidetodelete.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Runs [Migration4To5] on a database built from the exported v4 schema and checks the result against the exported
 * v5 schema. Columns are compared by name (as Room validates them): ALTER TABLE appends `hash_source` at the end.
 */
class Migration4To5Test {

    private val migrated = SchemaDb(4)
    private val fresh: SQLiteConnection = BundledSQLiteDriver().open(":memory:").also { SchemaDb.create(it, 5) }

    @After fun tearDown() {
        migrated.close()
        fresh.close()
    }

    private fun describeByName(db: SQLiteConnection) = SchemaDb.describe(db).mapValues { (_, lines) -> lines.sorted() }

    @Test fun versions() {
        assertEquals(4, Migration4To5.startVersion)
        assertEquals(5, Migration4To5.endVersion)
    }

    @Test fun migratedSchemaMatchesExportedV5() {
        Migration4To5.migrate(migrated.connection)
        assertEquals(describeByName(fresh), describeByName(migrated.connection))
    }

    @Test fun oldHashesAreWipedButVisualSignalsAndOtherRowsSurvive() {
        migrated.media(1, size = 123)
        migrated.stage(1)
        migrated.exec(
            "INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, partial_hash, full_hash, hash_failed, visual_state, " +
                "dhash, sharpness, luminance, updated_at_millis) VALUES (1, 123, 0, 'p', 'F', 1, 1, 42, 10.5, 99.0, 7)",
        )
        migrated.exec("INSERT INTO smart_set_member (set_key, media_id) VALUES ('smart:duplicates', 1)")

        Migration4To5.migrate(migrated.connection)

        // Hashes read before this version may come from location-redacted bytes: all gone, source "none".
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM media_analysis WHERE partial_hash IS NULL AND full_hash IS NULL"))
        assertEquals(listOf(0L), migrated.longs("SELECT hash_failed FROM media_analysis"))
        assertEquals(listOf(0L), migrated.longs("SELECT hash_source FROM media_analysis"))
        // Visual signals do not depend on location metadata and are kept.
        assertEquals(listOf(42L), migrated.longs("SELECT dhash FROM media_analysis"))
        assertEquals(listOf(1L), migrated.longs("SELECT visual_state FROM media_analysis"))
        assertEquals(listOf(123L), migrated.longs("SELECT size_bytes FROM media_item"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM staged_deletion"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM smart_set_member"))

        // New rows get the default source.
        migrated.exec(
            "INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, hash_failed, visual_state, updated_at_millis) " +
                "VALUES (2, 1, 0, 0, 0, 1)",
        )
        assertEquals(listOf(0L), migrated.longs("SELECT hash_source FROM media_analysis WHERE media_id = 2"))

        migrated.exec(
            "INSERT INTO compress_job (media_id, media_type, uri, display_name, original_size_bytes, original_modified_seconds, preset, " +
                "max_dimension, state, reason, estimated_bytes, output_uri, output_size_bytes, original_state, attempts, created_at_millis, " +
                "updated_at_millis) VALUES (1, 'VIDEO', 'content://x/1', 'a.mp4', 100, 5, 'balanced', 'original', 'QUEUED', NULL, 40, " +
                "NULL, NULL, 'UNTOUCHED', 0, 1, 1)",
        )
        assertEquals(listOf(1L), migrated.longs("SELECT id FROM compress_job WHERE state = 'QUEUED'"))
    }
}
