package app.slidetodelete.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RingArcsTest {

    private val gap = 3f
    private val min = 4f
    private val eps = 1e-3f

    private fun RingLayout.sweeps() = segments.sumOf { it.sweep.toDouble() }.toFloat()

    @Test fun singleShareFillingTheDiskIsAFullCircleWithoutGap() {
        val layout = ringArcs(listOf(0f, 1f, 0f), gap, min)
        assertEquals(listOf(RingArc(1, 0f, 360f)), layout.segments)
        assertNull(layout.free)
    }

    @Test fun singleShareWithFreeSpaceHasAGapAtBothEnds() {
        val layout = ringArcs(listOf(0.5f), gap, min)
        val arc = layout.segments.single()
        assertEquals(gap / 2f, arc.start, eps)
        assertEquals(180f - gap, arc.sweep, eps)
        val free = layout.free!!
        assertEquals(arc.end + gap, free.start, eps)
        assertEquals(360f - gap / 2f, free.end, eps)
    }

    @Test fun nothingUsedIsAFullFreeCircle() {
        val layout = ringArcs(listOf(0f, 0f), gap, min)
        assertTrue(layout.segments.isEmpty())
        assertEquals(0f, layout.free!!.start, eps)
        assertEquals(360f, layout.free!!.sweep, eps)
    }

    @Test fun tinyShareGetsTheMinimumTakenFromTheLargerShares() {
        val layout = ringArcs(listOf(0.001f, 0.4f, 0.3f), gap, min)
        assertEquals(min, layout.segments.first { it.index == 0 }.sweep, eps)
        val large = layout.segments.first { it.index == 1 }.sweep
        val medium = layout.segments.first { it.index == 2 }.sweep
        // The larger shares keep their proportion to each other.
        assertEquals((0.4f * 360f - gap) / (0.3f * 360f - gap), large / medium, 1e-3f)
        assertEquals(0.701f * 360f, layout.sweeps() + 3 * gap, eps)
    }

    @Test fun zeroSharesAreSkippedAndTakeNoGap() {
        val layout = ringArcs(listOf(0.2f, 0f, 0.3f, 0f), gap, min)
        assertEquals(listOf(0, 2), layout.segments.map { it.index })
        assertEquals(layout.segments[0].end + gap, layout.segments[1].start, eps)
        assertEquals(0.5f * 360f, layout.sweeps() + 2 * gap, eps)
    }

    @Test fun sweepsPlusGapsEqualTheUsedPartAtRealProportions() {
        // Photos 6 %, videos 24 %, audio 2 %, other 51 %, free 17 %.
        val layout = ringArcs(listOf(0.06f, 0.24f, 0.02f, 0.51f), gap, min)
        assertEquals(4, layout.segments.size)
        assertEquals(0.83f * 360f, layout.sweeps() + 4 * gap, 0.01f)
        layout.segments.forEach { assertTrue(it.sweep >= min - eps) }
        // Laid out in order from 12 o'clock with one gap between neighbours, then the free track.
        layout.segments.zipWithNext().forEach { (a, b) -> assertEquals(a.end + gap, b.start, eps) }
        val free = layout.free!!
        assertEquals(layout.segments.last().end + gap, free.start, eps)
        assertEquals(0.17f * 360f - gap, free.sweep, 0.01f)
    }

    @Test fun fullDiskHasOneGapPerShareAndNoFreeTrack() {
        val layout = ringArcs(listOf(0.25f, 0.75f), gap, min)
        assertNull(layout.free)
        assertEquals(360f, layout.sweeps() + 2 * gap, eps)
        assertEquals(360f - gap / 2f, layout.segments.last().end, eps)
    }

    @Test fun sharesAboveTheWholeAreScaledToFit() {
        val layout = ringArcs(listOf(0.8f, 0.8f), gap, min)
        assertNull(layout.free)
        assertEquals(layout.segments[0].sweep, layout.segments[1].sweep, eps)
        assertEquals(360f, layout.sweeps() + 2 * gap, eps)
    }

    @Test fun usedPartTooSmallForTheMinimumGrowsIntoFreeSpace() {
        val layout = ringArcs(listOf(0.001f, 0.001f), gap, min)
        layout.segments.forEach { assertEquals(min, it.sweep, eps) }
        val free = layout.free!!
        assertEquals(layout.segments.last().end + gap, free.start, eps)
        assertEquals(360f - gap / 2f, free.end, eps)
    }

    @Test fun gapAndMinimumAreLengthsAlongTheCentreLine() {
        // The Home ring: 136 dp across, 14 dp stroke, so a centre-line radius of 61 dp.
        assertEquals(2.818f, arcDegrees(3f, 61f), 1e-3f)
        assertEquals(3.757f, arcDegrees(4f, 61f), 1e-3f)
    }
}
