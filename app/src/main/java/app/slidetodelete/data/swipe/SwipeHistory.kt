package app.slidetodelete.data.swipe

import app.slidetodelete.data.move.AlbumTarget

/**
 * One persisted swipe, as needed for undo. [effectKept] is set on an undone [SwipeDecision.SHRINK] whose compression
 * job had already started (or finished), so undo could only bring the card back, not stop the shrink.
 */
data class SwipeRecord(
    val id: Long,
    val deckKey: String,
    val mediaId: Long,
    val decision: SwipeDecision,
    val effectKept: Boolean = false,
)

/**
 * Storage the swipe history runs against. The app implements it over Room inside a transaction; tests use
 * an in-memory fake. Every operation touches decision and queue tables only, never files.
 */
interface DecisionStore {
    suspend fun appendAction(deckKey: String, mediaId: Long, decision: SwipeDecision, atMillis: Long)
    suspend fun lastAction(deckKey: String): SwipeRecord?
    suspend fun removeAction(actionId: Long)
    suspend fun stage(mediaId: Long, deckKey: String, atMillis: Long)
    suspend fun unstage(mediaId: Long)
    suspend fun keep(mediaId: Long, deckKey: String, atMillis: Long)
    suspend fun unkeep(mediaId: Long)
    suspend fun isIndexed(mediaId: Long): Boolean

    /** Queues a favourite for the batched system request; the app treats the item as a favourite from now on. */
    suspend fun queueFavorite(mediaId: Long, deckKey: String, atMillis: Long)

    /** Forgets a queued (or declined) favourite. */
    suspend fun dropFavorite(mediaId: Long)

    suspend fun queueAlbumMove(mediaId: Long, deckKey: String, target: AlbumTarget, atMillis: Long)
    suspend fun dropAlbumMove(mediaId: Long)

    /** Queues a compression job; false when the item cannot be queued (already queued, shrunk, or not a photo/video). */
    suspend fun queueShrink(mediaId: Long, atMillis: Long): Boolean

    /** Puts an item on the "Decide later" pile ([DeckId.Later]); nothing changes when it is on it already. */
    suspend fun addToPile(mediaId: Long)
    suspend fun removeFromPile(mediaId: Long)

    /** Whether the history of any deck still says "later" for this item. */
    suspend fun isSkippedAnywhere(mediaId: Long): Boolean

    /** Removes the job [queueShrink] added if it has not started; false when it already started or finished. */
    suspend fun dropShrink(mediaId: Long): Boolean
}

/**
 * The session undo stack. Each deck's session history is an append-only list of actions; undo pops the
 * newest and reverts its decision. Because the history lives in the store (Room), undo is unlimited and
 * survives process death.
 *
 * FAVORITE, MOVE and SHRINK keep the item (it leaves every deck like a keep) and queue their effect; undo un-keeps it
 * and takes the effect back out of its queue. Once a queued favourite or album move has been applied to the system,
 * its history row is dropped (like a committed delete), so undo never has to reverse a system change.
 */
object SwipeHistory {

    /**
     * Applies [decision] to [mediaId] and pushes it onto [deckKey]'s history. [album] is required for
     * [SwipeDecision.MOVE]. Returns the decision actually recorded: a SHRINK whose item cannot be queued is recorded
     * as a plain KEEP (so its undo never touches a job another screen queued).
     */
    suspend fun record(
        store: DecisionStore,
        deckKey: String,
        mediaId: Long,
        decision: SwipeDecision,
        nowMillis: Long,
        album: AlbumTarget? = null,
    ): SwipeDecision {
        require(decision != SwipeDecision.MOVE || album != null) { "MOVE needs an album" }
        val recorded = when (decision) {
            SwipeDecision.DELETE -> {
                store.unkeep(mediaId)
                store.stage(mediaId, deckKey, nowMillis)
                decision
            }
            SwipeDecision.KEEP -> {
                keep(store, deckKey, mediaId, nowMillis)
                decision
            }
            // The history row keeps it out of this deck, the pile makes it easy to find again.
            SwipeDecision.LATER -> {
                store.addToPile(mediaId)
                decision
            }
            SwipeDecision.FAVORITE -> {
                keep(store, deckKey, mediaId, nowMillis)
                store.queueFavorite(mediaId, deckKey, nowMillis)
                decision
            }
            SwipeDecision.MOVE -> {
                keep(store, deckKey, mediaId, nowMillis)
                store.queueAlbumMove(mediaId, deckKey, album!!, nowMillis)
                decision
            }
            SwipeDecision.SHRINK -> {
                keep(store, deckKey, mediaId, nowMillis)
                if (store.queueShrink(mediaId, nowMillis)) decision else SwipeDecision.KEEP
            }
        }
        store.appendAction(deckKey, mediaId, recorded, nowMillis)
        return recorded
    }

    private suspend fun keep(store: DecisionStore, deckKey: String, mediaId: Long, nowMillis: Long) {
        store.unstage(mediaId)
        store.keep(mediaId, deckKey, nowMillis)
    }

    /**
     * Pops and reverts the newest action of [deckKey]'s session. Actions whose item has since left the
     * index (deleted elsewhere, committed, or no longer visible) are reverted and dropped silently so undo
     * always brings back a card the user can see. Returns the undone action, or null when the history is empty.
     */
    suspend fun undo(store: DecisionStore, deckKey: String): SwipeRecord? {
        while (true) {
            val last = store.lastAction(deckKey) ?: return null
            store.removeAction(last.id)
            var effectKept = false
            when (last.decision) {
                SwipeDecision.DELETE -> store.unstage(last.mediaId)
                SwipeDecision.KEEP -> store.unkeep(last.mediaId)
                SwipeDecision.LATER -> if (!store.isSkippedAnywhere(last.mediaId)) store.removeFromPile(last.mediaId)
                SwipeDecision.FAVORITE -> {
                    store.unkeep(last.mediaId)
                    store.dropFavorite(last.mediaId)
                }
                SwipeDecision.MOVE -> {
                    store.unkeep(last.mediaId)
                    store.dropAlbumMove(last.mediaId)
                }
                SwipeDecision.SHRINK -> {
                    store.unkeep(last.mediaId)
                    effectKept = !store.dropShrink(last.mediaId)
                }
            }
            // A card of the pile goes back on the pile, whatever was decided about it there.
            if (deckKey == DeckId.Later.key) store.addToPile(last.mediaId)
            if (store.isIndexed(last.mediaId)) return last.copy(effectKept = effectKept)
        }
    }
}
