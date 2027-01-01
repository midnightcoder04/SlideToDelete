package app.slidetodelete.feature.swipe

import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeDirection

/**
 * Where the user is in a deck while swiping sideways to browse: the deck's undecided items in deck order and the one on
 * screen. Passing an item decides nothing, so unlike the normal queue the place has to be remembered.
 */
data class BrowseCursor(val ids: List<Long>, val index: Int) {

    val current: Long? get() = ids.getOrNull(index)
    val hasNext: Boolean get() = index < ids.lastIndex
    val hasPrevious: Boolean get() = index > 0 && ids.isNotEmpty()

    /** One further; unchanged on the last item. */
    fun next(): BrowseCursor = if (hasNext) copy(index = index + 1) else this

    /** One back; unchanged on the first item. */
    fun previous(): BrowseCursor = if (hasPrevious) copy(index = index - 1) else this

    /** Without [id]. If it was on screen the next item takes its place, or the one before it at the end. */
    fun without(id: Long): BrowseCursor = if (id in ids) withIds(ids - id) else this

    /** On [id], or null when the deck does not have it. */
    fun at(id: Long): BrowseCursor? = ids.indexOf(id).takeIf { it >= 0 }?.let { copy(index = it) }

    /**
     * The same place after the deck changed to [new]: still on the current item, or if that is gone on the nearest one
     * left, looking forward first.
     */
    fun withIds(new: List<Long>): BrowseCursor {
        val left = new.toHashSet()
        val stay = ids.drop(index).firstOrNull { it in left } ?: ids.take(index).lastOrNull { it in left }
        return BrowseCursor(new, stay?.let(new::indexOf) ?: 0)
    }

    /** The ids to have loaded: the current one and some on both sides. */
    fun window(before: Int, after: Int): List<Long> =
        if (ids.isEmpty()) emptyList() else ids.subList((index - before).coerceAtLeast(0), (index + after + 1).coerceAtMost(ids.size))

    companion object {
        /** Back at [place]: on its item, or if that is gone at the same position. A deck without a place starts at the top. */
        fun restore(ids: List<Long>, place: BrowsePlace?): BrowseCursor {
            if (place == null || ids.isEmpty()) return BrowseCursor(ids, 0)
            val index = ids.indexOf(place.mediaId).takeIf { it >= 0 } ?: place.index.coerceIn(0, ids.lastIndex)
            return BrowseCursor(ids, index)
        }
    }
}

/** Where the user stopped browsing a deck. */
data class BrowsePlace(val mediaId: Long, val index: Int)

/** The places of the most recently browsed decks as one preference value, newest first. */
object BrowsePlaces {
    const val MAX_DECKS = 50

    fun place(stored: String?, deckKey: String): BrowsePlace? = decode(stored).firstOrNull { it.first == deckKey }?.second

    fun with(stored: String?, deckKey: String, place: BrowsePlace): String =
        (listOf(deckKey to place) + decode(stored).filter { it.first != deckKey })
            .take(MAX_DECKS)
            .joinToString("\n") { (key, p) -> "${p.mediaId} ${p.index} $key" }

    private fun decode(stored: String?): List<Pair<String, BrowsePlace>> = stored.orEmpty().lines().mapNotNull { line ->
        // The key comes last, so it may contain anything but a line break.
        val parts = line.split(' ', limit = 3)
        val id = parts[0].toLongOrNull() ?: return@mapNotNull null
        val index = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
        parts.getOrNull(2)?.let { it to BrowsePlace(id, index) }
    }
}

/** What the vertical swipes do while sideways swipes browse. The user's own directions stay stored untouched. */
val BROWSE_ACTIONS: SwipeActionMap = SwipeActionMap.of(SwipeDirection.UP to SwipeAction.DELETE, SwipeDirection.DOWN to SwipeAction.SHARE)
