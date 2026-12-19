package app.slidetodelete.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs [Migration8To9] on the exported v8 schema and compares the result with the exported v9 schema. */
class Migration8To9Test {

    private val migrated = SchemaDb(8)
    private val fresh: SQLiteConnection = BundledSQLiteDriver().open(":memory:").also { SchemaDb.create(it, 9) }

    @After fun tearDown() {
        migrated.close()
        fresh.close()
    }

    @Test fun versions() {
        assertEquals(8, Migration8To9.startVersion)
        assertEquals(9, Migration8To9.endVersion)
    }

    @Test fun migratedSchemaMatchesExportedV9() {
        Migration8To9.migrate(migrated.connection)
        assertEquals(SchemaDb.describe(fresh), SchemaDb.describe(migrated.connection))
    }

    @Test fun existingJobsAndAnalysisStayValidWithDefaults() {
        migrated.media(1, size = 8_000_000)
        migrated.exec(
            "INSERT INTO compress_job (id, media_id, media_type, uri, display_name, original_size_bytes, original_modified_seconds, preset, " +
                "max_dimension, state, estimated_bytes, original_state, attempts, created_at_millis, updated_at_millis) VALUES " +
                "(7, 1, 'IMAGE', 'content://m/1', 'IMG_1.jpg', 8000000, 0, 'identical', 'original', 'DONE', 6000000, 'AWAITING_TRASH', 1, 0, 0)",
        )
        migrated.exec(
            "INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, hash_failed, hash_source, visual_state, sharpness, updated_at_millis) " +
                "VALUES (1, 8000000, 0, 0, 1, 1, 42.0, 5)",
        )

        Migration8To9.migrate(migrated.connection)

        // Every existing job is an ordinary, user-queued compression; the original still waits for the trash.
        assertEquals(listOf(7L), migrated.longs("SELECT id FROM compress_job WHERE kind = 'COMPRESS' AND automatic = 0 AND trim_start_millis IS NULL"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM compress_job WHERE original_state = 'AWAITING_TRASH'"))
        // Cached signals are kept; the motion check is pending, so every photo is checked once.
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM media_analysis WHERE sharpness = 42.0 AND motion_state = 0 AND motion_video_bytes IS NULL"))
        assertEquals(listOf(0L), migrated.longs("SELECT COUNT(*) FROM auto_shrink_attempt"))
    }
}
