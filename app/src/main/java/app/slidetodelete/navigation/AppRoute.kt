package app.slidetodelete.navigation

import kotlinx.serialization.Serializable

/**
 * Type-safe Navigation Compose routes. [Home], [Swipe], [Browse] (without arguments) and [Tools] are the roots
 * of the four bottom-bar tabs (see TopLevelTab); everything else is pushed on top of a tab.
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

    /** What was deleted and can still be restored. [askToEmpty] opens it with the question whether to empty it. */
    @Serializable data class Trash(val askToEmpty: Boolean = false) : AppRoute
    @Serializable data object Settings : AppRoute

    /** One page behind a row of [Settings]; [page] is a `SettingsPage.key`. */
    @Serializable data class SettingsPage(val page: String) : AppRoute

    // Phase 3
    /**
     * Filterable grid of the library, optionally opened pre-filtered to one folder ([bucketId]) or to a stored
     * smart-cleanup result ([smartSet], a `smart_set_member.set_key`) or to a swipe deck ([deckKey], a `DeckId.key`).
     */
    @Serializable data class Browse(val bucketId: Long? = null, val smartSet: String? = null, val deckKey: String? = null) : AppRoute

    /** Every folder by total size; opening one goes to [Browse] filtered to it. */
    @Serializable data object Folders : AppRoute

    // Phase 4
    /** The cleanup hub: one card per smart cleanup. */
    @Serializable data object SmartCleanup : AppRoute

    /** Result view of one media card; [card] is a `SmartCard.key`, [category] a `PhotoCategory.key` for the category card. */
    @Serializable data class SmartResult(val card: String, val category: String? = null, val startAnalysis: Boolean = false) : AppRoute

    /** Result view of a non-media card (downloads, empty folders); [card] is a `SmartCard.key`. */
    @Serializable data class SmartFiles(val card: String) : AppRoute

    // Phase 5
    /**
     * Compression: candidates ranked by estimated savings, the queue and finished results. [selectionSet] is a
     * `smart_set_member` key of items handed over from Browse or a smart cleanup view, shown pre-selected.
     * [autoTrash]: opened from the auto-shrink summary notification (see AutoShrinkPlanner.originalAction).
     */
    @Serializable data class Compress(val selectionSet: String? = null, val autoTrash: Boolean = false) : AppRoute

    /** Trim one video ([mediaId] is the media_item id). */
    @Serializable data class Trim(val mediaId: Long) : AppRoute

    /** Installed apps by size and last use (needs usage access). */
    @Serializable data object UnusedApps : AppRoute

    /** Treemap of storage by folder or type. */
    @Serializable data object StorageMap : AppRoute

    // Phase 6
    /** Lifetime and weekly stats of freed space. */
    @Serializable data object Stats : AppRoute

    /** Open-source licences of the bundled libraries. */
    @Serializable data object Licenses : AppRoute

    /** The full privacy policy, bundled from docs/play/privacy-policy.md. */
    @Serializable data object PrivacyPolicy : AppRoute

    /** The introduction again, opened from Settings (no permission step). */
    @Serializable data object Intro : AppRoute

    // Round 2
    /** The Tools tab: a grid of the cleanup tools (smart cleanup, compression, apps, storage map, ...). */
    @Serializable data object Tools : AppRoute

    /** Audio cleanup (Tools): asks for audio access on open; categories, list with playback, staging. */
    @Serializable data object Audio : AppRoute

    // Phase E
    /**
     * Move instead of delete: destination, the drafted selection to confirm, the queue, and removing phone copies.
     * [protectedSkipped] protected items were left out of the selection that opened it (shown once).
     */
    @Serializable data class Moves(val protectedSkipped: Int = 0) : AppRoute

    /** Duplicate files of any type in granted folders (or all files in the `full` flavor). */
    @Serializable data object DuplicateFiles : AppRoute

    /**
     * The first-run quick win: largest videos and exact duplicates, then Review, then the result with the share card.
     * Offered from Home (see QuickWinRules).
     */
    @Serializable data object QuickWin : AppRoute
}
