package app.slidetodelete.data.categories

/**
 * The confidence slider of a category result: 0 = "fewer, surer" (only the most confident photos), 1 = "more, less
 * sure" (down to the lowest stored score). Linear between the category's minimum and [MAX_THRESHOLD].
 */
object CategoryThreshold {
    const val MAX_THRESHOLD = 0.95f

    /** Score a photo needs at slider position [position] (0..1). */
    fun threshold(category: PhotoCategory, position: Float): Float {
        val p = position.coerceIn(0f, 1f)
        return MAX_THRESHOLD - p * (MAX_THRESHOLD - category.minThreshold)
    }

    /** Slider position of the category's default threshold. */
    fun defaultPosition(category: PhotoCategory): Float =
        ((MAX_THRESHOLD - category.defaultThreshold) / (MAX_THRESHOLD - category.minThreshold)).coerceIn(0f, 1f)
}

/**
 * Keys of category results. Smart-set and deck keys share the `smart:` prefix, so anything staged from them is counted
 * as smart cleanup in stats (`FreedSource.fromDeckKey`).
 */
object CategoryKeys {
    /** Starts with the smart-cleanup prefix ("smart:", `SmartCleanupRepository.SOURCE_PREFIX`); checked by a test. */
    const val PREFIX = "smart:category:"

    /** Id-set of what a category result view shows ("Open in Browse", "Swipe these"). */
    fun setKey(category: PhotoCategory) = PREFIX + category.key

    /** Key of the category's swipe deck (`DeckId.Category`); also what its swipes are attributed to. */
    fun deckKey(category: PhotoCategory) = PREFIX + category.key

    /** deck_key written on items staged or kept from a category result view. */
    fun sourceKey(category: PhotoCategory) = PREFIX + category.key

    /** The category of a set or source key, or null. */
    fun categoryOf(key: String): PhotoCategory? =
        if (key.startsWith(PREFIX)) PhotoCategory.fromKey(key.removePrefix(PREFIX)) else null
}

/** Which category decks the deck picker offers. */
object CategoryDecks {
    /**
     * Enabled categories, in shown order, for which analysis has stored at least one photo ([counts]: stored photos per
     * category key under the current version, at any score). The deck itself then applies the default confidence.
     */
    fun available(counts: Map<String, Int>, enabled: Collection<PhotoCategory> = CategoryRegistry.shown): List<PhotoCategory> =
        enabled.filter { (counts[it.key] ?: 0) > 0 }
}
