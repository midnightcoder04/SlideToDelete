package app.slidetodelete.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class ByteFormatTest {

    private fun fmt(bytes: Long, locale: Locale = Locale.US) = ByteFormat.format(bytes, locale)

    @Test fun zeroAndNegativeAreZeroBytes() {
        assertEquals(FormattedSize("0", SizeUnit.B), fmt(0))
        assertEquals(FormattedSize("0", SizeUnit.B), fmt(-5))
    }

    @Test fun bytesHaveNoDecimals() {
        assertEquals(FormattedSize("999", SizeUnit.B), fmt(999))
    }

    @Test fun usesSiUnits() {
        assertEquals(FormattedSize("1", SizeUnit.KB), fmt(1_000))
        assertEquals(FormattedSize("1.5", SizeUnit.MB), fmt(1_500_000))
        assertEquals(FormattedSize("2", SizeUnit.GB), fmt(2_000_000_000))
        assertEquals(FormattedSize("1.2", SizeUnit.TB), fmt(1_234_000_000_000))
    }

    @Test fun dropsDecimalsAt100AndAbove() {
        assertEquals(FormattedSize("123", SizeUnit.GB), fmt(123_456_000_000))
        assertEquals(FormattedSize("99.9", SizeUnit.MB), fmt(99_940_000))
    }

    @Test fun roundsHalfUp() {
        assertEquals(FormattedSize("1.3", SizeUnit.GB), fmt(1_250_000_000))
    }

    @Test fun respectsLocaleDecimalSeparator() {
        assertEquals(FormattedSize("1,5", SizeUnit.GB), fmt(1_500_000_000, Locale.GERMANY))
    }

    @Test fun groupsThousandsInLargestUnit() {
        assertEquals(FormattedSize("1,500", SizeUnit.TB), fmt(1_500_000_000_000_000))
    }

    @Test fun fractionIsClampedAndSafe() {
        assertEquals(0f, ByteFormat.fraction(5, 0))
        assertEquals(0.25f, ByteFormat.fraction(25, 100))
        assertEquals(1f, ByteFormat.fraction(200, 100))
    }
}
