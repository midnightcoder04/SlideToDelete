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

/** A plan ready to encode, with what its output must look like. */
data class PreparedPlan(
    val video: VideoPlan? = null,
    val photo: PhotoPlan? = null,
    val expectation: OutputExpectation,
    /** Output file extension and MIME type. */
    val extension: String,
    val mimeType: String,
    val relativePath: String,
    val displayName: String,
)

/** Opaque handles so the pipeline stays free of Android types. */
data class ScratchRef(val path: String)
data class OutputRef(val uri: String)

sealed interface EncodeResult {
    /**
     * [expectation] replaces the plan's when encoding legitimately changed it (an encoder falling back from keeping
     * HDR to tone-mapping, or a photo decoder reporting the exact size it produced).
     */
    data class Ok(val expectation: OutputExpectation? = null) : EncodeResult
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
 * is really smaller, create the pending media item (recorded via [onOutputCreated] before writing), copy, verify
 * the copy, publish. A failure or cancellation at any step removes what this run created (scratch file, pending
 * item) and leaves the original exactly as it was.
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
        val plan = when (val p = backend.prepare(job, source)) {
            is Plan.Skip -> return JobOutcome.Skipped(p.reason)
            is Plan.Go -> p.plan
        }
        val scratch = backend.createScratch(job, plan)
        try {
            val expectation = when (val encoded = backend.encode(source, plan, scratch, onProgress)) {
                is EncodeResult.Skipped -> return JobOutcome.Skipped(encoded.reason)
                is EncodeResult.Failed -> return JobOutcome.Failed(encoded.reason)
                is EncodeResult.Ok -> encoded.expectation ?: plan.expectation
            }
            val probe = backend.probeScratch(scratch, plan)
            if (OutputVerifier.verify(expectation, probe).isNotEmpty()) return JobOutcome.Failed(FailReason.VERIFICATION_FAILED)
            if (!CompressionPolicy.keepResult(source.sizeBytes, probe.sizeBytes)) return JobOutcome.Skipped(SkipReason.RESULT_NOT_SMALLER)

            val output = backend.createOutput(source, plan) ?: return JobOutcome.Skipped(SkipReason.FOLDER_NOT_WRITABLE)
            var published = false
            try {
                onOutputCreated(output)
                backend.writeOutput(output, scratch)
                val written = backend.probeOutput(output, plan)
                if (written.sizeBytes != probe.sizeBytes || OutputVerifier.verify(expectation, written).isNotEmpty()) {
                    return JobOutcome.Failed(FailReason.VERIFICATION_FAILED)
                }
                backend.publishOutput(output, source)
                published = true
                return JobOutcome.Done(output.uri, written.sizeBytes)
            } catch (_: IOException) {
                return JobOutcome.Failed(FailReason.WRITE_FAILED)
            } finally {
                if (!published) withContext(NonCancellable) { backend.discardOutput(output) }
            }
        } finally {
            withContext(NonCancellable) { backend.deleteScratch(scratch) }
        }
    }
}
