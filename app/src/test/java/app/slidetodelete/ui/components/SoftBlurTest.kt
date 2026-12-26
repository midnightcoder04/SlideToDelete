package app.slidetodelete.ui.components

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftBlurTest {
    @Test fun aPlainPictureStaysAsItIs() {
        val plain = IntArray(12) { 0xFF336699.toInt() }
        assertArrayEquals(plain, SoftBlur.blur(plain, 4, 3, radius = 3, passes = 3))
    }

    @Test fun aPointSpreadsEvenlyInBothDirections() {
        val size = 15
        val centre = size / 2
        val out = SoftBlur.blur(IntArray(size * size) { if (it == centre * size + centre) -1 else 0xFF000000.toInt() }, size, size, 1, 1)
        fun red(x: Int, y: Int) = out[y * size + x] shr 16 and 0xFF
        assertEquals(28, red(centre, centre)) // 255 / 3 / 3
        assertEquals(28, red(centre + 1, centre - 1))
        assertEquals(0, red(centre + 2, centre))
        assertTrue(out.all { it ushr 24 == 0xFF })
    }

    @Test fun darkeningKeepsTheHue() {
        assertArrayEquals(intArrayOf(0xFF804020.toInt()), SoftBlur.darken(intArrayOf(0xFFFF8040.toInt()), 0.5f))
        assertArrayEquals(intArrayOf(0xFF123456.toInt()), SoftBlur.darken(intArrayOf(0xFF123456.toInt()), 0f))
    }
}
