package app.slidetodelete.navigation

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.slidetodelete.R
import app.slidetodelete.feature.browse.BrowseRoute
import app.slidetodelete.feature.browse.FoldersRoute
import app.slidetodelete.feature.home.HomeRoute
import app.slidetodelete.feature.home.OnboardingRoute
import app.slidetodelete.feature.placeholder.PlaceholderScreen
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
        composable<AppRoute.Review> { ReviewRoute(onBack = { navController.popBackStack() }) }
        composable<AppRoute.Browse> {
            BrowseRoute(
                onBack = { navController.popBackStack() },
                onOpenDeck = { deck -> navController.navigate(AppRoute.SwipeDeck(deck.key)) },
                onReview = { navController.navigate(AppRoute.Review) },
                onFolders = { navController.navigate(AppRoute.Folders) },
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

        // Later phases replace these placeholders with their feature screens.
        placeholder<AppRoute.Compress>(R.string.feature_compress_title, navController)
        placeholder<AppRoute.UnusedApps>(R.string.feature_apps_title, navController)
        placeholder<AppRoute.StorageMap>(R.string.feature_map_title, navController)
    }
}

private inline fun <reified T : AppRoute> NavGraphBuilder.placeholder(
    @StringRes title: Int,
    navController: NavHostController,
) {
    composable<T> { PlaceholderScreen(title = title, onBack = { navController.popBackStack() }) }
}
