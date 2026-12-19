package app.slidetodelete.feature.share

import app.slidetodelete.data.prefs.CleanupTotals
import app.slidetodelete.data.stats.FreedSource
import app.slidetodelete.util.SizeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

class ShareCardTextTest {

    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 19)
    private fun millis(date: LocalDate) = date.atStartOfDay(zone).toInstant().toEpochMilli()

    // --- Content -------------------------------------------------------------------------------------------

    @Test fun noCardBeforeAnythingWasFreed() {
        assertNull(ShareCardFormat.content(CleanupTotals(0, 0), emptyMap(), null))
    }

    @Test fun periodOnlyWhenEveryByteIsInTheLog() {
        val since = millis(LocalDate.of(2026, 3, 3))
        val tracked = ShareCardFormat.content(CleanupTotals(5_000, 3), mapOf(FreedSource.SWIPE to 5_000L), since)
        assertEquals(ShareCardContent(5_000, 3, since), tracked)
        // 1,000 bytes predate tracking: "since March" would understate the period.
        val partly = ShareCardFormat.content(CleanupTotals(6_000, 3), mapOf(FreedSource.SWIPE to 5_000L), since)
        assertEquals(ShareCardContent(6_000, 3, null), partly)
    }

    @Test fun noItemCountWhenOnlyCompressionSavedSpace() {
        assertNull(ShareCardFormat.content(CleanupTotals(5_000, 0), mapOf(FreedSource.COMPRESSION to 5_000L), null)!!.itemsRemoved)
    }

    // --- Text ----------------------------------------------------------------------------------------------

    @Test fun formatsTheAmountItemsAndDate() {
        val text = ShareCardFormat.text(ShareCardContent(12_400_000_000, 1_234, millis(LocalDate.of(2026, 3, 3))), Locale.US, zone, today)
        assertEquals("12.4", text.amount.value)
        assertEquals(SizeUnit.GB, text.amount.unit)
        assertEquals("1,234", text.itemsLabel)
        assertEquals(1_234, text.itemCount)
        assertNotNull(text.sinceLabel)
        assertTrue(text.sinceLabel!!.contains("2026"))
    }

    @Test fun followsTheLocale() {
        val text = ShareCardFormat.text(ShareCardContent(1_500_000_000, 1_234, null), Locale.GERMANY, zone, today)
        assertEquals("1,5", text.amount.value)
        assertEquals("1.234", text.itemsLabel)
    }

    @Test fun largeTotalsStayShort() {
        assertEquals("999", ShareCardFormat.text(ShareCardContent(999_000_000_000, null, null), Locale.US, zone, today).amount.value)
        val tb = ShareCardFormat.text(ShareCardContent(1_250_000_000_000, null, null), Locale.US, zone, today).amount
        assertEquals("1.3", tb.value)
        assertEquals(SizeUnit.TB, tb.unit)
    }

    @Test fun leavesOutAPeriodThatStartedToday() {
        val text = ShareCardFormat.text(ShareCardContent(5_000_000, 2, millis(today)), Locale.US, zone, today)
        assertNull(text.sinceLabel)
    }

    @Test fun leavesOutZeroItems() {
        val text = ShareCardFormat.text(ShareCardContent(5_000_000, 0, null), Locale.US, zone, today)
        assertNull(text.itemsLabel)
        assertEquals(0, text.itemCount)
        assertNull(text.sinceLabel)
    }

    // --- Fixed layout -------------------------------------------------------------------------------------

    @Test fun figureKeepsItsSizeWhenItFits() {
        assertEquals(230f, ShareCardFormat.fitTextSize(230f, 80f, 888f) { it * 2f }, 0f)
    }

    @Test fun figureShrinksToFitTheLongestNumber() {
        // "1,234 TB" at ~0.6 em per character: far wider than the line at full size.
        val width = { size: Float -> size * 0.6f * 8 }
        val size = ShareCardFormat.fitTextSize(230f, 80f, 888f, width)
        assertTrue(width(size) <= 888f)
        assertTrue(size >= 184f)
    }

    @Test fun figureNeverGoesBelowTheMinimum() {
        assertEquals(80f, ShareCardFormat.fitTextSize(230f, 80f, 100f) { it * 10f }, 0f)
    }

    // --- Cache files ---------------------------------------------------------------------------------------

    @Test fun cardNamesAreRecognised() {
        assertTrue(ShareCardFiles.isCard(ShareCardFiles.name(123L)))
        assertTrue(!ShareCardFiles.isCard("freed-abc.png"))
        assertTrue(!ShareCardFiles.isCard("thumb-1.png"))
    }

    @Test fun onlyOldCardsBeyondTheNewestAreRemoved() {
        val hour = ShareCardFiles.MAX_AGE_MILLIS
        val now = 10 * hour
        val files = listOf(
            "freed-1.png" to now - 5 * hour,
            "freed-2.png" to now - 4 * hour,
            "freed-3.png" to now - 3 * hour,
            "freed-4.png" to now - 10, // fresh
            "notes.txt" to 0L, // not ours to delete
        )
        assertEquals(listOf("freed-2.png", "freed-1.png"), ShareCardFiles.stale(files, now))
    }

    @Test fun recentCardsStayEvenBeyondTheNewest() {
        val now = 10 * ShareCardFiles.MAX_AGE_MILLIS
        val files = (1..5).map { "freed-$it.png" to now - it }
        assertTrue(ShareCardFiles.stale(files, now).isEmpty())
    }
}
