package app.slidetodelete.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs [Migration10To11] on the exported v10 schema and compares the result with the exported v11 schema. */
class Migration10To11Test {

    private val migrated = SchemaDb(10)
    private val fresh: SQLiteConnection = BundledSQLiteDriver().open(":memory:").also { SchemaDb.create(it, 11) }

    @After fun tearDown() {
        migrated.close()
        fresh.close()
    }

    @Test fun versions() {
        assertEquals(10, Migration10To11.startVersion)
        assertEquals(11, Migration10To11.endVersion)
    }

    @Test fun migratedSchemaMatchesExportedV11() {
        Migration10To11.migrate(migrated.connection)
        assertEquals(SchemaDb.describe(fresh), SchemaDb.describe(migrated.connection))
    }

    @Test fun existingAnalysisIsKeptAndStartsUnclassified() {
        migrated.exec(
            "INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, hash_failed, hash_source, visual_state, dhash, " +
                "sharpness, luminance, updated_at_millis, motion_state) VALUES (1, 10, 5, 0, 1, 1, 42, 12.5, 80.0, 7, 1)",
        )

        Migration10To11.migrate(migrated.connection)

        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM media_analysis WHERE dhash = 42 AND visual_state = 1 AND motion_state = 1"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM media_analysis WHERE category IS NULL AND category_score IS NULL AND category_version = 0"))
        migrated.exec("UPDATE media_analysis SET category = 'food', category_score = 0.7, category_version = 257 WHERE media_id = 1")
        assertEquals(listOf(257L), migrated.longs("SELECT category_version FROM media_analysis WHERE category = 'food'"))
    }
}
