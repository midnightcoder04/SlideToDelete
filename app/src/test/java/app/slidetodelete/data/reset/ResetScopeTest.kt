package app.slidetodelete.data.reset

import app.slidetodelete.data.db.SchemaDb
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResetScopeTest {

    private val db = SchemaDb(CURRENT_VERSION)

    @After fun tearDown() = db.close()

    private fun schemaTables(): Set<String> =
        Json.parseToJsonElement(SchemaDb.schemaFile(CURRENT_VERSION).readText()).jsonObject.getValue("database").jsonObject
            .getValue("entities").jsonArray.map { it.jsonObject.getValue("tableName").jsonPrimitive.content }.toSet()

    @Test fun everyTableIsEitherClearedOrDeliberatelyKept() {
        // A new table must be added to one of the two lists, so a reset never silently skips (or wipes) it.
        assertEquals(schemaTables(), ResetScope.TABLES_CLEARED.toSet() + ResetScope.TABLES_KEPT)
        assertTrue(ResetScope.TABLES_CLEARED.intersect(ResetScope.TABLES_KEPT).isEmpty())
    }

    @Test fun appTrashRecordsAreKeptSoTrashedFilesStayRestorable() {
        assertEquals(setOf("file_trash"), ResetScope.TABLES_KEPT)
    }

    @Test fun resetClearsDecisionsAndCachesButNotTheAppTrash() {
        db.media(1)
        db.media(2)
        db.stage(1)
        db.keep(2)
        db.exec("INSERT INTO swipe_action (deck_key, media_id, decision, created_at_millis) VALUES ('all', 1, 'DELETE', 5)")
        db.exec("INSERT INTO swipe_session (deck_key, started_at_millis, random_seed) VALUES ('all', 1, 2)")
        db.exec("INSERT INTO custom_deck (deck_key, name, spec_json, created_at_millis) VALUES ('custom:saved:x', 'x', '{}', 1)")
        db.exec("INSERT INTO smart_set_member (set_key, media_id) VALUES ('smart:duplicates', 1)")
        db.exec("INSERT INTO freed_event (at_millis, source, bytes, items) VALUES (1, 'SWIPE', 100, 2)")
        db.exec(
            "INSERT INTO file_trash (backend, state, tree_uri, original_parent, original_name, trashed_location, size_bytes, " +
                "trashed_at_millis) VALUES ('LOCAL', 'TRASHED', NULL, '/a', 'b.pdf', '/t/b.pdf', 10, 5)",
        )

        ResetScope.statements.forEach(db::exec)

        ResetScope.TABLES_CLEARED.forEach { table ->
            assertEquals("$table should be empty", listOf(0L), db.longs("SELECT COUNT(*) FROM `$table`"))
        }
        assertEquals(listOf(1L), db.longs("SELECT COUNT(*) FROM file_trash"))
        assertEquals(listOf(10L), db.longs("SELECT size_bytes FROM file_trash"))
    }

    @Test fun onlyThePermissionMarkersSurviveInPreferences() {
        val keys = listOf(
            "media_permission_requested", "lifetime_bytes_freed", "goal_target_bytes", "reminder_settings", "theme_mode",
            "skip_trash", "intro_seen", "audio_permission_requested", "autoplay_audio", "quick_win_state",
            "swipe_actions", "swipe_buttons", "swipe_hint_seen", "deck_sort", "hide_finished_decks", "round_size", "swipe_sounds",
        )
        assertEquals(setOf("media_permission_requested", "audio_permission_requested"), ResetScope.keptPreferences(keys))
    }

    @Test fun resetClearsProtection() {
        db.protectBucket(7)
        db.setProtectFavorites(false)
        ResetScope.statements.forEach(db::exec)
        assertEquals(listOf(0L), db.longs("SELECT COUNT(*) FROM protected_bucket"))
        assertEquals(listOf(0L), db.longs("SELECT COUNT(*) FROM protection_setting"))
    }

    private companion object {
        const val CURRENT_VERSION = 12
    }
}
