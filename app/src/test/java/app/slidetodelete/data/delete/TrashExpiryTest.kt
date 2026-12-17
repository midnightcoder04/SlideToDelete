package app.slidetodelete.data.delete

import org.junit.Assert.assertEquals
import org.junit.Test

class TrashExpiryTest {

    private val now = 1_700_000_000_000L
    private val day = 86_400L

    private fun inSeconds(seconds: Long) = now / 1000 + seconds

    @Test fun unknownWhenMissing() {
        assertEquals(TrashExpiry.Unknown, TrashExpiry.of(null, now))
        assertEquals(TrashExpiry.Unknown, TrashExpiry.of(0, now))
        assertEquals(TrashExpiry.Unknown, TrashExpiry.of(-5, now))
    }

    @Test fun todayWithinADayOrOverdue() {
        assertEquals(TrashExpiry.Today, TrashExpiry.of(inSeconds(-3_600), now))
        assertEquals(TrashExpiry.Today, TrashExpiry.of(inSeconds(60), now))
        assertEquals(TrashExpiry.Today, TrashExpiry.of(inSeconds(day), now))
    }

    @Test fun roundsPartialDaysUp() {
        assertEquals(TrashExpiry.InDays(2), TrashExpiry.of(inSeconds(day + 1), now))
        assertEquals(TrashExpiry.InDays(2), TrashExpiry.of(inSeconds(2 * day), now))
        assertEquals(TrashExpiry.InDays(30), TrashExpiry.of(inSeconds(29 * day + 10), now))
        assertEquals(TrashExpiry.InDays(30), TrashExpiry.of(inSeconds(30 * day), now))
    }
}
