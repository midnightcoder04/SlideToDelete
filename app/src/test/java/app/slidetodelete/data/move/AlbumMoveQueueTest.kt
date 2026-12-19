package app.slidetodelete.data.move

import app.slidetodelete.data.media.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumMoveQueueTest {

    private val holidays = AlbumTarget("Pictures/Holidays/", "Holidays")
    private val films = AlbumTarget("Movies/Clips/", "Clips")

    private fun req(id: Long, target: AlbumTarget = holidays, type: MediaType = MediaType.IMAGE) =
        AlbumMoveRequest(id, "content://media/external/images/media/$id", type, target)

    @Test fun everyQueuedMoveGoesIntoOneBatch() {
        val requests = (1L..40L).map { req(it) }
        val plan = AlbumMoveQueue.plan(requests, requests.associate { it.mediaId to MediaLocation("DCIM/Camera/") })
        assertEquals(1, plan.batches.size)
        assertEquals(40, plan.itemCount)
        assertTrue(plan.alreadyThere.isEmpty() && plan.vanished.isEmpty() && plan.refused.isEmpty())
    }

    @Test fun hugeQueuesAreSplitIntoBoundedBatches() {
        val requests = (1L..1_100L).map { req(it) }
        val plan = AlbumMoveQueue.plan(requests, requests.associate { it.mediaId to MediaLocation("DCIM/") })
        assertEquals(listOf(500, 500, 100), plan.batches.map { it.size })
    }

    @Test fun vanishedAlreadyThereAndRefusedNeedNoRequest() {
        val requests = listOf(
            req(1),
            req(2),
            req(3),
            req(4, target = films, type = MediaType.IMAGE), // photos cannot live under Movies/
            req(5, target = films, type = MediaType.VIDEO),
            req(1), // duplicate
        )
        val current = mapOf(
            1L to MediaLocation("DCIM/Camera/"),
            3L to MediaLocation("pictures/holidays"), // same folder, other spelling
            4L to MediaLocation("DCIM/Camera/"),
            5L to MediaLocation("DCIM/Camera/"),
        )
        val plan = AlbumMoveQueue.plan(requests, current)
        assertEquals(listOf(listOf(1L, 5L)), plan.batches.map { b -> b.map { it.mediaId } })
        assertEquals(listOf(2L), plan.vanished)
        assertEquals(listOf(3L), plan.alreadyThere)
        assertEquals(listOf(4L), plan.refused)
    }

    @Test fun settleTrustsOnlyWhereTheItemIsNow() {
        val batch = listOf(req(1), req(2), req(3))
        val outcome = AlbumMoveQueue.settle(batch, mapOf(1L to "Pictures/Holidays/", 2L to "DCIM/Camera/"))
        assertEquals(listOf(1L), outcome.moved)
        assertEquals(listOf(2L, 3L), outcome.notMoved)
    }

    @Test fun declinedRequestMovesNothing() {
        val batch = listOf(req(1), req(2))
        val outcome = AlbumMoveQueue.settle(batch, mapOf(1L to "DCIM/Camera/", 2L to "DCIM/Camera/"))
        assertTrue(outcome.moved.isEmpty())
        assertEquals(listOf(1L, 2L), outcome.notMoved)
    }

    @Test fun topFoldersFollowMediaStoreRules() {
        assertTrue(AlbumPaths.accepts("DCIM/Camera/", MediaType.IMAGE))
        assertTrue(AlbumPaths.accepts("Pictures/x/", MediaType.VIDEO))
        assertTrue(AlbumPaths.accepts("Movies/x/", MediaType.VIDEO))
        assertFalse(AlbumPaths.accepts("Movies/x/", MediaType.IMAGE))
        assertFalse(AlbumPaths.accepts("Download/", MediaType.IMAGE))
        assertFalse(AlbumPaths.accepts("Pictures/x/", MediaType.AUDIO))
        assertFalse(AlbumPaths.accepts(null, MediaType.IMAGE))
        assertFalse(AlbumPaths.isAlbumRoot("Music/"))
        assertTrue(AlbumPaths.isAlbumRoot("Movies/"))
    }

    @Test fun newAlbumsGoToPicturesWithASafeName() {
        assertEquals(AlbumTarget("Pictures/Holidays 2026/", "Holidays 2026"), AlbumPaths.newAlbum("  Holidays 2026 "))
        assertEquals("Pictures/a_b_c/", AlbumPaths.newAlbum("a/b:c")!!.relativePath)
        assertNull(AlbumPaths.newAlbum(""))
        assertNull(AlbumPaths.newAlbum(".."))
        assertNull(AlbumPaths.newAlbum("///"))
    }

    @Test fun pathsCompareCaseInsensitivelyAndIgnoreSlashes() {
        assertTrue(AlbumPaths.samePath("DCIM/Camera", "/dcim/camera/"))
        assertFalse(AlbumPaths.samePath("DCIM/Camera/", "DCIM/"))
        assertFalse(AlbumPaths.samePath(null, "DCIM/"))
    }
}
