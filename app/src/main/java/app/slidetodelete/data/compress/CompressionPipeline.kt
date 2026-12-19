package app.slidetodelete.data.compress

import app.slidetodelete.data.db.CompressJobEntity
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.IOException

/** The original as MediaStore reports it right now. */
data class SourceInfo(
    val uri: String,
    val displayName: String,
    val relativePath: String?,
    val mimeType: String?,
    val sizeBytes: Long,
    val modifiedSeconds: Long,
    val dateTakenMillis: Long?,
    val isVideo: Boolean,
    /** MediaStore volume the original lives on; the copy goes to the same one. */
    val volumeName: String? = null,
)

/** A motion photo's still: the original's bytes up to the clip, with the XMP rewritten (see [MotionPhoto]). */
data class StillPlan(val layout: MotionLayout)

/**
 * A trim to `[startMillis, endMillis)` of the source. [videoBitrate] is the source's, for the parts that must be
 * re-encoded (the first group of pictures, or the whole clip when the device cannot keep the original frames).
 */
data class TrimPlan(val startMillis: Long, val endMillis: Long, val videoBitrate: Int?, val hdr: HdrHandling, val estimatedBytes: Long) {
    val lengthMillis: Long get() = endMillis - startMillis
}

/** How much smaller an output must be to be kept. */
enum class KeepRule {
    /** Compression: at least [CompressionPolicy.RESULT_MIN_SAVING_FRACTION] smaller. */
    MEANINGFULLY_SMALLER,

    /** Stills: any saving (nothing is re-encoded, so a small saving costs nothing). */
    SMALLER,

    /** Trims: the user chose the content; kept whatever its size. */
    ANY,
}

/** A plan ready to encode, with what its output must look like. */
data class PreparedPlan(
    val video: VideoPlan? = null,
    val photo: PhotoPlan? = null,
    val still: StillPlan? = null,
    val trim: TrimPlan? = null,
    val expectation: OutputExpectation,
    val keepRule: KeepRule = KeepRule.MEANINGFULLY_SMALLER,
    /** Output file extension and MIME type. */
    val extension: String,
    val mimeType: String,
    val relativePath: String,
    val displayName: String,
)

/** The attempts to make for this plan, in order: one per rung of a photo's quality ladder, otherwise just the plan. */
fun PreparedPlan.attempts(): List<PreparedPlan> =
    photo?.let { p -> p.ladder.map { q -> copy(photo = p.copy(quality = q)) } } ?: listOf(this)

/** The similarity gate's verdict on one encoded attempt. */
sealed interface SimilarityVerdict {
    data class Match(val report: Similarity.Report) : SimilarityVerdict
    data class Mismatch(val report: Similarity.Report) : SimilarityVerdict

    /** The comparison itself could not run (the output or original could not be decoded for it). */
    data object Unavailable : SimilarityVerdict
}

/** Opaque handles so the pipeline stays free of Android types. */
data class ScratchRef(val path: String)
data class OutputRef(val uri: String)

sealed interface EncodeResult {
    /**
     * [expectation] replaces the plan's when encoding legitimately changed it (an encoder falling back from keeping
     * HDR to tone-mapping, or a photo decoder reporting the exact size it produced).
     */
    data class Ok(val expectation: OutputExpectation? = null, val reencoded: Boolean = false) : EncodeResult
    data class Skipped(val reason: SkipReason) : EncodeResult
    data class Failed(val reason: FailReason) : EncodeResult
}

/**
 * Everything device-specific the pipeline needs. The Android implementation lives in [MediaCompressionBackend];
 * tests use a fake. Note what is *not* here: no operation can modify, move or delete an original. Originals are
 * only ever disposed of later, from the UI, through DeletionEngine.
 */
interface CompressionBackend {
    suspend fun source(job: CompressJobEntity): SourceInfo?
    fun hasOriginalAccess(): Boolean
    suspend fun prepare(job: CompressJobEntity, source: SourceInfo): Plan<PreparedPlan>
    fun createScratch(job: CompressJobEntity, plan: PreparedPlan): ScratchRef
    suspend fun encode(source: SourceInfo, plan: PreparedPlan, scratch: ScratchRef, onProgress: (Float) -> Unit): EncodeResult
    suspend fun probeScratch(scratch: ScratchRef, plan: PreparedPlan): OutputProbe

    /**
     * Compares the encoded scratch output with the original, decoded the same way as for encoding (orientation
     * applied, same size). Only called for plans whose photo is [PhotoPlan.checkedAgainstOriginal].
     */
    suspend fun compareWithOriginal(source: SourceInfo, plan: PreparedPlan, scratch: ScratchRef, onProgress: (Float) -> Unit): SimilarityVerdict

    /**
     * Checks the content of a scratch output against the original beyond what [OutputVerifier] covers. Stills: every
     * byte outside the rewritten XMP equals the original's and the file is no longer a motion photo. True for plans
     * without such a check.
     */
    suspend fun verifyScratchContent(source: SourceInfo, plan: PreparedPlan, scratch: ScratchRef): Boolean

    /** The same check on the copy written into the library, before it is published. */
    suspend fun verifyOutputContent(source: SourceInfo, plan: PreparedPlan, output: OutputRef): Boolean

    /** Inserts a new, pending media item for the output; null when the folder does not accept one. */
    suspend fun createOutput(source: SourceInfo, plan: PreparedPlan): OutputRef?

    /** Copies the verified scratch file into the pending item. */
    suspend fun writeOutput(output: OutputRef, scratch: ScratchRef)
    suspend fun probeOutput(output: OutputRef, plan: PreparedPlan): OutputProbe

    /** Makes the item visible (clears IS_PENDING) with the original's date taken, so gallery order is kept. */
    suspend fun publishOutput(output: OutputRef, source: SourceInfo)

    /** Removes a pending output this app created. Never called for anything else. */
    suspend fun discardOutput(output: OutputRef)
    fun deleteScratch(scratch: ScratchRef)
}

/**
 * Processes one queued item. Order of operations, each step only after the previous one succeeded:
 * re-check the original is unchanged, plan, encode to a private scratch file, verify the scratch output, check it
 * is really smaller ([PreparedPlan.keepRule]), check its content where the plan has such a check (stills), (photos
 * checked against the original:) pass the similarity gate, create the pending media item (recorded via
 * [onOutputCreated] before writing), copy, verify the copy (and its content), publish. Every job kind (compression,
 * motion photo to still, trim) takes this same path. A failure or cancellation at any
 * step removes what this run created (scratch file, pending item) and leaves the original exactly as it was.
 *
 * Photo plans with a quality ladder encode again at the next quality when the gate says the copy does not match,
 * at most [PhotoPlan.ladder] times; if the last rung still fails the item is skipped ([SkipReason.NOT_IDENTICAL]).
 * The bar is never lowered to get a saving: a rung that is not at least 10% smaller ends the ladder, because higher
 * qualities only get bigger.
 */
class CompressionPipeline(
    private val backend: CompressionBackend,
    private val onOutputCreated: suspend (OutputRef) -> Unit,
) {
    suspend fun run(job: CompressJobEntity, onProgress: (Float) -> Unit = {}): JobOutcome {
        val source = backend.source(job) ?: return JobOutcome.Skipped(SkipReason.GONE)
        if (source.sizeBytes != job.originalSizeBytes || source.modifiedSeconds != job.originalModifiedSeconds) {
            return JobOutcome.Skipped(SkipReason.CHANGED)
        }
        // Without original bytes the copy would silently lose its GPS data.
        if (!backend.hasOriginalAccess()) return JobOutcome.Skipped(SkipReason.NEEDS_LOCATION_ACCESS)
        val prepared = when (val p = backend.prepare(job, source)) {
            is Plan.Skip -> return JobOutcome.Skipped(p.reason)
            is Plan.Go -> p.plan
        }
        // Progress only moves forward, also when a photo is encoded again at a higher quality.
        var shown = 0f
        val progress: (Float) -> Unit = { f -> if (f > shown) { shown = f; onProgress(f) } }
        val scratch = backend.createScratch(job, prepared)
        try {
            val accepted = when (val r = encodeAndCheck(source, prepared, scratch, progress)) {
                is Attempt.Stop -> return r.outcome
                is Attempt.Accepted -> r
            }
            val plan = accepted.plan
            val expectation = accepted.expectation
            val probe = accepted.probe

            val output = backend.createOutput(source, plan) ?: return JobOutcome.Skipped(SkipReason.FOLDER_NOT_WRITABLE)
            var published = false
            try {
                onOutputCreated(output)
                backend.writeOutput(output, scratch)
                val written = backend.probeOutput(output, plan)
                if (written.sizeBytes != probe.sizeBytes || OutputVerifier.verify(expectation, written).isNotEmpty()) {
                    return JobOutcome.Failed(FailReason.VERIFICATION_FAILED)
                }
                if (!backend.verifyOutputContent(source, plan, output)) return JobOutcome.Failed(FailReason.VERIFICATION_FAILED)
                backend.publishOutput(output, source)
                published = true
                return JobOutcome.Done(output.uri, written.sizeBytes, accepted.reencoded)
            } catch (_: IOException) {
                return JobOutcome.Failed(FailReason.WRITE_FAILED)
            } finally {
                if (!published) withContext(NonCancellable) { backend.discardOutput(output) }
            }
        } finally {
            withContext(NonCancellable) { backend.deleteScratch(scratch) }
        }
    }

    private sealed interface Attempt {
        data class Accepted(val plan: PreparedPlan, val expectation: OutputExpectation, val probe: OutputProbe, val reencoded: Boolean = false) : Attempt
        data class Stop(val outcome: JobOutcome) : Attempt
    }

    /** Encodes each rung into [scratch] until one is verified, smaller and (when required) matches the original. */
    private suspend fun encodeAndCheck(source: SourceInfo, prepared: PreparedPlan, scratch: ScratchRef, onProgress: (Float) -> Unit): Attempt {
        val attempts = prepared.attempts()
        for ((index, plan) in attempts.withIndex()) {
            val encoded = when (val e = backend.encode(source, plan, scratch, onProgress)) {
                is EncodeResult.Skipped -> return Attempt.Stop(JobOutcome.Skipped(e.reason))
                is EncodeResult.Failed -> return Attempt.Stop(JobOutcome.Failed(e.reason))
                is EncodeResult.Ok -> e
            }
            val expectation = encoded.expectation ?: plan.expectation
            val probe = backend.probeScratch(scratch, plan)
            if (OutputVerifier.verify(expectation, probe).isNotEmpty()) return Attempt.Stop(JobOutcome.Failed(FailReason.VERIFICATION_FAILED))
            if (!CompressionPolicy.keepResult(source.sizeBytes, probe.sizeBytes, plan.keepRule)) {
                return Attempt.Stop(JobOutcome.Skipped(SkipReason.RESULT_NOT_SMALLER))
            }
            if (!backend.verifyScratchContent(source, plan, scratch)) return Attempt.Stop(JobOutcome.Failed(FailReason.VERIFICATION_FAILED))
            if (plan.photo?.checkedAgainstOriginal != true) return Attempt.Accepted(plan, expectation, probe, encoded.reencoded)
            when (backend.compareWithOriginal(source, plan, scratch, onProgress)) {
                is SimilarityVerdict.Match -> return Attempt.Accepted(plan, expectation, probe)
                SimilarityVerdict.Unavailable -> return Attempt.Stop(JobOutcome.Failed(FailReason.VERIFICATION_FAILED))
                is SimilarityVerdict.Mismatch -> if (index == attempts.lastIndex) return Attempt.Stop(JobOutcome.Skipped(SkipReason.NOT_IDENTICAL))
            }
        }
        return Attempt.Stop(JobOutcome.Failed(FailReason.UNEXPECTED)) // An empty ladder; plans never have one.
    }
}
