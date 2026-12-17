package app.slidetodelete.util

import org.junit.Assert.assertEquals
import org.junit.Test

class DurationFormatTest {
    @Test fun formats() {
        assertEquals("0:00", DurationFormat.format(0))
        assertEquals("0:00", DurationFormat.format(-10))
        assertEquals("0:07", DurationFormat.format(7_200))
        assertEquals("1:00", DurationFormat.format(59_600))
        assertEquals("12:34", DurationFormat.format(754_000))
        assertEquals("1:02:03", DurationFormat.format(3_723_000))
    }
}
