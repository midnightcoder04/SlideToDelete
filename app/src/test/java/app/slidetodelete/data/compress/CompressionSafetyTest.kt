package app.slidetodelete.data.compress

import app.slidetodelete.data.db.CompressJobEntity
import app.slidetodelete.data.media.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class OutputVerifierTest {

    private val video = OutputExpectation(isVideo = true, displayWidth = 1080, displayHeight = 1920, durationMillis = 60_000, hasAudio = true)
    private val good = OutputProbe(sizeBytes = 10, decodable = true, displayWidth = 1080, displayHeight = 1920, durationMillis = 60_100, hasVideo = true, hasAudio = true)

    @Test fun aGoodOutputPasses() = assertEquals(emptyList<VerifyFailure>(), OutputVerifier.verify(video, good))

    @Test fun everyRuleCatchesItsProblem() {
        assertEquals(listOf(VerifyFailure.EMPTY), OutputVerifier.verify(video, good.copy(sizeBytes = 0)))
        assertEquals(listOf(VerifyFailure.NOT_DECODABLE), OutputVerifier.verify(video, good.copy(decodable = false)))
        assertEquals(listOf(VerifyFailure.NO_VIDEO_TRACK), OutputVerifier.verify(video, good.copy(hasVideo = false)))
        assertEquals(listOf(VerifyFailure.MISSING_AUDIO), OutputVerifier.verify(video, good.copy(hasAudio = false)))
        assertEquals(listOf(VerifyFailure.DURATION), OutputVerifier.verify(video, good.copy(durationMillis = 58_000)))
        assertEquals(listOf(VerifyFailure.DURATION), OutputVerifier.verify(video, good.copy(durationMillis = null)))
        assertEquals(listOf(VerifyFailure.DIMENSIONS), OutputVerifier.verify(video, good.copy(displayWidth = null)))
        // Rotated the wrong way: portrait came out landscape.
        assertEquals(listOf(VerifyFailure.DIMENSIONS), OutputVerifier.verify(video, good.copy(displayWidth = 1920, displayHeight = 1080)))
    }

    @Test fun tolerancesAllowEncoderAlignmentAndTinyDurationDrift() {
        assertTrue(OutputVerifier.verify(video, good.copy(displayWidth = 1088, durationMillis = 59_600)).isEmpty())
        assertTrue(OutputVerifier.durationMatches(600_000, 611_000)) // 2% of 10 min
        assertFalse(OutputVerifier.durationMatches(600_000, 613_000))
        assertTrue(OutputVerifier.durationMatches(1_000, 1_500)) // 500 ms floor
    }

    @Test fun hdrRules() {
        val keep = video.copy(hdr = HdrHandling.KEEP)
        assertEquals(listOf(VerifyFailure.HDR_LOST), OutputVerifier.verify(keep, good.copy(isHdr = false)))
        assertTrue(OutputVerifier.verify(keep, good.copy(isHdr = true)).isEmpty())
        val toneMap = video.copy(hdr = HdrHandling.TONE_MAP_OPEN_GL)
        assertEquals(listOf(VerifyFailure.HDR_NOT_TONE_MAPPED), OutputVerifier.verify(toneMap, good.copy(isHdr = true)))
        assertTrue(OutputVerifier.verify(toneMap, good).isEmpty())
    }

    @Test fun audioIsOnlyRequiredWhenTheSourceHadIt() {
        assertTrue(OutputVerifier.verify(video.copy(hasAudio = false), good.copy(hasAudio = false)).isEmpty())
    }

    @Test fun photosCheckDecodabilityAndSizeOnly() {
        val photo = OutputExpectation(isVideo = false, displayWidth = 2048, displayHeight = 1536)
        assertTrue(OutputVerifier.verify(photo, OutputProbe(5, true, 2048, 1536, hasVideo = false)).isEmpty())
        assertEquals(listOf(VerifyFailure.DIMENSIONS), OutputVerifier.verify(photo, OutputProbe(5, true, 1536, 2048, hasVideo = false)))
    }

    @Test fun displayedSizeAppliesRotation() {
        assertEquals(1080 to 1920, OutputVerifier.displayed(1920, 1080, 90))
        assertEquals(1080 to 1920, OutputVerifier.displayed(1920, 1080, -90))
        assertEquals(1920 to 1080, OutputVerifier.displayed(1920, 1080, 180))
    }
}

/** The queue state machine: nothing but a verified, published output ever moves an original out of UNTOUCHED. */
class CompressQueueTest {

    private fun job(state: JobState = JobState.QUEUED, attempts: Int = 0) = CompressJobEntity(
        id = 1, mediaId = 10, mediaType = MediaType.VIDEO, uri = "content://m/10", displayName = "v.mp4",
        originalSizeBytes = 100, originalModifiedSeconds = 5, preset = "balanced", maxDimension = "original",
        state = state, estimatedBytes = 40, attempts = attempts, createdAtMillis = 0, updatedAtMillis = 0,
    )

    @Test fun startCountsAttempts() {
        val running = CompressQueue.start(job(), 1)
        assertEquals(JobState.RUNNING, running.state)
        assertEquals(1, running.attempts)
    }

    @Test fun onlyDoneTouchesTheOriginalAndFollowsTheSetting() {
        val running = CompressQueue.start(job(), 1)
        val trash = CompressQueue.finish(running, JobOutcome.Done("content://out/1", 40), OriginalHandling.TRASH, 2)
        assertEquals(OriginalState.AWAITING_TRASH, trash.originalState)
        assertEquals(60L, trash.savedBytes)
        val keep = CompressQueue.finish(running, JobOutcome.Done("content://out/1", 40), OriginalHandling.KEEP_BOTH, 2)
        assertEquals(OriginalState.KEPT, keep.originalState)
    }

    @Test fun failuresSkipsPauseCancelLowSpaceAndCrashesLeaveTheOriginalUntouched() {
        val running = CompressQueue.outputCreated(CompressQueue.start(job(), 1), "content://out/1", 2)
        val results = listOf(
            CompressQueue.finish(running, JobOutcome.Failed(FailReason.ENCODER_ERROR), OriginalHandling.TRASH, 3),
            CompressQueue.finish(running, JobOutcome.Failed(FailReason.VERIFICATION_FAILED), OriginalHandling.TRASH, 3),
            CompressQueue.finish(running, JobOutcome.Skipped(SkipReason.RESULT_NOT_SMALLER), OriginalHandling.TRASH, 3),
            CompressQueue.interrupt(running, QueueMode.PAUSED, 3),
            CompressQueue.interrupt(running, QueueMode.CANCELLING, 3),
            CompressQueue.interrupt(running, QueueMode.LOW_SPACE, 3),
            CompressQueue.interrupt(running, QueueMode.ACTIVE, 3), // the system stopped the work
            CompressQueue.recoverAfterCrash(running, 3),
            CompressQueue.cancelQueued(job(), 3),
        )
        results.forEach {
            assertEquals(OriginalState.UNTOUCHED, it.originalState)
            assertEquals(null, it.outputUri) // the partial output is forgotten (the pipeline removed it)
        }
    }

    @Test fun pauseRequeuesWithoutUsingAnAttemptCancelCancels() {
        val running = CompressQueue.start(job(), 1)
        val paused = CompressQueue.interrupt(running, QueueMode.PAUSED, 2)
        assertEquals(JobState.QUEUED, paused.state)
        assertEquals(0, paused.attempts)
        assertEquals(JobState.CANCELLED, CompressQueue.interrupt(running, QueueMode.CANCELLING, 2).state)
        assertEquals(JobState.QUEUED, CompressQueue.interrupt(running, QueueMode.ACTIVE, 2).state)
        // Interrupting something that is not running changes nothing.
        assertEquals(job(JobState.DONE), CompressQueue.interrupt(job(JobState.DONE), QueueMode.CANCELLING, 2))
    }

    @Test fun crashRecoveryRetriesOnceThenFails() {
        val first = CompressQueue.recoverAfterCrash(job(JobState.RUNNING, attempts = 1), 2)
        assertEquals(JobState.QUEUED, first.state)
        val second = CompressQueue.recoverAfterCrash(job(JobState.RUNNING, attempts = CompressQueue.MAX_ATTEMPTS), 2)
        assertEquals(JobState.FAILED, second.state)
        assertEquals(FailReason.INTERRUPTED.name, second.reason)
    }

    @Test fun originalsAreTrashedOnlyFromAwaitingAndKeptWhenTheCopyVanished() {
        val done = CompressQueue.finish(CompressQueue.start(job(), 1), JobOutcome.Done("u", 40), OriginalHandling.TRASH, 2)
        assertEquals(OriginalState.TRASHED, CompressQueue.originalTrashed(done, 3).originalState)
        assertEquals(OriginalState.KEPT, CompressQueue.outputMissing(done, 3).originalState)
        val kept = CompressQueue.finish(CompressQueue.start(job(), 1), JobOutcome.Done("u", 40), OriginalHandling.KEEP_BOTH, 2)
        assertTrue(runCatching { CompressQueue.originalTrashed(kept, 3) }.isFailure)
        assertTrue(runCatching { CompressQueue.originalTrashed(job(JobState.FAILED), 3) }.isFailure)
    }

    @Test fun invalidTransitionsAreRejected() {
        assertTrue(runCatching { CompressQueue.start(job(JobState.RUNNING), 1) }.isFailure)
        assertTrue(runCatching { CompressQueue.finish(job(), JobOutcome.Done("u", 1), OriginalHandling.TRASH, 1) }.isFailure)
        assertTrue(runCatching { CompressQueue.outputCreated(job(), "u", 1) }.isFailure)
    }

    @Test fun nextStepHonoursModeQueueAndSpace() {
        assertEquals(NextStep.RUN, CompressQueue.nextStep(QueueMode.ACTIVE, hasQueued = true, hasRoom = true))
        assertEquals(NextStep.STOP_LOW_SPACE, CompressQueue.nextStep(QueueMode.ACTIVE, hasQueued = true, hasRoom = false))
        assertEquals(NextStep.FINISHED, CompressQueue.nextStep(QueueMode.ACTIVE, hasQueued = false, hasRoom = false))
        assertEquals(NextStep.STOP_PAUSED, CompressQueue.nextStep(QueueMode.PAUSED, hasQueued = true, hasRoom = true))
        assertEquals(NextStep.STOP_CANCELLED, CompressQueue.nextStep(QueueMode.CANCELLING, hasQueued = true, hasRoom = true))
        // Resumed after low space (mode set back to ACTIVE): runs again.
        assertEquals(NextStep.RUN, CompressQueue.nextStep(QueueMode.ACTIVE, hasQueued = true, hasRoom = true))
    }
}

/** The per-item pipeline with a fake backend: every failure path cleans up what it created and nothing else. */
class CompressionPipelineTest {

    private val job = CompressJobEntity(
        id = 1, mediaId = 10, mediaType = MediaType.VIDEO, uri = "content://m/10", displayName = "v.mp4",
        originalSizeBytes = 1_000, originalModifiedSeconds = 5, preset = "balanced", maxDimension = "original",
        state = JobState.RUNNING, estimatedBytes = 400, attempts = 1, createdAtMillis = 0, updatedAtMillis = 0,
    )

    private val expectation = OutputExpectation(isVideo = true, displayWidth = 1280, displayHeight = 720, durationMillis = 10_000, hasAudio = true)
    private fun probe(size: Long) = OutputProbe(size, true, 1280, 720, 10_000, hasVideo = true, hasAudio = true)

    private inner class Fake : CompressionBackend {
        var source: SourceInfo? = SourceInfo("content://m/10", "v.mp4", "DCIM/Camera/", "video/mp4", 1_000, 5, 1L, isVideo = true)
        var originalAccess = true
        var plan: Plan<PreparedPlan> = Plan.Go(PreparedPlan(expectation = expectation, extension = "mp4", mimeType = "video/mp4", relativePath = "DCIM/Camera/", displayName = "v_compressed.mp4"))
        var encodeResult: EncodeResult = EncodeResult.Ok()
        var encodeGate: CompletableDeferred<Unit>? = null
        var scratchSize = 400L
        var writtenSize: Long? = null
        var writeFails = false
        var folderRefuses = false
        val calls = mutableListOf<String>()
        /** Scratch size per encode, by quality (photo ladders); falls back to [scratchSize]. */
        var sizeByQuality: Map<Int, Long> = emptyMap()
        /** Gate verdicts, one per comparison in order; the last one repeats. */
        var verdicts: List<SimilarityVerdict> = listOf(SimilarityVerdict.Match(SimilarityTestReports.match))
        val encodedQualities = mutableListOf<Int>()
        private var lastQuality: Int? = null
        private var compares = 0

        override suspend fun source(job: CompressJobEntity) = source
        override fun hasOriginalAccess() = originalAccess
        override suspend fun prepare(job: CompressJobEntity, source: SourceInfo) = plan.also { calls += "prepare" }
        override fun createScratch(job: CompressJobEntity, plan: PreparedPlan) = ScratchRef("/cache/compress/job-1.mp4").also { calls += "scratch" }
        override suspend fun encode(source: SourceInfo, plan: PreparedPlan, scratch: ScratchRef, onProgress: (Float) -> Unit): EncodeResult {
            calls += "encode"
            plan.photo?.let { encodedQualities += it.quality; lastQuality = it.quality }
            onProgress(0.3f)
            encodeGate?.await()
            return encodeResult
        }
        private fun currentSize() = lastQuality?.let { sizeByQuality[it] } ?: scratchSize
        var probeDurationMillis = 10_000L
        override suspend fun probeScratch(scratch: ScratchRef, plan: PreparedPlan) = probe(currentSize()).copy(durationMillis = probeDurationMillis)
        override suspend fun compareWithOriginal(source: SourceInfo, plan: PreparedPlan, scratch: ScratchRef, onProgress: (Float) -> Unit): SimilarityVerdict {
            calls += "compare"
            onProgress(0.9f)
            return verdicts[minOf(compares++, verdicts.lastIndex)]
        }
        /** Content checks (stills): results for the scratch file and the written copy. */
        var scratchContentOk = true
        var outputContentOk = true
        override suspend fun verifyScratchContent(source: SourceInfo, plan: PreparedPlan, scratch: ScratchRef): Boolean {
            if (plan.still == null) return true
            calls += "checkScratch"
            return scratchContentOk
        }
        override suspend fun verifyOutputContent(source: SourceInfo, plan: PreparedPlan, output: OutputRef): Boolean {
            if (plan.still == null) return true
            calls += "checkOutput"
            return outputContentOk
        }
        override suspend fun createOutput(source: SourceInfo, plan: PreparedPlan) = if (folderRefuses) null else OutputRef("content://out/99").also { calls += "create" }
        override suspend fun writeOutput(output: OutputRef, scratch: ScratchRef) {
            calls += "write"
            if (writeFails) throw IOException("disk full")
        }
        override suspend fun probeOutput(output: OutputRef, plan: PreparedPlan) = probe(writtenSize ?: currentSize()).copy(durationMillis = probeDurationMillis)
        override suspend fun publishOutput(output: OutputRef, source: SourceInfo) { calls += "publish" }
        override suspend fun discardOutput(output: OutputRef) { calls += "discard" }
        override fun deleteScratch(scratch: ScratchRef) { calls += "deleteScratch" }
    }

    private fun pipeline(fake: Fake, created: MutableList<String> = mutableListOf()) = CompressionPipeline(fake) { created += it.uri }

    @Test fun successPublishesAfterVerifyingAndRemovesOnlyTheScratchFile() = runTest {
        val fake = Fake()
        val created = mutableListOf<String>()
        assertEquals(JobOutcome.Done("content://out/99", 400), pipeline(fake, created).run(job))
        assertEquals(listOf("prepare", "scratch", "encode", "create", "write", "publish", "deleteScratch"), fake.calls)
        assertEquals(listOf("content://out/99"), created) // recorded before writing
    }

    @Test fun changedGoneOrNoLocationAccessSkipBeforeAnythingIsCreated() = runTest {
        val changed = Fake().apply { source = source!!.copy(sizeBytes = 999) }
        assertEquals(JobOutcome.Skipped(SkipReason.CHANGED), pipeline(changed).run(job))
        val gone = Fake().apply { source = null }
        assertEquals(JobOutcome.Skipped(SkipReason.GONE), pipeline(gone).run(job))
        val noLocation = Fake().apply { originalAccess = false }
        assertEquals(JobOutcome.Skipped(SkipReason.NEEDS_LOCATION_ACCESS), pipeline(noLocation).run(job))
        listOf(changed, gone, noLocation).forEach { assertTrue(it.calls.isEmpty()) }
    }

    @Test fun encoderFailureOrSkipRemovesTheScratchFileOnly() = runTest {
        val failed = Fake().apply { encodeResult = EncodeResult.Failed(FailReason.ENCODER_ERROR) }
        assertEquals(JobOutcome.Failed(FailReason.ENCODER_ERROR), pipeline(failed).run(job))
        assertEquals(listOf("prepare", "scratch", "encode", "deleteScratch"), failed.calls)
        val hdr = Fake().apply { encodeResult = EncodeResult.Skipped(SkipReason.HDR_UNSUPPORTED) }
        assertEquals(JobOutcome.Skipped(SkipReason.HDR_UNSUPPORTED), pipeline(hdr).run(job))
        assertFalse("create" in hdr.calls)
    }

    @Test fun largerOrBarelySmallerResultsAreDiscardedBeforeAnyMediaItemExists() = runTest {
        val larger = Fake().apply { scratchSize = 1_200 }
        assertEquals(JobOutcome.Skipped(SkipReason.RESULT_NOT_SMALLER), pipeline(larger).run(job))
        val barely = Fake().apply { scratchSize = 950 }
        assertEquals(JobOutcome.Skipped(SkipReason.RESULT_NOT_SMALLER), pipeline(barely).run(job))
        listOf(larger, barely).forEach {
            assertFalse("create" in it.calls)
            assertEquals("deleteScratch", it.calls.last())
        }
    }

    @Test fun anUnverifiableScratchOutputFails() = runTest {
        val wrongDuration = Fake().apply { encodeResult = EncodeResult.Ok(expectation.copy(durationMillis = 20_000)) }
        assertEquals(JobOutcome.Failed(FailReason.VERIFICATION_FAILED), pipeline(wrongDuration).run(job))
        assertFalse("create" in wrongDuration.calls)
    }

    @Test fun aBadCopyOrWriteErrorDiscardsThePendingOutput() = runTest {
        val truncated = Fake().apply { writtenSize = 300 }
        assertEquals(JobOutcome.Failed(FailReason.VERIFICATION_FAILED), pipeline(truncated).run(job))
        assertEquals(listOf("prepare", "scratch", "encode", "create", "write", "discard", "deleteScratch"), truncated.calls)
        val diskFull = Fake().apply { writeFails = true }
        assertEquals(JobOutcome.Failed(FailReason.WRITE_FAILED), pipeline(diskFull).run(job))
        assertTrue("discard" in diskFull.calls)
        assertFalse("publish" in diskFull.calls)
    }

    @Test fun aRefusedFolderSkips() = runTest {
        val fake = Fake().apply { folderRefuses = true }
        assertEquals(JobOutcome.Skipped(SkipReason.FOLDER_NOT_WRITABLE), pipeline(fake).run(job))
    }

    @Test fun cancellingMidEncodeCleansUpAndRethrows() = runTest {
        val fake = Fake().apply { encodeGate = CompletableDeferred() }
        val run = async { pipeline(fake).run(job) }
        yield()
        assertTrue("encode" in fake.calls)
        run.cancel()
        val error = runCatching { run.await() }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertEquals("deleteScratch", fake.calls.last())
        assertFalse("create" in fake.calls)
        assertFalse("publish" in fake.calls)
    }

    // --- "Looks identical": quality ladder and similarity gate ---------------------------------------------------

    private val photoExpectation = OutputExpectation(isVideo = false, displayWidth = 1280, displayHeight = 720)

    /** A photo plan on the "Looks identical" ladder (92, 95, 97), or a single unchecked JPEG encode. */
    private fun photoPlan(checked: Boolean = true): Plan<PreparedPlan> {
        val ladder = if (checked) PhotoMath.IDENTICAL_QUALITY_LADDER else listOf(85)
        val photo = PhotoPlan(Dimensions(1280, 720), ladder.first(), 500, ladder, checkedAgainstOriginal = checked)
        return Plan.Go(PreparedPlan(photo = photo, expectation = photoExpectation, extension = "jpg", mimeType = "image/jpeg", relativePath = "DCIM/Camera/", displayName = "p_compressed.jpg"))
    }

    private fun photoFake(checked: Boolean = true) = Fake().apply { plan = photoPlan(checked) }

    private val mismatch = SimilarityVerdict.Mismatch(SimilarityTestReports.mismatch)
    private val match = SimilarityVerdict.Match(SimilarityTestReports.match)

    @Test fun aMatchingFirstRungIsPublishedAfterTheGate() = runTest {
        val fake = photoFake()
        assertEquals(JobOutcome.Done("content://out/99", 400), pipeline(fake).run(job))
        assertEquals(listOf(92), fake.encodedQualities)
        assertEquals(listOf("prepare", "scratch", "encode", "compare", "create", "write", "publish", "deleteScratch"), fake.calls)
    }

    @Test fun aMismatchStepsQualityUpAndPublishesTheFirstMatch() = runTest {
        val fake = photoFake().apply { verdicts = listOf(mismatch, match); sizeByQuality = mapOf(92 to 600L, 95 to 700L) }
        assertEquals(JobOutcome.Done("content://out/99", 700), pipeline(fake).run(job))
        assertEquals(listOf(92, 95), fake.encodedQualities)
        assertEquals(1, fake.calls.count { it == "publish" })
    }

    @Test fun theLadderStepsUpAtMostTwiceThenSkipsWithTheOriginalUntouched() = runTest {
        val fake = photoFake().apply { verdicts = listOf(mismatch) }
        assertEquals(JobOutcome.Skipped(SkipReason.NOT_IDENTICAL), pipeline(fake).run(job))
        assertEquals(listOf(92, 95, 97), fake.encodedQualities)
        assertEquals(3, fake.calls.count { it == "compare" })
        assertFalse("create" in fake.calls)
        assertFalse("publish" in fake.calls)
        assertEquals("deleteScratch", fake.calls.last())
    }

    @Test fun aRungThatIsNotSmallerEndsTheLadderInsteadOfLoweringTheBar() = runTest {
        // 92 does not match; 95 matches but is only 5% smaller: higher rungs would be bigger still.
        val fake = photoFake().apply { verdicts = listOf(mismatch, match); sizeByQuality = mapOf(92 to 800L, 95 to 950L) }
        assertEquals(JobOutcome.Skipped(SkipReason.RESULT_NOT_SMALLER), pipeline(fake).run(job))
        assertEquals(listOf(92, 95), fake.encodedQualities)
        assertEquals(1, fake.calls.count { it == "compare" }) // the too-large 95 is never even compared
        assertFalse("create" in fake.calls)
    }

    @Test fun aComparisonThatCannotRunFailsWithoutPublishing() = runTest {
        val fake = photoFake().apply { verdicts = listOf(SimilarityVerdict.Unavailable) }
        assertEquals(JobOutcome.Failed(FailReason.VERIFICATION_FAILED), pipeline(fake).run(job))
        assertEquals(listOf(92), fake.encodedQualities)
        assertFalse("create" in fake.calls)
    }

    @Test fun anOutputThatFailedTheGateIsNeverPublished() = runTest {
        val failing = listOf(
            listOf(mismatch),
            listOf(SimilarityVerdict.Unavailable),
            listOf(mismatch, mismatch, SimilarityVerdict.Unavailable),
            listOf(mismatch, SimilarityVerdict.Unavailable),
        )
        for (verdicts in failing) {
            val fake = photoFake().apply { this.verdicts = verdicts }
            val outcome = pipeline(fake).run(job)
            assertFalse("$verdicts -> $outcome", outcome is JobOutcome.Done)
            assertFalse("create" in fake.calls)
            assertFalse("write" in fake.calls)
            assertFalse("publish" in fake.calls)
            assertEquals("deleteScratch", fake.calls.last())
        }
    }

    @Test fun uncheckedPresetsEncodeOnceWithoutTheGate() = runTest {
        val fake = photoFake(checked = false).apply { verdicts = listOf(mismatch) }
        assertEquals(JobOutcome.Done("content://out/99", 400), pipeline(fake).run(job))
        assertEquals(listOf(85), fake.encodedQualities)
        assertFalse("compare" in fake.calls)
    }

    @Test fun progressOnlyMovesForwardAcrossRungs() = runTest {
        val fake = photoFake().apply { verdicts = listOf(mismatch, mismatch, match) }
        val seen = mutableListOf<Float>()
        pipeline(fake).run(job) { seen += it }
        assertEquals(listOf(0.3f, 0.9f), seen)
    }

    // --- Job kinds: motion photo to still, trim ------------------------------------------------------------------

    private val stillLayout = MotionLayout(MotionFormat.MOTION_PHOTO_V1, 1_000, 960, 960, 10, ByteArray(20), emptyList())

    private fun stillFake() = Fake().apply {
        plan = Plan.Go(
            PreparedPlan(
                still = StillPlan(stillLayout),
                expectation = photoExpectation,
                keepRule = KeepRule.SMALLER,
                extension = "jpg",
                mimeType = "image/jpeg",
                relativePath = "DCIM/Camera/",
                displayName = "p_still.jpg",
            ),
        )
        scratchSize = 960
    }

    @Test fun aStillIsKeptForAnySavingAndCheckedByteForByteBeforeAndAfterCopying() = runTest {
        val fake = stillFake()
        // Only 4% smaller: a compression would be dropped, a still (nothing re-encoded) is kept.
        assertEquals(JobOutcome.Done("content://out/99", 960), pipeline(fake).run(job))
        assertEquals(listOf("prepare", "scratch", "encode", "checkScratch", "create", "write", "checkOutput", "publish", "deleteScratch"), fake.calls)
        assertFalse("compare" in fake.calls) // no similarity gate: the pixels are not re-encoded
    }

    @Test fun aStillWhoseBytesDifferIsNeverPublished() = runTest {
        val scratch = stillFake().apply { scratchContentOk = false }
        assertEquals(JobOutcome.Failed(FailReason.VERIFICATION_FAILED), pipeline(scratch).run(job))
        assertFalse("create" in scratch.calls)
        val copy = stillFake().apply { outputContentOk = false }
        assertEquals(JobOutcome.Failed(FailReason.VERIFICATION_FAILED), pipeline(copy).run(job))
        assertTrue("discard" in copy.calls)
        assertFalse("publish" in copy.calls)
        // Not smaller at all: dropped before any media item exists.
        val same = stillFake().apply { scratchSize = 1_000 }
        assertEquals(JobOutcome.Skipped(SkipReason.RESULT_NOT_SMALLER), pipeline(same).run(job))
        assertFalse("create" in same.calls)
    }

    private fun trimFake(reencoded: Boolean = false) = Fake().apply {
        val trimExpectation = expectation.copy(durationMillis = 4_000)
        plan = Plan.Go(
            PreparedPlan(
                trim = TrimPlan(2_000, 6_000, 8_000_000, HdrHandling.NONE, 400),
                expectation = trimExpectation,
                keepRule = KeepRule.ANY,
                extension = "mp4",
                mimeType = "video/mp4",
                relativePath = "DCIM/Camera/",
                displayName = "v_trimmed.mp4",
            ),
        )
        encodeResult = EncodeResult.Ok(trimExpectation, reencoded = reencoded)
        probeDurationMillis = 4_050
    }

    @Test fun aTrimIsKeptWhateverItsSizeAndReportsAReEncode() = runTest {
        // A trim is a content change the user chose: kept even when barely smaller.
        val barely = trimFake().apply { scratchSize = 990 }
        assertEquals(JobOutcome.Done("content://out/99", 990), pipeline(barely).run(job))
        val reencoded = trimFake(reencoded = true)
        assertEquals(JobOutcome.Done("content://out/99", 400, reencoded = true), pipeline(reencoded).run(job))
    }

    @Test fun aTrimWithTheWrongDurationFails() = runTest {
        // The probe reports the full 10 s: the cut did not happen.
        val fake = trimFake().apply { probeDurationMillis = 10_000 }
        assertEquals(JobOutcome.Failed(FailReason.VERIFICATION_FAILED), pipeline(fake).run(job))
        assertFalse("create" in fake.calls)
    }

    @Test fun attemptsFollowTheLadder() {
        val prepared = (photoPlan() as Plan.Go).plan
        assertEquals(listOf(92, 95, 97), prepared.attempts().map { it.photo!!.quality })
        assertEquals(1, PreparedPlan(expectation = expectation, extension = "mp4", mimeType = "video/mp4", relativePath = "DCIM/", displayName = "v").attempts().size)
    }
}

/** Fixed reports for fakes. */
object SimilarityTestReports {
    val match = Similarity.Report(1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 0.0, 0.0, 0.0, 0.0)
    val mismatch = match.copy(meanLuma = 0.9, worstTileLuma = 0.8)
}
