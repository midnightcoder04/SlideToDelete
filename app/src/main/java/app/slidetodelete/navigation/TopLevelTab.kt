package app.slidetodelete.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.slidetodelete.R

/**
 * The four destinations of the bottom bar (or side rail). Only the root of each tab shows the bar; every screen
 * pushed on top of a tab hides it.
 */
enum class TopLevelTab(@param:StringRes val label: Int, @param:DrawableRes val icon: Int, val route: AppRoute) {
    HOME(R.string.nav_home, R.drawable.ic_home, AppRoute.Home),
    SWIPE(R.string.nav_swipe, R.drawable.ic_swipe, AppRoute.Swipe),
    BROWSE(R.string.nav_browse, R.drawable.ic_browse, AppRoute.Browse()),
    TOOLS(R.string.nav_tools, R.drawable.ic_tools, AppRoute.Tools),
    ;

    companion object {
        /**
         * The tab whose root [route] is, or null for any other screen. Browse opened on one folder, a smart
         * cleanup result or a deck is a pushed screen (with a back arrow), not the Browse tab.
         */
        fun of(route: AppRoute): TopLevelTab? = when (route) {
            AppRoute.Home -> HOME
            AppRoute.Swipe -> SWIPE
            is AppRoute.Browse -> if (route.bucketId == null && route.smartSet == null && route.deckKey == null) BROWSE else null
            AppRoute.Tools -> TOOLS
            else -> null
        }
    }
}

/** Bottom bar on phones in portrait; side rail in landscape and on wide windows. */
enum class NavLayout {
    BAR,
    RAIL,
    ;

    companion object {
        /** Window size in dp. Wide (600dp+, the Material medium width class) or landscape gets the rail. */
        fun forWindow(widthDp: Float, heightDp: Float): NavLayout =
            if (widthDp >= MEDIUM_WIDTH_DP || widthDp > heightDp) RAIL else BAR

        private const val MEDIUM_WIDTH_DP = 600f
    }
}
