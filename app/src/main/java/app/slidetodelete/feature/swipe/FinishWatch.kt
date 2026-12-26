package app.slidetodelete.feature.swipe

/**
 * Spots the moment a deck is finished by a swipe made on this screen, once per session: opening a deck that is already
 * finished, or swiping the last card again after an undo, is no occasion to celebrate.
 */
internal class FinishWatch {
    private var swiped = false
    private var finished = false

    fun onSwipe() {
        swiped = true
    }

    /** Cards came back (skipped or kept items, or a new round): finishing them counts again. */
    fun onNewSession() {
        swiped = false
        finished = false
    }

    /** True for the first [state] in which the deck has run out. */
    fun justFinished(state: SwipeUiState): Boolean {
        // The stats follow the card a moment later; waiting for them means the queue is really empty, not just behind.
        val empty = !state.loading && !state.invalidDeck && state.cards.isEmpty() && state.stats.remainingCount == 0
        if (finished || !swiped || !empty) return false
        finished = true
        return true
    }
}
