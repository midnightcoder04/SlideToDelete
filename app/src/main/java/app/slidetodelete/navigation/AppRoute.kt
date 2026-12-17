package app.slidetodelete.navigation

import kotlinx.serialization.Serializable

/**
 * Type-safe Navigation Compose routes. Phase 1 implements [Onboarding] and [Home]; the rest are wired to
 * a "coming soon" placeholder and get replaced by their feature screens in later phases.
 */
sealed interface AppRoute {
    @Serializable data object Onboarding : AppRoute
    @Serializable data object Home : AppRoute

    // Phase 2
    @Serializable data object Swipe : AppRoute
    @Serializable data object Trash : AppRoute
    @Serializable data object Settings : AppRoute

    // Phase 3
    @Serializable data object Browse : AppRoute

    // Phase 4
    @Serializable data object SmartCleanup : AppRoute

    // Phase 5
    @Serializable data object Compress : AppRoute
    @Serializable data object UnusedApps : AppRoute
    @Serializable data object StorageMap : AppRoute
}
