package app.slidetodelete.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.slidetodelete.R
import app.slidetodelete.feature.apps.AppsRoute
import app.slidetodelete.feature.audio.AudioRoute
import app.slidetodelete.feature.browse.BrowseRoute
import app.slidetodelete.feature.browse.FoldersRoute
import app.slidetodelete.feature.compress.CompressRoute
import app.slidetodelete.feature.dupfiles.DuplicateFilesRoute
import app.slidetodelete.feature.move.MovesRoute
import app.slidetodelete.feature.trim.TrimRoute
import app.slidetodelete.feature.home.HomeRoute
import app.slidetodelete.feature.home.IntroRoute
import app.slidetodelete.feature.home.OnboardingRoute
import app.slidetodelete.feature.map.StorageMapRoute
import app.slidetodelete.feature.quickwin.QuickWinRoute
import app.slidetodelete.feature.settings.LicensesRoute
import app.slidetodelete.feature.settings.PrivacyPolicyRoute
import app.slidetodelete.feature.settings.SettingsPage
import app.slidetodelete.feature.settings.SettingsPageRoute
import app.slidetodelete.feature.settings.SettingsRoute
import app.slidetodelete.feature.smart.FilesCleanupRoute
import app.slidetodelete.feature.smart.SmartHubRoute
import app.slidetodelete.feature.smart.SmartResultRoute
import app.slidetodelete.feature.stats.StatsRoute
import app.slidetodelete.feature.swipe.DeckPickerRoute
import app.slidetodelete.feature.swipe.ReviewRoute
import app.slidetodelete.feature.swipe.SwipeRoute
import app.slidetodelete.feature.tools.ToolsRoute
import app.slidetodelete.feature.trash.TrashRoute
import app.slidetodelete.flavor.FlavorUi

@Composable
fun AppNavHost(
    startDestination: AppRoute,
    pendingRoute: AppRoute? = null,
    onPendingRouteHandled: () -> Unit = {},
    navController: NavHostController = rememberNavController(),
    chromeViewModel: ChromeViewModel = hiltViewModel(),
) {
    val staged by chromeViewModel.staged.collectAsStateWithLifecycle()
    AppNavigationFrame(
        navController = navController,
        staged = staged,
        onReview = { navController.navigate(AppRoute.Review) { launchSingleTop = true } },
    ) {
        AppNavGraph(navController, startDestination)
    }
    // Runs after the graph is set: a screen requested from outside (a notification or the widget), opened once.
    LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) {
            val tab = TopLevelTab.of(pendingRoute)
            if (tab != null) {
                navController.navigateToTab(tab)
            } else {
                navController.navigate(pendingRoute) {
                    // A deck replaces an open one: single-top would keep showing the old deck under the new key.
                    if (pendingRoute is AppRoute.SwipeDeck) popUpTo<AppRoute.SwipeDeck> { inclusive = true } else launchSingleTop = true
                }
            }
            onPendingRouteHandled()
        }
    }
}

@Composable
private fun AppNavGraph(navController: NavHostController, startDestination: AppRoute) {
    // Screens hand over typed routes (AppRoute, or a flavor route); a tab root switches tabs instead of stacking.
    val navigate: (Any) -> Unit = { route ->
        val tab = (route as? AppRoute)?.let(TopLevelTab::of)
        if (tab != null) navController.navigateToTab(tab) else navController.navigate(route)
    }
    val back: () -> Unit = { navController.popBackStack() }
    NavHost(
        navController = navController,
        startDestination = startDestination,
        // A screen slides in from the side and Back slides it off again; tabs fade. The back gesture has transitions of its
        // own (the library's default shrinks the window), scrubbed by the finger and finished when it lifts.
        enterTransition = { if (isTabSwitch()) fadeThroughIn() else slideIn(forward = true) },
        exitTransition = { if (isTabSwitch()) fadeThroughOut() else slideOut(forward = true) },
        popEnterTransition = { if (isTabSwitch()) fadeThroughIn() else slideIn(forward = false) },
        popExitTransition = { if (isTabSwitch()) fadeThroughOut() else slideOut(forward = false) },
        predictivePopEnterTransition = { if (isTabSwitch()) fadeIn(gesture()) else slideInHorizontally(gesture()) { w -> -w / PARALLAX } },
        predictivePopExitTransition = { if (isTabSwitch()) fadeOut(gesture()) else slideOutHorizontally(gesture()) { w -> w } },
    ) {
        composable<AppRoute.Onboarding> {
            OnboardingRoute(
                onAccessGranted = {
                    navController.navigate(AppRoute.Home) {
                        popUpTo<AppRoute.Onboarding> { inclusive = true }
                    }
                },
            )
        }
        composable<AppRoute.Home> {
            TopLevelContent { HomeRoute(onNavigate = navigate) }
        }
        composable<AppRoute.Swipe> {
            TopLevelContent {
                DeckPickerRoute(
                    onOpenDeck = { deck -> navController.navigate(AppRoute.SwipeDeck(deck.key)) },
                    onBrowseDeck = { deck -> navController.navigate(AppRoute.Browse(deckKey = deck.key)) },
                )
            }
        }
        composable<AppRoute.Tools> {
            TopLevelContent { ToolsRoute(onNavigate = navigate) }
        }
        composable<AppRoute.Browse> { entry ->
            val route = entry.toRoute<AppRoute.Browse>()
            val isTab = TopLevelTab.of(route) != null
            val browse = @Composable {
                BrowseRoute(
                    onBack = if (isTab) null else back,
                    onOpenDeck = { deck -> navController.navigate(AppRoute.SwipeDeck(deck.key)) },
                    onReview = { navController.navigate(AppRoute.Review) },
                    onFolders = { navController.navigate(AppRoute.Folders) },
                    onCompress = { set -> navController.navigate(AppRoute.Compress(selectionSet = set)) },
                    onMove = { skipped -> navController.navigate(AppRoute.Moves(skipped)) },
                    onTrim = { id -> navController.navigate(AppRoute.Trim(id)) },
                )
            }
            if (isTab) TopLevelContent(browse) else browse()
        }

        composable<AppRoute.SwipeDeck> {
            SwipeRoute(
                onBack = back,
                onReview = { navController.navigate(AppRoute.Review) },
                onTrim = { id -> navController.navigate(AppRoute.Trim(id)) },
                // The next deck replaces the finished one, so Back returns to where that was opened.
                onOpenDeck = { deck -> navController.navigate(AppRoute.SwipeDeck(deck.key)) { popUpTo<AppRoute.SwipeDeck> { inclusive = true } } },
            )
        }
        composable<AppRoute.Review> {
            ReviewRoute(
                onBack = back,
                // Replace Review with Trash so Back from Trash returns to where Review was opened.
                onOpenTrash = { navController.navigate(AppRoute.Trash()) { popUpTo<AppRoute.Review> { inclusive = true } } },
                onMove = { skipped -> navController.navigate(AppRoute.Moves(skipped)) { popUpTo<AppRoute.Review> { inclusive = true } } },
            )
        }
        composable<AppRoute.Folders> {
            FoldersRoute(
                onBack = back,
                onOpenFolder = { bucketId -> navController.navigate(AppRoute.Browse(bucketId)) },
            )
        }
        composable<AppRoute.Trash> { TrashRoute(onBack = back) }
        composable<AppRoute.Settings> { SettingsRoute(onBack = back, onNavigate = navigate) }
        composable<AppRoute.SettingsPage> { entry ->
            val page = SettingsPage.fromKey(entry.toRoute<AppRoute.SettingsPage>().page)
            if (page != null) SettingsPageRoute(page, onBack = back, onNavigate = navigate) else SettingsRoute(onBack = back, onNavigate = navigate)
        }
        composable<AppRoute.SmartCleanup> { SmartHubRoute(onBack = back, onNavigate = navigate) }
        composable<AppRoute.SmartResult> { SmartResultRoute(onBack = back, onNavigate = navigate) }
        composable<AppRoute.SmartFiles> { FilesCleanupRoute(onBack = back, onNavigate = navigate) }
        with(FlavorUi) { flavorDestinations(navController) }

        composable<AppRoute.Compress> { CompressRoute(onBack = back) }
        composable<AppRoute.Trim> { TrimRoute(onBack = back, onNavigate = navigate) }
        composable<AppRoute.UnusedApps> { AppsRoute(onBack = back) }
        composable<AppRoute.Stats> { StatsRoute(onBack = back) }
        composable<AppRoute.Licenses> { LicensesRoute(onBack = back) }
        composable<AppRoute.PrivacyPolicy> { PrivacyPolicyRoute(onBack = back) }
        composable<AppRoute.Intro> {
            IntroRoute(onDone = back, doneLabel = R.string.intro_done)
        }
        composable<AppRoute.StorageMap> { StorageMapRoute(onBack = back, onNavigate = navigate) }
        composable<AppRoute.Audio> { AudioRoute(onBack = back, onNavigate = navigate) }
        composable<AppRoute.Moves> { MovesRoute(onBack = back) }
        composable<AppRoute.DuplicateFiles> { DuplicateFilesRoute(onBack = back, onNavigate = navigate) }
        composable<AppRoute.QuickWin> {
            // Review is pushed on top, so its "Done" (and Back) returns here for the result.
            QuickWinRoute(onClose = back, onReview = { navController.navigate(AppRoute.Review) { launchSingleTop = true } })
        }
    }
}

private const val NAV_MILLIS = 350

/** The screen below moves one part in this many of the width. */
private const val PARALLAX = 4
private const val FADE_THROUGH_MILLIS = 210
private const val FADE_THROUGH_OUT_MILLIS = 90
private val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch(): Boolean =
    initialState.topLevelTab() != null && targetState.topLevelTab() != null

/** The screen on top crosses the whole width; the one below moves a part of it, without fading, so nothing blinks. */
private fun slideIn(forward: Boolean): EnterTransition =
    slideInHorizontally(tween(NAV_MILLIS, easing = EmphasizedDecelerate)) { w -> if (forward) w else -w / PARALLAX }

private fun slideOut(forward: Boolean): ExitTransition =
    slideOutHorizontally(tween(NAV_MILLIS, easing = EmphasizedDecelerate)) { w -> if (forward) -w / PARALLAX else w }

/** Linear, so the screen stays with the finger. */
private fun <T> gesture(): FiniteAnimationSpec<T> = tween(NAV_MILLIS, easing = LinearEasing)

private fun fadeThroughIn(): EnterTransition =
    fadeIn(tween(FADE_THROUGH_MILLIS, delayMillis = FADE_THROUGH_OUT_MILLIS)) +
        scaleIn(tween(FADE_THROUGH_MILLIS, delayMillis = FADE_THROUGH_OUT_MILLIS), initialScale = 0.94f)

private fun fadeThroughOut(): ExitTransition = fadeOut(tween(FADE_THROUGH_OUT_MILLIS))
