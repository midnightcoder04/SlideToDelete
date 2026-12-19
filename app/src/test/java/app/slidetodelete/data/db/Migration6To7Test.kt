package app.slidetodelete.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.swipe.DeckDefinition
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.DeckQueryBuilder
import app.slidetodelete.data.swipe.MediaFilter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs [Migration6To7] on the exported v6 schema and compares the result with the exported v7 schema. */
class Migration6To7Test {

    private val migrated = SchemaDb(6)
    private val fresh: SQLiteConnection = BundledSQLiteDriver().open(":memory:").also { SchemaDb.create(it, 7) }

    @After fun tearDown() {
        migrated.close()
        fresh.close()
    }

    @Test fun versions() {
        assertEquals(6, Migration6To7.startVersion)
        assertEquals(7, Migration6To7.endVersion)
    }

    @Test fun migratedSchemaMatchesExportedV7() {
        Migration6To7.migrate(migrated.connection)
        assertEquals(SchemaDb.describe(fresh), SchemaDb.describe(migrated.connection))
    }

    @Test fun rowsSurviveAndEffectiveDateIsBackFilledAsTheOldExpression() {
        migrated.media(1, takenMillis = 7_000, size = 11, name = "b.jpg", type = MediaType.VIDEO, durationMillis = 5_000)
        migrated.media(2, takenMillis = null, modifiedSeconds = 5, addedSeconds = 1, name = "A.jpg") // modified: 5_000
        migrated.media(3, takenMillis = null, modifiedSeconds = 0, addedSeconds = 3, name = "c.jpg") // added: 3_000
        migrated.stage(1)
        migrated.keep(2)
        // The v6 queries computed the date on the fly; their order is the reference.
        val oldExpression = "COALESCE(m.date_taken_millis, (CASE WHEN m.date_modified_seconds > 0 THEN m.date_modified_seconds " +
            "ELSE m.date_added_seconds END) * 1000)"
        val before = migrated.longs("SELECT m.id FROM media_item m ORDER BY $oldExpression DESC, m.id DESC")

        Migration6To7.migrate(migrated.connection)

        assertEquals(listOf(7_000L, 5_000L, 3_000L), migrated.longs("SELECT effective_date_millis FROM media_item ORDER BY id"))
        assertEquals(listOf(1L, 2L, 3L), before)
        // The deck queue reads the protection tables (v8, and favorite_request since v12), so it runs after the later
        // migrations too.
        listOf(Migration7To8, Migration8To9, Migration9To10, Migration10To11, Migration11To12).forEach { it.migrate(migrated.connection) }
        val newest = DeckQueryBuilder.queue(DeckDefinition(DeckId.All, MediaFilter(), DeckOrder.NEWEST), 0, 10)
        assertEquals(listOf(3L), migrated.longs(newest)) // 1 is staged and 2 kept: the queue hides them
        assertEquals(listOf(1L, 2L, 3L), migrated.longs("SELECT m.id FROM media_item m ORDER BY ${MediaSql.EFFECTIVE_DATE} DESC, m.id DESC"))
        assertEquals(listOf(11L, 100L, 100L), migrated.longs("SELECT size_bytes FROM media_item ORDER BY id"))
        assertEquals(listOf(5_000L), migrated.longs("SELECT duration_millis FROM media_item WHERE id = 1"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM staged_deletion"))
        assertEquals(listOf(1L), migrated.longs("SELECT COUNT(*) FROM keep_decision"))
        // display_name is NOCASE now: "A.jpg" sorts with "b.jpg" and "c.jpg" case-insensitively.
        assertEquals(listOf(2L, 1L, 3L), migrated.longs("SELECT id FROM media_item ORDER BY display_name"))
        assertEquals(listOf(0L), migrated.longs("SELECT COUNT(*) FROM trash_credit"))
    }
}
