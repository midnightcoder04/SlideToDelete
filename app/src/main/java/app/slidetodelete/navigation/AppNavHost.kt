package app.slidetodelete.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.slidetodelete.feature.apps.AppsRoute
import app.slidetodelete.feature.browse.BrowseRoute
import app.slidetodelete.feature.map.StorageMapRoute
import app.slidetodelete.feature.compress.CompressRoute
import app.slidetodelete.feature.browse.FoldersRoute
import app.slidetodelete.feature.home.HomeRoute
import app.slidetodelete.feature.home.OnboardingRoute
import app.slidetodelete.feature.home.IntroPager
import app.slidetodelete.feature.settings.LicensesRoute
import app.slidetodelete.feature.stats.StatsRoute
import app.slidetodelete.R
import app.slidetodelete.feature.settings.SettingsRoute
import app.slidetodelete.feature.smart.FilesCleanupRoute
import app.slidetodelete.feature.smart.SmartHubRoute
import app.slidetodelete.feature.smart.SmartResultRoute
import app.slidetodelete.flavor.FlavorUi
import app.slidetodelete.feature.swipe.DeckPickerRoute
import app.slidetodelete.feature.swipe.ReviewRoute
import app.slidetodelete.feature.swipe.SwipeRoute
import app.slidetodelete.feature.trash.TrashRoute

@Composable
fun AppNavHost(
    startDestination: AppRoute,
    pendingRoute: AppRoute? = null,
    onPendingRouteHandled: () -> Unit = {},
    navController: NavHostController = rememberNavController(),
) {
    NavHost(navController = navController, startDestination = startDestination) {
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
            HomeRoute(onNavigate = { route -> navController.navigate(route) })
        }

        composable<AppRoute.Swipe> {
            DeckPickerRoute(
                onBack = { navController.popBackStack() },
                onOpenDeck = { deck -> navController.navigate(AppRoute.SwipeDeck(deck.key)) },
                onReview = { navController.navigate(AppRoute.Review) },
            )
        }
        composable<AppRoute.SwipeDeck> {
            SwipeRoute(
                onBack = { navController.popBackStack() },
                onReview = { navController.navigate(AppRoute.Review) },
            )
        }
        composable<AppRoute.Review> {
            ReviewRoute(
                onBack = { navController.popBackStack() },
                // Replace Review with Trash so Back from Trash returns to where Review was opened.
                onOpenTrash = { navController.navigate(AppRoute.Trash) { popUpTo<AppRoute.Review> { inclusive = true } } },
            )
        }
        composable<AppRoute.Browse> {
            BrowseRoute(
                onBack = { navController.popBackStack() },
                onOpenDeck = { deck -> navController.navigate(AppRoute.SwipeDeck(deck.key)) },
                onReview = { navController.navigate(AppRoute.Review) },
                onFolders = { navController.navigate(AppRoute.Folders) },
                onCompress = { set -> navController.navigate(AppRoute.Compress(selectionSet = set)) },
            )
        }
        composable<AppRoute.Folders> {
            FoldersRoute(
                onBack = { navController.popBackStack() },
                onOpenFolder = { bucketId -> navController.navigate(AppRoute.Browse(bucketId)) },
            )
        }
        composable<AppRoute.Trash> { TrashRoute(onBack = { navController.popBackStack() }) }
        composable<AppRoute.Settings> {
            SettingsRoute(
                onBack = { navController.popBackStack() },
                onNavigate = { route -> navController.navigate(route) },
            )
        }

        composable<AppRoute.SmartCleanup> {
            SmartHubRoute(
                onBack = { navController.popBackStack() },
                onNavigate = { route -> navController.navigate(route) },
            )
        }
        composable<AppRoute.SmartResult> {
            SmartResultRoute(
                onBack = { navController.popBackStack() },
                onNavigate = { route -> navController.navigate(route) },
            )
        }
        composable<AppRoute.SmartFiles> {
            FilesCleanupRoute(
                onBack = { navController.popBackStack() },
                onNavigate = { route -> navController.navigate(route) },
            )
        }
        with(FlavorUi) { flavorDestinations(navController) }

        composable<AppRoute.Compress> { CompressRoute(onBack = { navController.popBackStack() }) }
        composable<AppRoute.UnusedApps> { AppsRoute(onBack = { navController.popBackStack() }) }
        composable<AppRoute.Stats> { StatsRoute(onBack = { navController.popBackStack() }) }
        composable<AppRoute.Licenses> { LicensesRoute(onBack = { navController.popBackStack() }) }
        composable<AppRoute.Intro> {
            IntroPager(onDone = { navController.popBackStack() }, doneLabel = R.string.intro_done)
        }
        composable<AppRoute.StorageMap> {
            StorageMapRoute(
                onBack = { navController.popBackStack() },
                onNavigate = { route -> navController.navigate(route) },
            )
        }
    }
    // Runs after the graph is set: a screen requested from outside (a notification), opened once.
    LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) {
            navController.navigate(pendingRoute) { launchSingleTop = true }
            onPendingRouteHandled()
        }
    }
}
