package app.slidetodelete.data.compress

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.Mp4LocationData
import androidx.media3.container.Mp4TimestampData
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.EncoderUtil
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

/** Metadata carried from the original into the copy's MP4 container. */
data class VideoMetadata(
    /** Epoch millis; written as the MP4 creation time so galleries keep the item's place. */
    val creationTimeMillis: Long?,
    /** Latitude and longitude from the original (unredacted) file. */
    val location: Pair<Float, Float>?,
)

/**
 * Re-encodes videos with Media3 Transformer: HEVC (H.264 when the device has no HEVC encoder), the planned
 * bitrate and optional short-side cap, audio passed through when the muxer accepts it (Transformer only re-encodes
 * audio it cannot copy), rotation kept by Transformer, and the original's creation time and location written into
 * the new container. HDR is kept, or tone-mapped to SDR, as planned; Transformer falling back to anything that
 * would show HDR as washed-out SDR cancels the export instead.
 */
@OptIn(UnstableApi::class)
@Singleton
class VideoEncoder @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val hevcAvailable: Boolean by lazy {
        runCatching { EncoderUtil.getSupportedEncoders(MimeTypes.VIDEO_H265).isNotEmpty() }.getOrDefault(false)
    }

    /** What this device can do for [info]. */
    fun capabilities(info: VideoInfo): EncoderCapabilities {
        val hdr = info.source.isHdr
        val colorInfo = if (hdr) colorInfo(info) else null
        return EncoderCapabilities(
            hevc = hevcAvailable,
            hevcHdr = hdr && colorInfo != null && runCatching {
                EncoderUtil.getSupportedEncodersForHdrEditing(MimeTypes.VIDEO_H265, colorInfo).isNotEmpty()
            }.getOrDefault(false),
            toneMapOpenGl = hdr && runCatching { GlUtil.isYuvTargetExtensionSupported() }.getOrDefault(false),
            toneMapMediaCodec = hdr && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
        )
    }

    /** Encodes [input] to [outputPath]. Cancelling the coroutine cancels the export; the caller removes the file. */
    suspend fun encode(
        input: Uri,
        plan: VideoPlan,
        metadata: VideoMetadata,
        expectation: OutputExpectation,
        outputPath: String,
        onProgress: (Float) -> Unit,
    ): EncodeResult = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            var hdrApplied = plan.hdr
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
                    if (cont.isActive) cont.resume(EncodeResult.Ok(expectation.copy(hdr = hdrApplied)))
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    handler.removeCallbacks(poll)
                    if (!cont.isActive) return
                    cont.resume(
                        when {
                            refusedFallback -> EncodeResult.Skipped(SkipReason.HDR_UNSUPPORTED)
                            plan.hdr != HdrHandling.NONE && exportException.errorCode in FORMAT_ERRORS ->
                                EncodeResult.Skipped(SkipReason.HDR_UNSUPPORTED)
                            else -> EncodeResult.Failed(FailReason.ENCODER_ERROR)
                        },
                    )
                }

                override fun onFallbackApplied(
                    composition: Composition,
                    originalTransformationRequest: TransformationRequest,
                    fallbackTransformationRequest: TransformationRequest,
                ) {
                    when (fallbackTransformationRequest.hdrMode) {
                        Composition.HDR_MODE_KEEP_HDR -> hdrApplied = if (plan.hdr == HdrHandling.NONE) HdrHandling.NONE else HdrHandling.KEEP
                        Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL -> hdrApplied = HdrHandling.TONE_MAP_OPEN_GL
                        Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC -> hdrApplied = HdrHandling.TONE_MAP_MEDIACODEC
                        else -> if (plan.hdr != HdrHandling.NONE) {
                            // Interpreting HDR as SDR gives washed-out colours: never do that silently.
                            refusedFallback = true
                            transformer.cancel()
                            handler.removeCallbacks(poll)
                            if (cont.isActive) cont.resume(EncodeResult.Skipped(SkipReason.HDR_UNSUPPORTED))
                        }
                    }
                }
            }
            try {
                val encoderFactory = DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(plan.videoBitrate).build())
                    .setEnableFallback(true)
                    .build()
                val muxerFactory = InAppMp4Muxer.Factory { entries -> addMetadata(entries, metadata) }
                transformer = Transformer.Builder(context)
                    .setVideoMimeType(if (plan.codec == VideoCodec.HEVC) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
                    .setEncoderFactory(encoderFactory)
                    .setMuxerFactory(muxerFactory)
                    .addListener(listener)
                    .build()
                val effects = plan.shortSideCap?.let { Effects(emptyList(), listOf(Presentation.createForShortSide(it))) } ?: Effects.EMPTY
                val item = EditedMediaItem.Builder(MediaItem.fromUri(input)).setEffects(effects).build()
                val composition = Composition.Builder(EditedMediaItemSequence.Builder(item).build())
                    .setHdrMode(hdrMode(plan.hdr))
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

    private fun hdrMode(hdr: HdrHandling): Int = when (hdr) {
        HdrHandling.NONE, HdrHandling.KEEP -> Composition.HDR_MODE_KEEP_HDR
        HdrHandling.TONE_MAP_OPEN_GL -> Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL
        HdrHandling.TONE_MAP_MEDIACODEC -> Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC
    }

    private fun colorInfo(info: VideoInfo): ColorInfo? {
        val transfer = info.colorTransfer ?: return null
        return ColorInfo.Builder()
            .setColorTransfer(transfer)
            .setColorSpace(info.colorStandard ?: C.COLOR_SPACE_BT2020)
            .setColorRange(info.colorRange ?: C.COLOR_RANGE_LIMITED)
            .build()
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
