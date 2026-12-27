package app.slidetodelete.feature.smart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SharedZoomTest {
    /** Where the spot [content] of the photo is in the pane. */
    private fun SharedZoom.at(content: Offset) = content * scale + offset

    @Test fun theSpotUnderTheFingersStaysThere() {
        val zoom = SharedZoom()
        val focal = Offset(0.2f, -0.3f)
        zoom.transform(focal, Offset.Zero, 2f)
        assertEquals(focal.x, zoom.at(focal).x, 1e-4f)
        assertEquals(focal.y, zoom.at(focal).y, 1e-4f)
        zoom.transform(focal, Offset(0.05f, 0f), 1f)
        assertEquals(focal.x + 0.05f, zoom.at(focal).x, 1e-4f)
    }

    @Test fun thePhotoCannotLeaveThePane() {
        val zoom = SharedZoom()
        zoom.transform(Offset.Zero, Offset(5f, 5f), 1f)
        assertEquals(Offset.Zero, zoom.offset)
        zoom.transform(Offset.Zero, Offset(5f, -5f), 3f)
        assertEquals(Offset(1f, -1f), zoom.offset)
        zoom.transform(Offset.Zero, Offset.Zero, 100f)
        assertEquals(SharedZoom.MAX_SCALE, zoom.scale)
        zoom.toggle(Offset.Zero)
        assertFalse(zoom.zoomed)
        assertEquals(Offset.Zero, zoom.offset)
    }

    @Test fun focalIsMeasuredFromTheMiddle() {
        assertEquals(Offset(0.5f, -0.5f), SharedZoom.focal(Offset(300f, 0f), Rect(100f, 0f, 300f, 400f)))
        assertEquals(Offset.Zero, SharedZoom.focal(Offset(1f, 1f), Rect.Zero))
    }

    @Test fun groupsOfFewPhotosGetLargeTiles() {
        assertEquals(1, groupColumns(2, landscapePhotos = true, wide = false))
        assertEquals(2, groupColumns(2, landscapePhotos = false, wide = false))
        assertEquals(2, groupColumns(6, landscapePhotos = true, wide = false))
        assertEquals(3, groupColumns(9, landscapePhotos = false, wide = false))
        assertEquals(4, groupColumns(9, landscapePhotos = false, wide = true))
    }
}
