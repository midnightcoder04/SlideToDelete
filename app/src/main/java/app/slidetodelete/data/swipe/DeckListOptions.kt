package app.slidetodelete.data.swipe

/** Order of the folder and month decks on the Swipe tab. Stored by [key]; never change one. */
enum class DeckSort(val key: String) {
    /** Folders by size, months newest first. */
    DEFAULT("default"),
    DATE("date"),
    NAME("name"),
    SIZE("size"),
    LEFT("left");

    companion object {
        fun fromKey(key: String?): DeckSort = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** [pinned] are `DeckId.key`s, in the order they are shown. */
data class DeckListOptions(val sort: DeckSort = DeckSort.DEFAULT, val hideFinished: Boolean = false, val pinned: List<String> = emptyList())
