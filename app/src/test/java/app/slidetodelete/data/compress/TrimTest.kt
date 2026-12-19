package app.slidetodelete.data.compress

import app.slidetodelete.data.db.CompressJobEntity
import app.slidetodelete.data.media.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrimMathTest {

    private val duration = 60_000L
    private val full = TrimMath.full(duration)

    @Test fun handlesStayInsideTheVideoAndAtLeastOneSecondApart() {
        assertEquals(TrimSelection(0, duration), TrimMath.move(full, TrimHandle.START, -500, duration))
        assertEquals(TrimSelection(0, duration), TrimMath.move(full, TrimHandle.END, 90_000, duration))
        val a = TrimMath.move(full, TrimHandle.START, 30_000, duration)
        assertEquals(TrimSelection(30_000, duration), a)
        // The end cannot come closer than the minimum to the start, nor the start to the end.
        assertEquals(TrimSelection(30_000, 31_000), TrimMath.move(a, TrimHandle.END, 30_200, duration))
        assertEquals(TrimSelection(59_000, duration), TrimMath.move(full, TrimHandle.START, 59_900, duration))
        // A video shorter than the minimum cannot be cut at all.
        assertEquals(TrimSelection(0, 800), TrimMath.move(TrimSelection(0, 800), TrimHandle.START, 300, 800))
    }

    @Test fun nudgesMoveByATenthOfASecondAndRespectTheLimits() {
        val s = TrimSelection(10_000, 20_000)
        assertEquals(TrimSelection(9_900, 20_000), TrimMath.nudge(s, TrimHandle.START, -1, duration))
        assertEquals(TrimSelection(10_000, 20_100), TrimMath.nudge(s, TrimHandle.END, 1, duration))
        assertEquals(TrimSelection(0, 20_000), TrimMath.nudge(TrimSelection(50, 20_000), TrimHandle.START, -1, duration))
        assertEquals(TrimSelection(10_000, 11_000), TrimMath.nudge(TrimSelection(10_000, 11_000), TrimHandle.END, -1, duration))
    }

    @Test fun validSelectionsCutSomethingAndKeepAtLeastOneSecond() {
        assertFalse(TrimMath.isValid(full, duration)) // nothing cut
        assertFalse(TrimMath.isValid(TrimSelection(30, duration - 30), duration)) // within a frame of the whole video
        assertTrue(TrimMath.isValid(TrimSelection(5_000, duration), duration))
        assertTrue(TrimMath.isValid(TrimSelection(5_000, 6_000), duration))
        assertFalse(TrimMath.isValid(TrimSelection(5_000, 5_999), duration))
        assertFalse(TrimMath.isValid(TrimSelection(-1, 5_000), duration))
        assertFalse(TrimMath.isValid(TrimSelection(5_000, duration + 1), duration))
    }

    @Test fun snappingOnlyNearWholeSeconds() {
        assertEquals(5_000L, TrimMath.snap(5_080))
        assertEquals(5_000L, TrimMath.snap(4_900))
        assertEquals(5_300L, TrimMath.snap(5_300))
        assertEquals(0L, TrimMath.snap(60))
    }

    @Test fun theEstimateIsTheKeptFractionOfTheFile() {
        assertEquals(25_000_000L, TrimMath.estimateBytes(100_000_000, duration, TrimSelection(0, 15_000)))
        assertEquals(75_000_000L, TrimMath.savingBytes(100_000_000, duration, TrimSelection(0, 15_000)))
        assertEquals(0L, TrimMath.savingBytes(100_000_000, duration, full))
        // Unknown duration: no saving is promised.
        assertEquals(100L, TrimMath.estimateBytes(100, 0, TrimSelection(0, 10)))
    }

    @Test fun theVerifierAcceptsATrimWithinTolerance() {
        val expected = OutputExpectation(isVideo = true, displayWidth = 1080, displayHeight = 1920, durationMillis = 4_000, hasAudio = true)
        val probe = OutputProbe(10, true, 1080, 1920, durationMillis = 4_300, hasVideo = true, hasAudio = true)
        assertTrue(OutputVerifier.verify(expected, probe).isEmpty())
        // The whole 60 s video came back: the cut did not happen.
        assertEquals(listOf(VerifyFailure.DURATION), OutputVerifier.verify(expected, probe.copy(durationMillis = 60_000)))
        // Audio dropped.
        assertEquals(listOf(VerifyFailure.MISSING_AUDIO), OutputVerifier.verify(expected, probe.copy(hasAudio = false)))
    }

    @Test fun reEncodedOnlyWhenTheWholeClipWasEncoded() {
        assertFalse(TrimOutcome.reencoded(TrimOutcome.OPTIMIZATION_SUCCEEDED, videoEncoderUsed = true)) // only the first GOP
        assertFalse(TrimOutcome.reencoded(TrimOutcome.OPTIMIZATION_ABANDONED_KEYFRAME_PLACEMENT_OPTIMAL_FOR_TRIM, videoEncoderUsed = false))
        assertTrue(TrimOutcome.reencoded(6 /* FAILED_FORMAT_MISMATCH: fell back to a full export */, videoEncoderUsed = true))
        assertFalse(TrimOutcome.reencoded(TrimOutcome.OPTIMIZATION_NONE, videoEncoderUsed = false)) // transmuxed
    }
}

/** Job kinds in the queue state machine. */
class JobKindQueueTest {

    private fun job(kind: JobKind) = CompressJobEntity(
        id = 1, mediaId = 10, mediaType = MediaType.VIDEO, uri = "content://m/10", displayName = "v.mp4",
        originalSizeBytes = 100, originalModifiedSeconds = 5, preset = "trim", maxDimension = "original",
        state = JobState.QUEUED, estimatedBytes = 40, createdAtMillis = 0, updatedAtMillis = 0, kind = kind,
        trimStartMillis = 1_000, trimEndMillis = 5_000,
    )

    @Test fun aFinishedTrimAsksInsteadOfFollowingTheSetting() {
        for (handling in OriginalHandling.entries) {
            val done = CompressQueue.finish(CompressQueue.start(job(JobKind.TRIM), 1), JobOutcome.Done("u", 40), handling, 2)
            assertEquals(OriginalState.AWAITING_DECISION, done.originalState)
            assertEquals(null, done.reason)
        }
        val reencoded = CompressQueue.finish(CompressQueue.start(job(JobKind.TRIM), 1), JobOutcome.Done("u", 40, reencoded = true), OriginalHandling.TRASH, 2)
        assertEquals(CompressJobEntity.TRIM_REENCODED, reencoded.reason)
    }

    @Test fun theAnswerDecidesTheOriginal() {
        val done = CompressQueue.finish(CompressQueue.start(job(JobKind.TRIM), 1), JobOutcome.Done("u", 40), OriginalHandling.TRASH, 2)
        assertEquals(OriginalState.AWAITING_TRASH, CompressQueue.decided(done, trash = true, now = 3).originalState)
        assertEquals(OriginalState.KEPT, CompressQueue.decided(done, trash = false, now = 3).originalState)
        // Nothing to decide on anything else.
        assertTrue(runCatching { CompressQueue.decided(job(JobKind.TRIM), trash = true, now = 3) }.isFailure)
        // A trimmed copy that vanished before the answer keeps the original.
        assertEquals(OriginalState.KEPT, CompressQueue.outputMissing(done, 3).originalState)
    }

    @Test fun stillsFollowTheSettingLikeCompression() {
        val trash = CompressQueue.finish(CompressQueue.start(job(JobKind.MOTION_STILL), 1), JobOutcome.Done("u", 40), OriginalHandling.TRASH, 2)
        assertEquals(OriginalState.AWAITING_TRASH, trash.originalState)
        val keep = CompressQueue.finish(CompressQueue.start(job(JobKind.MOTION_STILL), 1), JobOutcome.Done("u", 40), OriginalHandling.KEEP_BOTH, 2)
        assertEquals(OriginalState.KEPT, keep.originalState)
    }

    @Test fun keepRules() {
        assertFalse(CompressionPolicy.keepResult(1_000, 950)) // compression wants 10%
        assertTrue(CompressionPolicy.keepResult(1_000, 950, KeepRule.SMALLER))
        assertFalse(CompressionPolicy.keepResult(1_000, 1_000, KeepRule.SMALLER))
        assertTrue(CompressionPolicy.keepResult(1_000, 1_100, KeepRule.ANY))
        assertFalse(CompressionPolicy.keepResult(1_000, 0, KeepRule.ANY))
    }

    @Test fun outputNamesPerKind() {
        assertEquals("PXL_1.MP_still.jpg", OutputNaming.displayName("PXL_1.MP.jpg", "jpg", OutputNaming.STILL_SUFFIX))
        assertEquals("VID_2_trimmed.mp4", OutputNaming.displayName("VID_2.mp4", "mp4", OutputNaming.TRIM_SUFFIX))
        assertEquals(
            OutputNaming.originalKey("DCIM/Camera/", "PXL_1.MP.jpg"),
            OutputNaming.copyKey("DCIM/Camera/", "PXL_1.MP_still (1).jpg", OutputNaming.STILL_SUFFIX),
        )
        // A still is not a compressed copy: it can still be compressed later.
        assertFalse(OutputNaming.isCompressedCopy("PXL_1.MP_still.jpg"))
    }
}
