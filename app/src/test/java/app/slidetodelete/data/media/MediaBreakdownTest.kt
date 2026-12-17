package app.slidetodelete.data.media

import app.slidetodelete.data.db.FolderTotal
import app.slidetodelete.data.db.TypeTotal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaBreakdownTest {

    @Test fun emptyTotalsGiveEmptyBreakdown() {
        assertEquals(MediaBreakdown.Empty, MediaBreakdown.from(emptyList()))
    }

    @Test fun splitsPhotosAndVideos() {
        val breakdown = MediaBreakdown.from(
            listOf(TypeTotal(MediaType.VIDEO, 3, 3_000), TypeTotal(MediaType.IMAGE, 10, 500)),
        )
        assertEquals(TypeSummary(10, 500), breakdown.photos)
        assertEquals(TypeSummary(3, 3_000), breakdown.videos)
        assertEquals(13, breakdown.totalCount)
        assertEquals(3_500L, breakdown.totalBytes)
    }

    @Test fun blankFolderNameBecomesNull() {
        assertNull(FolderTotal(null, " ", 1, 10, 0, "u").toSummary().name)
        assertEquals("Camera", FolderTotal(1, "Camera", 1, 10, 0, "u").toSummary().name)
    }
}
