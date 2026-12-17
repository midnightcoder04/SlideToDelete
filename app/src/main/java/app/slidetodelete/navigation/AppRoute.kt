package app.slidetodelete.navigation

import kotlinx.serialization.Serializable

/**
 * Type-safe Navigation Compose routes. Routes of later phases are wired to a "coming soon" placeholder
 * until their feature screens land.
 */
sealed interface AppRoute {
    @Serializable data object Onboarding : AppRoute
    @Serializable data object Home : AppRoute

    // Phase 2
    /** Deck picker. */
    @Serializable data object Swipe : AppRoute

    /** Swipe through one deck; [deckKey] is a `DeckId.key`. */
    @Serializable data class SwipeDeck(val deckKey: String) : AppRoute

    /** Review and commit everything staged. */
    @Serializable data object Review : AppRoute
    @Serializable data object Trash : AppRoute
    @Serializable data object Settings : AppRoute

    // Phase 3
    /**
     * Filterable grid of the library, optionally opened pre-filtered to one folder ([bucketId]) or to a stored
     * smart-cleanup result ([smartSet], a `smart_set_member.set_key`).
     */
    @Serializable data class Browse(val bucketId: Long? = null, val smartSet: String? = null) : AppRoute

    /** Every folder by total size; opening one goes to [Browse] filtered to it. */
    @Serializable data object Folders : AppRoute

    // Phase 4
    /** The cleanup hub: one card per smart cleanup. */
    @Serializable data object SmartCleanup : AppRoute

    /** Result view of one media card; [card] is a `SmartCard.key`. */
    @Serializable data class SmartResult(val card: String) : AppRoute

    /** Result view of a non-media card (downloads, empty folders); [card] is a `SmartCard.key`. */
    @Serializable data class SmartFiles(val card: String) : AppRoute

    // Phase 5
    @Serializable data object Compress : AppRoute
    @Serializable data object UnusedApps : AppRoute
    @Serializable data object StorageMap : AppRoute
}
