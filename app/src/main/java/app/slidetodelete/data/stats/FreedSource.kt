package app.slidetodelete.data.stats

import app.slidetodelete.data.smart.SmartCleanupRepository

/**
 * How space was freed. Persisted by name in `freed_event.source`: never rename a constant.
 *
 * Media commits are attributed from the `deck_key` of the staged row that put the item in Review (swipe decks,
 * `browse`, `smart:*`, `map`). Non-media files committed from Review count as [FILES] whatever screen staged them;
 * compression savings count as [COMPRESSION].
 */
enum class FreedSource {
    SWIPE,
    BROWSER,
    SMART_CLEANUP,
    STORAGE_MAP,
    COMPRESSION,
    FILES,
    ;

    companion object {
        /** Source tag the browser writes on staged rows (BrowseRepository.SOURCE_KEY). */
        const val BROWSE_KEY = "browse"

        /** Source tag the storage map writes on staged rows (StorageMapRepository.SOURCE_KEY). */
        const val MAP_KEY = "map"

        /** Attribution of a staged media row by its `deck_key`. Anything else is a swipe deck key. */
        fun fromDeckKey(deckKey: String?): FreedSource = when {
            deckKey == null -> SWIPE
            deckKey == BROWSE_KEY -> BROWSER
            deckKey == MAP_KEY -> STORAGE_MAP
            deckKey.startsWith(SmartCleanupRepository.SOURCE_PREFIX) -> SMART_CLEANUP
            else -> SWIPE
        }
    }
}
