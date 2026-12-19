package app.slidetodelete.data.smart

import app.slidetodelete.data.db.MediaEntity
import app.slidetodelete.data.db.SmartRow
import app.slidetodelete.data.db.VisualState
import app.slidetodelete.data.media.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How protected items (favourites, protected albums) behave in the cleanup hub. */
class SmartProtectionTest {

    private var nextId = 1L

    private fun row(
        hash: String? = null,
        path: String = "Download/",
        added: Long = 1000,
        protected: Boolean = false,
        type: MediaType = MediaType.IMAGE,
        size: Long = 100,
        dhash: Long? = null,
        sharpness: Double? = null,
        luminance: Double? = 100.0,
        screenshot: Boolean = false,
        taken: Long = 1_000_000L,
    ): SmartRow {
        val id = nextId++
        return SmartRow(
            MediaEntity(id, type, "content://x/$id", "f$id.jpg", size, taken, added, 0, 1, "b", path, "image/jpeg", 100, 100, null),
            fullHash = hash, hashSource = if (hash != null) 1 else null, dhash = dhash, sharpness = sharpness, luminance = luminance,
            visualState = VisualState.DONE, isPhoto = !screenshot && type == MediaType.IMAGE, isScreenshot = screenshot, isRecording = false,
            isKept = false, isStaged = false, isProtected = protected,
        )
    }

    @Test fun aProtectedCopyIsTheKeeperAndIsNeverPreselected() {
        val rows = listOf(
            row(hash = "A", path = "DCIM/Camera/", added = 1), // the rules would keep this one...
            row(hash = "A", path = "Download/", added = 50, protected = true), // ...but the protected copy stays instead
            row(hash = "A", path = "Pictures/", added = 60),
        )
        val group = SmartAnalysis.compute(rows).duplicates.single()
        assertEquals(2L, group.defaultKeeperId)
        assertEquals(listOf(1L, 3L), group.removable().map { it.id })
        // Even when the user picks another keeper, the protected copy is not offered.
        assertEquals(listOf(3L), group.removable(keeperId = 1L).map { it.id })
    }

    @Test fun groupsOfOnlyProtectedCopiesAreDropped() {
        val rows = listOf(row(hash = "B", protected = true), row(hash = "B", protected = true))
        assertTrue(SmartAnalysis.compute(rows).duplicates.isEmpty())
    }

    @Test fun similarGroupsNeverSelectProtectedPhotos() {
        val rows = listOf(
            row(dhash = 0L, sharpness = 10.0, taken = 1000, protected = true),
            row(dhash = 1L, sharpness = 90.0, taken = 2000),
            row(dhash = 3L, sharpness = 40.0, taken = 3000),
        )
        val group = SmartAnalysis.compute(rows).similar.single()
        assertEquals(2L, group.bestId)
        assertEquals(listOf(3L), group.allButBest().map { it.id })
    }

    @Test fun listsLeaveProtectedItemsOut() {
        val rows = listOf(
            row(sharpness = 2.0),
            row(sharpness = 2.0, protected = true),
            row(screenshot = true, protected = true),
            row(screenshot = true),
            row(type = MediaType.VIDEO, size = 90_000_000, protected = true),
            row(type = MediaType.VIDEO, size = 80_000_000),
            row(path = "WhatsApp/Media/WhatsApp Images/", protected = true),
        )
        val s = SmartAnalysis.compute(rows)
        assertEquals(listOf(1L), s.bySharpness.map { it.item.id })
        assertEquals(listOf(4L), s.screenshots.map { it.id })
        assertEquals(listOf(6L), s.largeVideos.map { it.id })
        assertTrue(s.chat.isEmpty())
    }
}
