package app.slidetodelete.feature.tools

import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.navigation.TopLevelTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCatalogTest {

    @Test fun toolsCoverTheCleanupScreensThatLeftHome() {
        val routes = Tool.entries.map { it.route }
        assertTrue(AppRoute.SmartCleanup in routes)
        assertTrue(AppRoute.Compress() in routes)
        assertTrue(AppRoute.UnusedApps in routes)
        assertTrue(AppRoute.StorageMap in routes)
    }

    @Test fun audioToolAsksForAudioAccessOnlyWhenOpened() {
        assertEquals(app.slidetodelete.data.access.AccessTier.AUDIO, Tool.AUDIO.requiredTier)
        assertEquals(AppRoute.Audio, Tool.AUDIO.route)
    }

    @Test fun trashAndFoldersStayReachableFromTools() {
        val routes = ToolLink.entries.map { it.route }
        assertTrue(AppRoute.Trash() in routes)
        assertTrue(AppRoute.Folders in routes)
    }

    @Test fun noToolOrLinkIsATabRoot() {
        // Opening a tool pushes a screen on the Tools tab; it never switches tabs.
        (Tool.entries.map { it.route } + ToolLink.entries.map { it.route }).forEach { assertNull(TopLevelTab.of(it)) }
    }

    @Test fun routesAreUnique() {
        val all = Tool.entries.map { it.route } + ToolLink.entries.map { it.route }
        assertEquals(all.size, all.toSet().size)
    }
}
