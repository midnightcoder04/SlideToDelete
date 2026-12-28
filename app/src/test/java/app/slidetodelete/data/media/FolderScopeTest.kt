package app.slidetodelete.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderScopeTest {

    private fun item(id: Long, bucket: Long?, type: MediaType = MediaType.IMAGE, added: Long = id) = MediaItem(
        id = id, type = type, uri = "content://$id", displayName = "$id", sizeBytes = 10, dateTakenMillis = null,
        dateAddedSeconds = added, dateModifiedSeconds = 0, bucketId = bucket, bucketName = "b$bucket", relativePath = null,
        mimeType = null, width = null, height = null, durationMillis = null,
    )

    @Test fun allFoldersKeepsEverything() {
        assertTrue(FolderScope.contains(null, item(1, 5)))
        assertTrue(FolderScope.contains(null, item(1, null)))
    }

    @Test fun chosenFoldersLeaveOutTheRestButNeverAudio() {
        assertTrue(FolderScope.contains(setOf(5), item(1, 5)))
        assertFalse(FolderScope.contains(setOf(5), item(1, 6)))
        assertFalse(FolderScope.contains(setOf(5), item(1, null)))
        assertTrue(FolderScope.contains(setOf(5), item(1, 6, MediaType.AUDIO)))
    }

    @Test fun choicesAreTheFullestFirstWithTheNewestAsCover() {
        val choices = FolderScope.choices(listOf(item(1, 5), item(2, 6), item(3, 6, added = 1), item(4, null), item(5, 7, MediaType.AUDIO)))
        assertEquals(listOf(6L, 5L), choices.map { it.bucketId })
        assertEquals("content://2", choices.first().coverUri)
        assertEquals(20L, choices.first().totalBytes)
    }

    @Test fun togglingGoesFromAllToOneAndBack() {
        assertEquals(setOf(5L), FolderScope.toggle(null, 5))
        assertEquals(setOf(5L, 6L), FolderScope.toggle(setOf(5), 6))
        assertNull(FolderScope.toggle(setOf(5), 5))
    }

    @Test fun foldersThatAreGoneAreDropped() {
        val choices = FolderScope.choices(listOf(item(1, 5)))
        assertEquals(setOf(5L), FolderScope.existing(setOf(5, 6), choices))
        assertNull(FolderScope.existing(setOf(6), choices))
        assertNull(FolderScope.existing(null, choices))
    }
}
