package app.slidetodelete.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IndexDiffTest {

    private fun item(id: Long, size: Long = 100, modified: Long = 1_000, name: String = "IMG_$id.jpg", bucket: String? = "Camera") =
        MediaItem(
            id = id,
            type = MediaType.IMAGE,
            uri = "content://media/external/images/media/$id",
            displayName = name,
            sizeBytes = size,
            dateTakenMillis = null,
            dateAddedSeconds = 900,
            dateModifiedSeconds = modified,
            bucketId = 1,
            bucketName = bucket,
            relativePath = "DCIM/Camera/",
            mimeType = "image/jpeg",
            width = 4000,
            height = 3000,
            durationMillis = null,
        )

    @Test fun emptyIndexAddsEverything() {
        val diff = IndexDiff.compute(emptyList(), listOf(item(1), item(2)))
        assertEquals(listOf(1L, 2L), diff.added.map { it.id })
        assertTrue(diff.changed.isEmpty())
        assertTrue(diff.removedIds.isEmpty())
    }

    @Test fun identicalScanIsEmpty() {
        val items = listOf(item(1), item(2))
        assertTrue(IndexDiff.compute(items, items.map { it.copy() }).isEmpty)
    }

    @Test fun detectsAddedChangedAndRemoved() {
        val indexed = listOf(item(1), item(2), item(3))
        val scanned = listOf(item(1), item(2, size = 200), item(4))
        val diff = IndexDiff.compute(indexed, scanned)
        assertEquals(listOf(4L), diff.added.map { it.id })
        assertEquals(listOf(2L), diff.changed.map { it.id })
        assertEquals(200L, diff.changed.single().sizeBytes)
        assertEquals(listOf(3L), diff.removedIds)
        assertEquals(listOf(4L, 2L), diff.upserts.map { it.id })
    }

    @Test fun renameOrMoveCountsAsChange() {
        val diff = IndexDiff.compute(listOf(item(1)), listOf(item(1, name = "renamed.jpg", bucket = "Pictures")))
        assertEquals(listOf(1L), diff.changed.map { it.id })
    }

    @Test fun emptyScanRemovesEverything() {
        val diff = IndexDiff.compute(listOf(item(1), item(2)), emptyList())
        assertEquals(setOf(1L, 2L), diff.removedIds.toSet())
        assertTrue(diff.upserts.isEmpty())
    }

    @Test fun duplicateIdsInScanKeepLast() {
        val diff = IndexDiff.compute(emptyList(), listOf(item(1, size = 1), item(1, size = 2)))
        assertEquals(2L, diff.added.single().sizeBytes)
    }

    @Test fun effectiveDatePrefersDateTaken() {
        assertEquals(5_000L, item(1).copy(dateTakenMillis = 5_000).effectiveDateMillis)
        assertEquals(1_000_000L, item(1, modified = 1_000).effectiveDateMillis)
        assertEquals(900_000L, item(1, modified = 0).effectiveDateMillis)
    }
}
