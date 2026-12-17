package app.slidetodelete.navigation

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.slidetodelete.R
import app.slidetodelete.feature.home.HomeRoute
import app.slidetodelete.feature.home.OnboardingRoute
import app.slidetodelete.feature.placeholder.PlaceholderScreen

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

        // Later phases replace these placeholders with their feature screens.
        placeholder<AppRoute.Swipe>(R.string.feature_swipe_title, navController)
        placeholder<AppRoute.Trash>(R.string.feature_trash_title, navController)
        placeholder<AppRoute.Settings>(R.string.action_settings, navController)
        placeholder<AppRoute.Browse>(R.string.feature_browse_title, navController)
        placeholder<AppRoute.SmartCleanup>(R.string.feature_smart_title, navController)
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
