package app.slidetodelete.data.swipe

/** One persisted swipe, as needed for undo. */
data class SwipeRecord(val id: Long, val deckKey: String, val mediaId: Long, val decision: SwipeDecision)

/**
 * Storage the swipe history runs against. The app implements it over Room inside a transaction; tests use
 * an in-memory fake. Every operation touches decision tables only, never files.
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
}

/**
 * The session undo stack. Each deck's session history is an append-only list of actions; undo pops the
 * newest and reverts its decision. Because the history lives in the store (Room), undo is unlimited and
 * survives process death.
 */
object SwipeHistory {

    /** Applies [decision] to [mediaId] and pushes it onto [deckKey]'s history. */
    suspend fun record(store: DecisionStore, deckKey: String, mediaId: Long, decision: SwipeDecision, nowMillis: Long) {
        when (decision) {
            SwipeDecision.DELETE -> {
                store.unkeep(mediaId)
                store.stage(mediaId, deckKey, nowMillis)
            }
            SwipeDecision.KEEP -> {
                store.unstage(mediaId)
                store.keep(mediaId, deckKey, nowMillis)
            }
            // Skips are only remembered through the history row itself.
            SwipeDecision.LATER -> Unit
        }
        store.appendAction(deckKey, mediaId, decision, nowMillis)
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
            when (last.decision) {
                SwipeDecision.DELETE -> store.unstage(last.mediaId)
                SwipeDecision.KEEP -> store.unkeep(last.mediaId)
                SwipeDecision.LATER -> Unit
            }
            if (store.isIndexed(last.mediaId)) return last
        }
    }
}
