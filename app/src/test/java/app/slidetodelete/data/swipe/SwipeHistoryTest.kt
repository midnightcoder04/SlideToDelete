package app.slidetodelete.data.swipe

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeHistoryTest {

    /** In-memory stand-in for the Room tables; behaves like a fresh process when [reload]ed. */
    private class FakeStore(val indexed: MutableSet<Long> = (1L..100L).toMutableSet()) : DecisionStore {
        val actions = mutableListOf<SwipeRecord>()
        val staged = mutableMapOf<Long, String>()
        val kept = mutableMapOf<Long, String>()
        private var nextId = 1L

        override suspend fun appendAction(deckKey: String, mediaId: Long, decision: SwipeDecision, atMillis: Long) {
            actions += SwipeRecord(nextId++, deckKey, mediaId, decision)
        }

        override suspend fun lastAction(deckKey: String) = actions.lastOrNull { it.deckKey == deckKey }
        override suspend fun removeAction(actionId: Long) { actions.removeAll { it.id == actionId } }
        override suspend fun stage(mediaId: Long, deckKey: String, atMillis: Long) { staged[mediaId] = deckKey }
        override suspend fun unstage(mediaId: Long) { staged.remove(mediaId) }
        override suspend fun keep(mediaId: Long, deckKey: String, atMillis: Long) { kept[mediaId] = deckKey }
        override suspend fun unkeep(mediaId: Long) { kept.remove(mediaId) }
        override suspend fun isIndexed(mediaId: Long) = mediaId in indexed

        /** Copies persisted state only, as if the process had died and restarted. */
        fun reload() = FakeStore(indexed).also { copy ->
            copy.actions += actions
            copy.staged += staged
            copy.kept += kept
            copy.nextId = nextId
        }
    }

    @Test fun recordAppliesDecisions() = runTest {
        val store = FakeStore()
        SwipeHistory.record(store, "all", 1, SwipeDecision.DELETE, 0)
        SwipeHistory.record(store, "all", 2, SwipeDecision.KEEP, 0)
        SwipeHistory.record(store, "all", 3, SwipeDecision.LATER, 0)
        assertEquals(mapOf(1L to "all"), store.staged)
        assertEquals(mapOf(2L to "all"), store.kept)
        assertEquals(listOf(1L, 2L, 3L), store.actions.map { it.mediaId })
    }

    @Test fun unlimitedUndoRestoresEverythingInReverseOrder() = runTest {
        val store = FakeStore()
        val decisions = (1L..60L).map { it to SwipeDecision.entries[(it % 3).toInt()] }
        decisions.forEach { (id, d) -> SwipeHistory.record(store, "all", id, d, id) }

        val undone = mutableListOf<SwipeRecord>()
        while (true) undone += SwipeHistory.undo(store, "all") ?: break

        assertEquals(decisions.reversed(), undone.map { it.mediaId to it.decision })
        assertTrue(store.staged.isEmpty())
        assertTrue(store.kept.isEmpty())
        assertTrue(store.actions.isEmpty())
        assertNull(SwipeHistory.undo(store, "all"))
    }

    @Test fun undoSurvivesProcessDeath() = runTest {
        val before = FakeStore()
        SwipeHistory.record(before, "all", 1, SwipeDecision.DELETE, 0)
        SwipeHistory.record(before, "all", 2, SwipeDecision.KEEP, 0)
        val after = before.reload()
        assertEquals(2L, SwipeHistory.undo(after, "all")!!.mediaId)
        assertEquals(1L, SwipeHistory.undo(after, "all")!!.mediaId)
        assertTrue(after.staged.isEmpty() && after.kept.isEmpty())
    }

    @Test fun undoIsPerDeckSession() = runTest {
        val store = FakeStore()
        SwipeHistory.record(store, "all", 1, SwipeDecision.DELETE, 0)
        SwipeHistory.record(store, "videos", 2, SwipeDecision.DELETE, 0)
        assertEquals(1L, SwipeHistory.undo(store, "all")!!.mediaId)
        assertNull(SwipeHistory.undo(store, "all"))
        assertEquals(mapOf(2L to "videos"), store.staged)
    }

    @Test fun undoSkipsItemsThatLeftTheIndex() = runTest {
        val store = FakeStore()
        SwipeHistory.record(store, "all", 1, SwipeDecision.KEEP, 0)
        SwipeHistory.record(store, "all", 2, SwipeDecision.DELETE, 0)
        SwipeHistory.record(store, "all", 3, SwipeDecision.LATER, 0)
        store.indexed -= setOf(2L, 3L) // e.g. deleted in another app
        val undone = SwipeHistory.undo(store, "all")
        assertEquals(1L, undone!!.mediaId)
        assertTrue(store.actions.isEmpty())
        assertTrue(store.staged.isEmpty())
        assertTrue(store.kept.isEmpty())
    }

    @Test fun changingAnEarlierDecisionReplacesIt() = runTest {
        val store = FakeStore()
        SwipeHistory.record(store, "all", 1, SwipeDecision.KEEP, 0)
        // Kept items normally never reappear, but after a reset the user may delete it in another deck.
        SwipeHistory.record(store, "folder:1", 1, SwipeDecision.DELETE, 0)
        assertTrue(store.kept.isEmpty())
        assertEquals(mapOf(1L to "folder:1"), store.staged)
    }
}
