package app.slidetodelete.data.compress

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.Mp4LocationData
import androidx.media3.container.Mp4TimestampData
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.TransformationRequest
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Cuts a video to a range with Media3 Transformer (1.11.1) and `MediaItem.ClippingConfiguration`.
 *
 * Trim optimisation (`Transformer.Builder.experimentalSetTrimOptimizationEnabled`) is on: Transformer re-encodes only
 * the frames from the trim start to the next key frame and copies (transmuxes) everything after it, so the kept part
 * keeps its original quality. When the start already is a key frame nothing is re-encoded. When the two parts cannot
 * be stitched (encoder profile or level mismatch), or the file is not an MP4, Transformer drops that attempt and
 * re-encodes the whole range instead; that path is asked for the source's own bitrate and resolution (no compression
 * preset), and the job is marked as re-encoded so the result says so.
 *
 * The MP4 edit-list alternative (`experimentalSetMp4EditListTrimEnabled`, no re-encoding at all) is not used: players
 * that ignore edit lists would play from the key frame before the cut, i.e. show the part the user removed.
 *
 * HDR is kept as HDR; any fallback that would tone-map or show HDR as SDR cancels the trim (as in [VideoEncoder]).
 * Audio is kept. Creation time and location are written into the new container.
 */
@OptIn(UnstableApi::class, ExperimentalApi::class)
@Singleton
class VideoTrimmer @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    suspend fun trim(
        input: Uri,
        plan: TrimPlan,
        metadata: VideoMetadata,
        expectation: OutputExpectation,
        outputPath: String,
        onProgress: (Float) -> Unit,
    ): EncodeResult = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            var refusedFallback = false
            lateinit var transformer: Transformer
            val progress = ProgressHolder()
            val poll = object : Runnable {
                override fun run() {
                    if (!cont.isActive) return
                    if (transformer.getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(progress.progress / 100f)
                    handler.postDelayed(this, PROGRESS_INTERVAL_MILLIS)
                }
            }
            val listener = object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    handler.removeCallbacks(poll)
                    if (cont.isActive) cont.resume(EncodeResult.Ok(expectation, reencoded = TrimOutcome.reencoded(exportResult.optimizationResult, exportResult.videoEncoderName != null)))
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    handler.removeCallbacks(poll)
                    if (!cont.isActive) return
                    cont.resume(
                        when {
                            refusedFallback -> EncodeResult.Skipped(SkipReason.HDR_UNSUPPORTED)
                            plan.hdr != HdrHandling.NONE && exportException.errorCode in FORMAT_ERRORS -> EncodeResult.Skipped(SkipReason.HDR_UNSUPPORTED)
                            else -> EncodeResult.Failed(FailReason.ENCODER_ERROR)
                        },
                    )
                }

                override fun onFallbackApplied(
                    composition: Composition,
                    originalTransformationRequest: TransformationRequest,
                    fallbackTransformationRequest: TransformationRequest,
                ) {
                    if (plan.hdr != HdrHandling.NONE && fallbackTransformationRequest.hdrMode != Composition.HDR_MODE_KEEP_HDR) {
                        refusedFallback = true
                        transformer.cancel()
                        handler.removeCallbacks(poll)
                        if (cont.isActive) cont.resume(EncodeResult.Skipped(SkipReason.HDR_UNSUPPORTED))
                    }
                }
            }
            try {
                val settings = VideoEncoderSettings.Builder().apply { plan.videoBitrate?.let { setBitrate(it) } }.build()
                val encoderFactory = DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(settings)
                    .setEnableFallback(true)
                    .build()
                val muxerFactory = InAppMp4Muxer.Factory { entries -> addMetadata(entries, metadata) }
                transformer = Transformer.Builder(context)
                    .experimentalSetTrimOptimizationEnabled(true)
                    .setEncoderFactory(encoderFactory)
                    .setMuxerFactory(muxerFactory)
                    .addListener(listener)
                    .build()
                val clipping = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(plan.startMillis)
                    .setEndPositionMs(plan.endMillis)
                    .build()
                val item = EditedMediaItem.Builder(MediaItem.Builder().setUri(input).setClippingConfiguration(clipping).build()).build()
                val composition = Composition.Builder(EditedMediaItemSequence.Builder(item).build())
                    .setHdrMode(Composition.HDR_MODE_KEEP_HDR)
                    .build()
                transformer.start(composition, outputPath)
                handler.post(poll)
            } catch (_: RuntimeException) {
                handler.removeCallbacks(poll)
                if (cont.isActive) cont.resume(EncodeResult.Failed(FailReason.ENCODER_ERROR))
            }
            cont.invokeOnCancellation {
                handler.post {
                    handler.removeCallbacks(poll)
                    runCatching { transformer.cancel() }
                }
            }
        }
    }

    private fun addMetadata(entries: MutableSet<Metadata.Entry>, metadata: VideoMetadata) {
        val created = metadata.creationTimeMillis
        if (created != null && entries.none { it is Mp4TimestampData }) {
            val mp4Time = Mp4TimestampData.unixTimeToMp4TimeSeconds(created)
            entries.add(Mp4TimestampData(mp4Time, mp4Time))
        }
        val location = metadata.location
        if (location != null && entries.none { it is Mp4LocationData }) {
            entries.add(Mp4LocationData(location.first, location.second))
        }
    }

    private companion object {
        const val PROGRESS_INTERVAL_MILLIS = 500L
        val FORMAT_ERRORS = setOf(
            ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED,
            ExportException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED,
        )
    }
}

/** How a finished trim was made, from Transformer's export result (pure, so it is unit-tested). */
object TrimOutcome {
    /** ExportResult.OPTIMIZATION_* values of Media3 1.11.1 (copied so this stays plain Kotlin). */
    const val OPTIMIZATION_NONE = 0
    const val OPTIMIZATION_SUCCEEDED = 1
    const val OPTIMIZATION_ABANDONED_KEYFRAME_PLACEMENT_OPTIMAL_FOR_TRIM = 2

    /**
     * True when the whole kept range was re-encoded. A successful optimisation re-encodes at most the first group of
     * pictures; an abandoned one because the start was already a key frame copies everything. Otherwise the clip was
     * re-encoded exactly when a video encoder ran.
     */
    fun reencoded(optimizationResult: Int, videoEncoderUsed: Boolean): Boolean = when (optimizationResult) {
        OPTIMIZATION_SUCCEEDED, OPTIMIZATION_ABANDONED_KEYFRAME_PLACEMENT_OPTIMAL_FOR_TRIM -> false
        else -> videoEncoderUsed
    }
}
