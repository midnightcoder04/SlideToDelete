package app.slidetodelete.data.swipe

import app.slidetodelete.data.move.AlbumTarget
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeHistoryTest {

    /** In-memory stand-in for the Room tables; behaves like a fresh process when [reload]ed. */
    private class FakeStore(val indexed: MutableSet<Long> = (1L..100L).toMutableSet()) : DecisionStore {
        val actions = mutableListOf<SwipeRecord>()
        val staged = mutableMapOf<Long, String>()
        val kept = mutableMapOf<Long, String>()
        val favorites = mutableSetOf<Long>()
        val moves = mutableMapOf<Long, AlbumTarget>()
        val pile = mutableSetOf<Long>()

        /** Compression jobs by media id: true while queued, false once started (or finished). */
        val shrinks = mutableMapOf<Long, Boolean>()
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
        override suspend fun queueFavorite(mediaId: Long, deckKey: String, atMillis: Long) { favorites += mediaId }
        override suspend fun dropFavorite(mediaId: Long) { favorites -= mediaId }
        override suspend fun queueAlbumMove(mediaId: Long, deckKey: String, target: AlbumTarget, atMillis: Long) { moves[mediaId] = target }
        override suspend fun dropAlbumMove(mediaId: Long) { moves.remove(mediaId) }
        override suspend fun queueShrink(mediaId: Long, atMillis: Long): Boolean {
            if (mediaId in shrinks) return false // already queued, running or shrunk
            shrinks[mediaId] = true
            return true
        }
        override suspend fun addToPile(mediaId: Long) { pile += mediaId }
        override suspend fun removeFromPile(mediaId: Long) { pile -= mediaId }
        override suspend fun isSkippedAnywhere(mediaId: Long) = actions.any { it.mediaId == mediaId && it.decision == SwipeDecision.LATER }
        override suspend fun dropShrink(mediaId: Long): Boolean = if (shrinks[mediaId] == true) {
            shrinks.remove(mediaId)
            true
        } else {
            false
        }

        /** Copies persisted state only, as if the process had died and restarted. */
        fun reload() = FakeStore(indexed).also { copy ->
            copy.actions += actions
            copy.staged += staged
            copy.kept += kept
            copy.favorites += favorites
            copy.moves += moves
            copy.shrinks += shrinks
            copy.pile += pile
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

    @Test fun laterPutsAnItemOnThePileUntilEveryDeckUndidIt() = runTest {
        val store = FakeStore()
        SwipeHistory.record(store, "all", 3, SwipeDecision.LATER, 0)
        SwipeHistory.record(store, "videos", 3, SwipeDecision.LATER, 1)
        assertEquals(setOf(3L), store.pile)
        SwipeHistory.undo(store, "all")
        assertEquals(setOf(3L), store.pile)
        SwipeHistory.undo(store, "videos")
        assertTrue(store.pile.isEmpty())
    }

    @Test fun undoInThePileKeepsTheItemOnIt() = runTest {
        val store = FakeStore()
        val pile = DeckId.Later.key
        SwipeHistory.record(store, "all", 3, SwipeDecision.LATER, 0)
        store.actions.clear() // "Start over" in the first deck
        SwipeHistory.record(store, pile, 3, SwipeDecision.LATER, 1)
        SwipeHistory.undo(store, pile)
        assertEquals(setOf(3L), store.pile)
        SwipeHistory.record(store, pile, 3, SwipeDecision.KEEP, 2)
        store.pile.clear() // the pile was opened again: what was decided left it
        SwipeHistory.undo(store, pile)
        assertEquals(setOf(3L), store.pile)
        assertTrue(store.kept.isEmpty())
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

    // --- Configurable swipe actions --------------------------------------------------------------

    private val holidays = AlbumTarget("Pictures/Holidays/", "Holidays")

    @Test fun favoriteKeepsAndQueuesAndUndoRemovesBoth() = runTest {
        val store = FakeStore()
        assertEquals(SwipeDecision.FAVORITE, SwipeHistory.record(store, "all", 1, SwipeDecision.FAVORITE, 0))
        assertEquals(mapOf(1L to "all"), store.kept)
        assertEquals(setOf(1L), store.favorites)
        val undone = SwipeHistory.undo(store, "all")!!
        assertEquals(SwipeDecision.FAVORITE, undone.decision)
        assertFalse(undone.effectKept)
        assertTrue(store.kept.isEmpty() && store.favorites.isEmpty() && store.actions.isEmpty())
    }

    @Test fun moveKeepsAndQueuesTheAlbumAndUndoRemovesBoth() = runTest {
        val store = FakeStore()
        SwipeHistory.record(store, "all", 4, SwipeDecision.MOVE, 0, album = holidays)
        assertEquals(mapOf(4L to holidays), store.moves)
        assertEquals(mapOf(4L to "all"), store.kept)
        assertEquals(4L, SwipeHistory.undo(store, "all")!!.mediaId)
        assertTrue(store.moves.isEmpty() && store.kept.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun moveWithoutAlbumIsRefused() = runTest {
        SwipeHistory.record(FakeStore(), "all", 4, SwipeDecision.MOVE, 0)
    }

    @Test fun shrinkKeepsAndQueuesAndUndoCancelsTheQueuedJob() = runTest {
        val store = FakeStore()
        assertEquals(SwipeDecision.SHRINK, SwipeHistory.record(store, "all", 2, SwipeDecision.SHRINK, 0))
        assertEquals(mapOf(2L to true), store.shrinks)
        val undone = SwipeHistory.undo(store, "all")!!
        assertFalse(undone.effectKept)
        assertTrue(store.shrinks.isEmpty() && store.kept.isEmpty())
    }

    @Test fun undoOfAStartedShrinkBringsTheCardBackAndSaysSo() = runTest {
        val store = FakeStore()
        SwipeHistory.record(store, "all", 2, SwipeDecision.SHRINK, 0)
        store.shrinks[2] = false // the worker picked it up
        val undone = SwipeHistory.undo(store, "all")!!
        assertTrue(undone.effectKept)
        assertTrue(store.kept.isEmpty())
        assertEquals(mapOf(2L to false), store.shrinks)
    }

    @Test fun shrinkOfAnAlreadyQueuedItemIsAPlainKeepWhoseUndoLeavesTheJob() = runTest {
        val store = FakeStore()
        store.shrinks[3] = true // queued earlier from the Compress screen
        assertEquals(SwipeDecision.KEEP, SwipeHistory.record(store, "all", 3, SwipeDecision.SHRINK, 0))
        assertEquals(SwipeDecision.KEEP, store.actions.single().decision)
        SwipeHistory.undo(store, "all")
        assertEquals(mapOf(3L to true), store.shrinks)
        assertTrue(store.kept.isEmpty())
    }

    @Test fun mixedNewActionsUndoInReverseOrderAndSurviveProcessDeath() = runTest {
        val before = FakeStore()
        SwipeHistory.record(before, "all", 1, SwipeDecision.FAVORITE, 0)
        SwipeHistory.record(before, "all", 2, SwipeDecision.MOVE, 0, album = holidays)
        SwipeHistory.record(before, "all", 3, SwipeDecision.SHRINK, 0)
        SwipeHistory.record(before, "all", 4, SwipeDecision.DELETE, 0)
        val after = before.reload()
        val order = mutableListOf<Long>()
        while (true) order += SwipeHistory.undo(after, "all")?.mediaId ?: break
        assertEquals(listOf(4L, 3L, 2L, 1L), order)
        assertTrue(after.favorites.isEmpty() && after.moves.isEmpty() && after.shrinks.isEmpty())
        assertTrue(after.staged.isEmpty() && after.kept.isEmpty())
    }

    @Test fun favoriteOfAnItemThatLeftTheIndexIsDroppedSilentlyOnUndo() = runTest {
        val store = FakeStore()
        SwipeHistory.record(store, "all", 1, SwipeDecision.KEEP, 0)
        SwipeHistory.record(store, "all", 2, SwipeDecision.FAVORITE, 0)
        store.indexed -= 2L
        assertEquals(1L, SwipeHistory.undo(store, "all")!!.mediaId)
        assertTrue(store.favorites.isEmpty())
    }
}
