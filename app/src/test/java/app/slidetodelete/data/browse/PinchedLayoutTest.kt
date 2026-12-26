package app.slidetodelete.data.browse

import app.slidetodelete.feature.browse.pinchedLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class PinchedLayoutTest {
    @Test fun spreadingFingersMakesItemsBiggerDownToTheList() {
        assertEquals(4, pinchedLayout(6, zoomIn = true))
        assertEquals(3, pinchedLayout(4, zoomIn = true))
        assertEquals(0, pinchedLayout(3, zoomIn = true))
        assertEquals(0, pinchedLayout(0, zoomIn = true))
    }

    @Test fun closingFingersFitsMore() {
        assertEquals(3, pinchedLayout(0, zoomIn = false))
        assertEquals(6, pinchedLayout(4, zoomIn = false))
        assertEquals(6, pinchedLayout(6, zoomIn = false))
    }

    @Test fun anUnknownLayoutIsLeftAlone() = assertEquals(5, pinchedLayout(5, zoomIn = true))
}
