package app.slidetodelete.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs [Migration11To12] on the exported v11 schema (with the v8 staging guard) and compares it with v12. */
class Migration11To12Test {

    private val migrated = SchemaDb(11).also { it.exec(Migration7To8.V8_STAGING_TRIGGER) }
    private val fresh: SQLiteConnection = BundledSQLiteDriver().open(":memory:").also { SchemaDb.create(it, 12) }

    @After fun tearDown() {
        migrated.close()
        fresh.close()
    }

    private fun triggerSql(): String =
        migrated.query(app.slidetodelete.data.swipe.SqlQuery("SELECT sql FROM sqlite_master WHERE type = 'trigger' AND name = ?", listOf(MediaSql.STAGING_TRIGGER_NAME))) { getText(0) }.single()

    @Test fun versions() {
        assertEquals(11, Migration11To12.startVersion)
        assertEquals(12, Migration11To12.endVersion)
    }

    @Test fun migratedSchemaMatchesExportedV12() {
        Migration11To12.migrate(migrated.connection)
        assertEquals(SchemaDb.describe(fresh), SchemaDb.describe(migrated.connection))
    }

    @Test fun existingDecisionsAndQueuesAreKept() {
        migrated.media(1)
        migrated.media(2)
        migrated.stage(1)
        migrated.keep(2)
        migrated.exec("INSERT INTO swipe_action (deck_key, media_id, decision, created_at_millis) VALUES ('all', 1, 'DELETE', 5)")

        Migration11To12.migrate(migrated.connection)

        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM staged_deletion"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM keep_decision"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM swipe_action"))
        assertEquals(listOf(0L), migrated.longs("SELECT COUNT(*) FROM favorite_request"))
        assertEquals(listOf(0L), migrated.longs("SELECT COUNT(*) FROM album_move"))
    }

    @Test fun stagingGuardIsReplacedAndRefusesPendingFavourites() {
        assertTrue(!triggerSql().contains("favorite_request"))
        Migration11To12.migrate(migrated.connection)
        assertTrue(triggerSql().contains("favorite_request"))

        migrated.media(1)
        migrated.media(2)
        migrated.exec("INSERT INTO favorite_request (media_id, deck_key, state, queued_at_millis) VALUES (1, 'all', 'PENDING', 5)")
        migrated.stage(1)
        migrated.stage(2)
        assertEquals(listOf(2L), migrated.longs("SELECT media_id FROM staged_deletion"))

        // Declined at the system dialog: still a favourite for this app.
        migrated.exec("UPDATE favorite_request SET state = 'DECLINED' WHERE media_id = 1")
        migrated.stage(1)
        assertEquals(listOf(2L), migrated.longs("SELECT media_id FROM staged_deletion"))

        // Opening the database again (AppDatabase's callback) keeps the new guard.
        migrated.installStagingGuard()
        assertTrue(triggerSql().contains("favorite_request"))
    }

    @Test fun pendingFavouritesCountAsProtectedOnlyWhileFavouritesAreProtected() {
        Migration11To12.migrate(migrated.connection)
        migrated.media(1)
        migrated.media(2)
        migrated.media(3, favorite = true)
        migrated.exec("INSERT INTO favorite_request (media_id, deck_key, state, queued_at_millis) VALUES (1, 'all', 'PENDING', 5)")
        val protectedIds = "SELECT m.id FROM media_item m WHERE ${MediaSql.IS_PROTECTED} ORDER BY m.id"
        assertEquals(listOf(1L, 3L), migrated.longs(protectedIds))
        migrated.setProtectFavorites(false)
        assertEquals(emptyList<Long>(), migrated.longs(protectedIds))
    }
}
