package app.slidetodelete.navigation

import app.slidetodelete.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TopLevelTabTest {

    @Test fun tabRootsMapToTheirTabs() {
        assertEquals(TopLevelTab.HOME, TopLevelTab.of(AppRoute.Home))
        assertEquals(TopLevelTab.SWIPE, TopLevelTab.of(AppRoute.Swipe))
        assertEquals(TopLevelTab.BROWSE, TopLevelTab.of(AppRoute.Browse()))
        assertEquals(TopLevelTab.TOOLS, TopLevelTab.of(AppRoute.Tools))
    }

    @Test fun everyTabRouteIsItsOwnRoot() {
        TopLevelTab.entries.forEach { assertEquals(it, TopLevelTab.of(it.route)) }
    }

    @Test fun filteredBrowseIsAPushedScreen() {
        assertNull(TopLevelTab.of(AppRoute.Browse(bucketId = 7L)))
        assertNull(TopLevelTab.of(AppRoute.Browse(smartSet = "dups")))
        assertNull(TopLevelTab.of(AppRoute.Browse(deckKey = "all")))
    }

    @Test fun pushedScreensHaveNoTab() {
        listOf(
            AppRoute.Onboarding, AppRoute.SwipeDeck("all"), AppRoute.Review, AppRoute.Trash(), AppRoute.Settings,
            AppRoute.SettingsPage("advanced"),
            AppRoute.Folders, AppRoute.SmartCleanup, AppRoute.SmartResult("x"), AppRoute.SmartFiles("x"),
            AppRoute.Compress(), AppRoute.UnusedApps, AppRoute.StorageMap, AppRoute.Stats, AppRoute.Licenses, AppRoute.Intro,
        ).forEach { assertNull(it.toString(), TopLevelTab.of(it)) }
    }

    @Test fun deepLinkToSwipeOpensTheSwipeTab() {
        val route = MainActivity.routeFor(MainActivity.OPEN_SWIPE, null)
        assertEquals(TopLevelTab.SWIPE, route?.let(TopLevelTab::of))
        // Notifications for compression or smart cleanup open pushed screens over the current tab.
        assertNull(MainActivity.routeFor(MainActivity.OPEN_COMPRESS, null)?.let(TopLevelTab::of))
        assertNull(MainActivity.routeFor(MainActivity.OPEN_SMART, null)?.let(TopLevelTab::of))
    }
}

class NavLayoutTest {

    @Test fun portraitPhoneGetsTheBottomBar() {
        assertEquals(NavLayout.BAR, NavLayout.forWindow(360f, 780f))
        assertEquals(NavLayout.BAR, NavLayout.forWindow(411f, 914f))
    }

    @Test fun landscapePhoneGetsTheRail() {
        assertEquals(NavLayout.RAIL, NavLayout.forWindow(780f, 360f))
    }

    @Test fun wideWindowsGetTheRail() {
        assertEquals(NavLayout.RAIL, NavLayout.forWindow(600f, 960f))
        assertEquals(NavLayout.RAIL, NavLayout.forWindow(840f, 1200f))
    }

    @Test fun squareWindowUnderMediumWidthKeepsTheBar() {
        assertEquals(NavLayout.BAR, NavLayout.forWindow(500f, 500f))
    }

    @Test fun iconShortcutsOpenTheirScreens() {
        assertEquals(AppRoute.Review, MainActivity.routeFor(MainActivity.OPEN_REVIEW, null))
        assertEquals(AppRoute.Trash(), MainActivity.routeFor(MainActivity.OPEN_TRASH, null))
        // "Continue" needs a lookup, so it is not a fixed route.
        assertNull(MainActivity.routeFor(MainActivity.OPEN_CONTINUE, null))
    }
}
