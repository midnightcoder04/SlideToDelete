package app.slidetodelete.data.compress

import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToLong

class CompressionMathTest {

    private val caps = EncoderCapabilities(hevc = true)

    /** A 60 s 4K phone video at about 48 Mbit/s. */
    private val uhd = VideoSource(sizeBytes = 360_000_000, width = 3840, height = 2160, durationMillis = 60_000, frameRate = 30f, hasAudio = true, audioBitrate = 256_000)

    // --- Target resolution ----------------------------------------------------------------------------

    @Test fun presetsCapTheShortSideAndKeepAspect() {
        assertEquals(Dimensions(3840, 2160), VideoMath.targetDimensions(3840, 2160, VideoPreset.BALANCED))
        assertEquals(Dimensions(1920, 1080), VideoMath.targetDimensions(3840, 2160, VideoPreset.SMALLER))
        assertEquals(Dimensions(1280, 720), VideoMath.targetDimensions(3840, 2160, VideoPreset.SMALLEST))
        // Portrait: the short side is the width.
        assertEquals(Dimensions(720, 1280), VideoMath.targetDimensions(2160, 3840, VideoPreset.SMALLEST))
    }

    @Test fun neverUpscalesAndKeepsSidesEven() {
        assertEquals(Dimensions(1280, 720), VideoMath.targetDimensions(1280, 720, VideoPreset.SMALLER))
        assertEquals(Dimensions(640, 360), VideoMath.targetDimensions(640, 360, VideoPreset.SMALLEST))
        val odd = VideoMath.targetDimensions(1921, 1081, VideoPreset.SMALLEST)
        assertEquals(0, odd.width % 2)
        assertEquals(0, odd.height % 2)
        assertEquals(720, odd.shortSide)
    }

    // --- Bitrate -------------------------------------------------------------------------------------

    @Test fun bitrateFollowsPixelsFramesAndCodec() {
        val target = Dimensions(1920, 1080)
        val source = uhd.copy(videoBitrate = 100_000_000) // high source bitrate: the model decides
        val hevc = VideoMath.targetVideoBitrate(source, target, VideoPreset.SMALLER, VideoCodec.HEVC)
        assertEquals((1920 * 1080 * 30 * 0.065).toInt(), hevc)
        val h264 = VideoMath.targetVideoBitrate(source, target, VideoPreset.SMALLER, VideoCodec.H264)
        assertEquals((hevc * VideoMath.H264_FACTOR).toInt().toDouble(), h264.toDouble(), 2.0)
    }

    @Test fun bitrateIsCappedRelativeToAnEfficientSourceAndHasAFloor() {
        val efficient = uhd.copy(videoBitrate = 4_000_000)
        val br = VideoMath.targetVideoBitrate(efficient, Dimensions(3840, 2160), VideoPreset.BALANCED, VideoCodec.HEVC)
        assertEquals((4_000_000 * VideoPreset.BALANCED.maxSourceFraction).toInt(), br)
        val tiny = VideoSource(sizeBytes = 1_000_000, width = 320, height = 240, durationMillis = 60_000, videoBitrate = 200_000)
        assertEquals(VideoMath.MIN_VIDEO_BITRATE, VideoMath.targetVideoBitrate(tiny, Dimensions(320, 240), VideoPreset.SMALLEST, VideoCodec.HEVC))
    }

    @Test fun sourceVideoBitrateIsDerivedFromSizeWhenNotStated() {
        // 360 MB over 60 s = 48 Mbit/s total, minus 256 kbit/s audio.
        assertEquals(48_000_000.0 - 256_000, VideoMath.sourceVideoBitrate(uhd)!!, 1.0)
        assertNull(VideoMath.sourceVideoBitrate(uhd.copy(durationMillis = 0)))
    }

    @Test fun frameRateIsClampedAndDefaulted() {
        val target = Dimensions(1280, 720)
        val noFps = VideoMath.targetVideoBitrate(uhd.copy(frameRate = null, videoBitrate = 100_000_000), target, VideoPreset.SMALLEST, VideoCodec.HEVC)
        val fps30 = VideoMath.targetVideoBitrate(uhd.copy(frameRate = 30f, videoBitrate = 100_000_000), target, VideoPreset.SMALLEST, VideoCodec.HEVC)
        val fps240 = VideoMath.targetVideoBitrate(uhd.copy(frameRate = 240f, videoBitrate = 100_000_000), target, VideoPreset.SMALLEST, VideoCodec.HEVC)
        val fps60 = VideoMath.targetVideoBitrate(uhd.copy(frameRate = 60f, videoBitrate = 100_000_000), target, VideoPreset.SMALLEST, VideoCodec.HEVC)
        assertEquals(fps30, noFps)
        assertEquals(fps60, fps240)
    }

    // --- Estimates and plans --------------------------------------------------------------------------

    @Test fun estimateIsBitrateTimesDurationPlusOverhead() {
        val expected = (2_000_000 * VideoMath.ENCODER_OVERSHOOT + 128_000) * 10 / 8 * VideoMath.CONTAINER_OVERHEAD
        assertEquals(Math.round(expected), VideoMath.estimateBytes(2_000_000, 128_000, 10_000))
    }

    @Test fun estimateIsNotBelowWhatTheEncoderDeliveredOnDevice() {
        // Measured: 1080p, 12 s, 16 Mbit/s H.264 source of 24.3 MB came out at 9.2 MB as HEVC (Balanced).
        val source = VideoSource(sizeBytes = 24_300_000, width = 1920, height = 1080, durationMillis = 12_000)
        val plan = (VideoMath.plan(source, VideoPreset.BALANCED, caps) as Plan.Go).plan
        assertTrue("estimate ${plan.estimatedBytes}", plan.estimatedBytes >= 9_000_000)
        assertTrue("estimate ${plan.estimatedBytes}", plan.estimatedBytes <= 10_500_000)
    }

    @Test fun planPicksCodecAndProducesAMeaningfullySmallerEstimate() {
        val plan = (VideoMath.plan(uhd, VideoPreset.SMALLER, caps) as Plan.Go).plan
        assertEquals(VideoCodec.HEVC, plan.codec)
        assertEquals(1080, plan.shortSideCap)
        assertEquals(256_000, plan.audioBitrate)
        assertTrue(plan.estimatedBytes < uhd.sizeBytes * 0.8)
        val h264 = (VideoMath.plan(uhd, VideoPreset.SMALLER, EncoderCapabilities(hevc = false)) as Plan.Go).plan
        assertEquals(VideoCodec.H264, h264.codec)
        assertTrue(h264.estimatedBytes > plan.estimatedBytes)
        assertNull((VideoMath.plan(uhd, VideoPreset.BALANCED, caps) as Plan.Go).plan.shortSideCap)
    }

    @Test fun alreadyEfficientOrUnreadableVideosAreSkipped() {
        // 720p at 1.5 Mbit/s: Smallest cannot save 20% (floor and source cap) and 2 MB.
        val small = VideoSource(sizeBytes = 2_000_000, width = 1280, height = 720, durationMillis = 10_000, videoBitrate = 1_500_000)
        assertEquals(Plan.Skip(SkipReason.NOT_WORTH_IT), VideoMath.plan(small, VideoPreset.SMALLEST, caps))
        assertEquals(Plan.Skip(SkipReason.UNREADABLE), VideoMath.plan(uhd.copy(durationMillis = 0), VideoPreset.SMALLER, caps))
        assertEquals(Plan.Skip(SkipReason.UNREADABLE), VideoMath.plan(uhd.copy(width = 0), VideoPreset.SMALLER, caps))
    }

    // --- HDR --------------------------------------------------------------------------------------------

    @Test fun hdrIsKeptWhenPossibleOtherwiseToneMappedNeverSilentlyDropped() {
        val hdr = uhd.copy(isHdr = true)
        assertEquals(HdrHandling.NONE, VideoMath.hdrHandling(uhd, VideoCodec.HEVC, caps))
        assertEquals(HdrHandling.KEEP, VideoMath.hdrHandling(hdr, VideoCodec.HEVC, caps.copy(hevcHdr = true, toneMapOpenGl = true)))
        // H.264 never carries HDR here: tone-map.
        assertEquals(HdrHandling.TONE_MAP_OPEN_GL, VideoMath.hdrHandling(hdr, VideoCodec.H264, caps.copy(hevcHdr = true, toneMapOpenGl = true)))
        assertEquals(HdrHandling.TONE_MAP_MEDIACODEC, VideoMath.hdrHandling(hdr, VideoCodec.HEVC, caps.copy(toneMapMediaCodec = true)))
        assertNull(VideoMath.hdrHandling(hdr, VideoCodec.HEVC, caps))
        assertEquals(Plan.Skip(SkipReason.HDR_UNSUPPORTED), VideoMath.plan(hdr, VideoPreset.SMALLER, caps))
    }

    // --- Photos -------------------------------------------------------------------------------------------

    @Test fun photoTargetCapsTheLongEdgeOnly() {
        assertEquals(Dimensions(4000, 3000), PhotoMath.targetDimensions(4000, 3000, PhotoMaxDimension.ORIGINAL))
        assertEquals(Dimensions(2048, 1536), PhotoMath.targetDimensions(4000, 3000, PhotoMaxDimension.PX_2048))
        assertEquals(Dimensions(1536, 2048), PhotoMath.targetDimensions(3000, 4000, PhotoMaxDimension.PX_2048))
        assertEquals(Dimensions(1000, 800), PhotoMath.targetDimensions(1000, 800, PhotoMaxDimension.PX_2048))
    }

    @Test fun photoPlansSkipSmallUnsupportedAndHopelessFiles() {
        val big = PhotoSource(sizeBytes = 8_000_000, width = 4000, height = 3000, mimeType = "image/jpeg")
        val plan = (PhotoMath.plan(big, PhotoPreset.HIGH, PhotoMaxDimension.ORIGINAL) as Plan.Go).plan
        assertEquals(85, plan.quality)
        assertEquals((12_000_000 * 0.22).toLong(), plan.estimatedBytes)
        assertEquals(Plan.Skip(SkipReason.ALREADY_SMALL), PhotoMath.plan(big.copy(sizeBytes = 900_000), PhotoPreset.LOW, PhotoMaxDimension.ORIGINAL))
        listOf("image/x-adobe-dng", "image/heic", "image/gif", "image/webp", null).forEach { mime ->
            assertEquals(Plan.Skip(SkipReason.UNSUPPORTED_FORMAT), PhotoMath.plan(big.copy(mimeType = mime), PhotoPreset.LOW, PhotoMaxDimension.ORIGINAL))
        }
        // Already efficiently encoded: 12 MP in 2.5 MB at quality 85 would not save 20%.
        assertEquals(Plan.Skip(SkipReason.NOT_WORTH_IT), PhotoMath.plan(big.copy(sizeBytes = 2_500_000), PhotoPreset.HIGH, PhotoMaxDimension.ORIGINAL))
        // ...but a size cap makes it worth it.
        assertTrue(PhotoMath.plan(big.copy(sizeBytes = 2_500_000), PhotoPreset.HIGH, PhotoMaxDimension.PX_2048) is Plan.Go)
        assertTrue(PhotoMath.plan(big.copy(mimeType = "IMAGE/PNG"), PhotoPreset.HIGH, PhotoMaxDimension.ORIGINAL) is Plan.Go)
    }

    // --- "Looks identical" -----------------------------------------------------------------------------------

    private val camera = PhotoSource(sizeBytes = 5_000_000, width = 4000, height = 3000, mimeType = "image/jpeg")

    @Test fun looksIdenticalIsTheDefaultAndUsesTheLadder() {
        assertEquals(PhotoPreset.LOOKS_IDENTICAL, PhotoPreset.DEFAULT)
        assertEquals(PhotoPreset.LOOKS_IDENTICAL, CompressionSettings().photoPreset)
        val plan = (PhotoMath.plan(camera.copy(jpegQuality = 97), PhotoPreset.LOOKS_IDENTICAL, PhotoMaxDimension.ORIGINAL) as Plan.Go).plan
        assertEquals(listOf(92, 95, 97), plan.ladder)
        assertEquals(92, plan.quality)
        assertTrue(plan.checkedAgainstOriginal)
        // The ladder only ever goes up, and at most twice.
        assertEquals(PhotoMath.IDENTICAL_QUALITY_LADDER.sorted(), PhotoMath.IDENTICAL_QUALITY_LADDER)
        assertTrue(PhotoMath.IDENTICAL_QUALITY_LADDER.size <= 3)
        // The other presets are single unchecked encodes.
        val high = (PhotoMath.plan(camera, PhotoPreset.HIGH, PhotoMaxDimension.ORIGINAL) as Plan.Go).plan
        assertEquals(listOf(85), high.ladder)
        assertFalse(high.checkedAgainstOriginal)
    }

    @Test fun looksIdenticalEstimatesFromTheSourceQuality() {
        // Saved at 97: re-encoding at 92 gives about relative(92) / relative(97) of the size.
        val est = PhotoMath.estimateIdentical(camera.copy(jpegQuality = 97), Dimensions(4000, 3000), 92)
        assertEquals((5_000_000 * PhotoMath.relativeJpegSize(92) / PhotoMath.relativeJpegSize(97)).roundToLong(), est)
        // Never more than the source, also for sources below the first rung.
        assertEquals(5_000_000L, PhotoMath.estimateIdentical(camera.copy(jpegQuality = 80), Dimensions(4000, 3000), 92))
        // A size cap scales the estimate with the pixels.
        val capped = PhotoMath.estimateIdentical(camera.copy(jpegQuality = 92), Dimensions(2000, 1500), 92)
        assertEquals(1_250_000L, capped)
    }

    @Test fun looksIdenticalSkipsJpegsThatWillNotShrink() {
        // Already saved at or just above the first rung: nothing to gain without a visible change.
        listOf(85, 92, 94).forEach { q ->
            assertEquals("q$q", Plan.Skip(SkipReason.NOT_WORTH_IT), PhotoMath.plan(camera.copy(jpegQuality = q), PhotoPreset.LOOKS_IDENTICAL, PhotoMaxDimension.ORIGINAL))
        }
        // Camera-default 95 and higher are worth trying.
        listOf(95, 97, 100).forEach { q ->
            assertTrue("q$q", PhotoMath.plan(camera.copy(jpegQuality = q), PhotoPreset.LOOKS_IDENTICAL, PhotoMaxDimension.ORIGINAL) is Plan.Go)
        }
        // From the index alone (quality unknown): efficient files (under 0.30 bytes per pixel) are not offered...
        assertEquals(Plan.Skip(SkipReason.NOT_WORTH_IT), PhotoMath.plan(camera.copy(sizeBytes = 3_000_000), PhotoPreset.LOOKS_IDENTICAL, PhotoMaxDimension.ORIGINAL))
        // ...larger ones are, assuming the usual camera quality of 95.
        val unknown = (PhotoMath.plan(camera, PhotoPreset.LOOKS_IDENTICAL, PhotoMaxDimension.ORIGINAL) as Plan.Go).plan
        assertEquals((5_000_000 * PhotoMath.relativeJpegSize(92) / PhotoMath.relativeJpegSize(95)).roundToLong(), unknown.estimatedBytes)
        // PNG sources use the bytes-per-pixel model; transparency etc. are decided on the pixels later.
        val png = (PhotoMath.plan(camera.copy(mimeType = "image/png", sizeBytes = 20_000_000), PhotoPreset.LOOKS_IDENTICAL, PhotoMaxDimension.ORIGINAL) as Plan.Go).plan
        assertEquals((12_000_000 * PhotoMath.bytesPerPixel(92)).toLong(), png.estimatedBytes)
        // Still JPEG and PNG only.
        listOf("image/heic", "image/heif", "image/avif", "image/webp").forEach { mime ->
            assertEquals(Plan.Skip(SkipReason.UNSUPPORTED_FORMAT), PhotoMath.plan(camera.copy(mimeType = mime), PhotoPreset.LOOKS_IDENTICAL, PhotoMaxDimension.ORIGINAL))
        }
    }

    @Test fun relativeJpegSizeRisesWithQuality() {
        val sizes = (1..100).map { PhotoMath.relativeJpegSize(it) }
        assertEquals(sizes.sorted(), sizes)
        assertEquals(1.0, PhotoMath.relativeJpegSize(100), 0.0)
        assertEquals(0.5, PhotoMath.relativeJpegSize(95), 0.0)
        assertEquals((0.36 + 0.41) / 2, PhotoMath.relativeJpegSize(91), 1e-9)
    }

    @Test fun storedPhotoPresetMigratesTheOldDefaultOnly() {
        // Never stored, or stored "high" before preference versions existed: the user never chose it.
        assertEquals(PhotoPreset.LOOKS_IDENTICAL, PhotoPreset.fromStored(null, null))
        assertEquals(PhotoPreset.LOOKS_IDENTICAL, PhotoPreset.fromStored("high", null))
        // Explicit non-default choices are kept.
        assertEquals(PhotoPreset.MEDIUM, PhotoPreset.fromStored("medium", null))
        assertEquals(PhotoPreset.LOW, PhotoPreset.fromStored("low", null))
        // Written by this version: "high" is now a real choice.
        assertEquals(PhotoPreset.HIGH, PhotoPreset.fromStored("high", PhotoPreset.PREF_VERSION))
        assertEquals(PhotoPreset.LOOKS_IDENTICAL, PhotoPreset.fromStored("identical", PhotoPreset.PREF_VERSION))
        assertEquals(PhotoPreset.LOOKS_IDENTICAL, PhotoPreset.fromStored("something-else", PhotoPreset.PREF_VERSION))
    }

    // --- Worth it / keep / space -------------------------------------------------------------------------

    @Test fun worthTryingNeedsBothRelativeAndAbsoluteSavings() {
        assertTrue(CompressionPolicy.worthTrying(100_000_000, 79_000_000, 2_000_000))
        assertFalse(CompressionPolicy.worthTrying(100_000_000, 81_000_000, 2_000_000)) // only 19%
        assertFalse(CompressionPolicy.worthTrying(5_000_000, 3_500_000, 2_000_000)) // 30% but 1.5 MB
    }

    @Test fun resultsAreKeptOnlyWhenAtLeastTenPercentSmaller() {
        assertTrue(CompressionPolicy.keepResult(1_000_000, 900_000))
        assertFalse(CompressionPolicy.keepResult(1_000_000, 900_001))
        assertFalse(CompressionPolicy.keepResult(1_000_000, 1_200_000)) // larger
        assertFalse(CompressionPolicy.keepResult(1_000_000, 0)) // empty
    }

    @Test fun freeSpaceCheckCoversScratchAndCopyPlusReserve() {
        val reserve = CompressionPolicy.FREE_SPACE_RESERVE_BYTES
        assertEquals(2 * 200_000_000L + reserve, CompressionPolicy.requiredFreeBytes(1_000_000_000, 100_000_000))
        // Never more than twice the original.
        assertEquals(2 * 150_000_000L + reserve, CompressionPolicy.requiredFreeBytes(150_000_000, 100_000_000))
        assertTrue(CompressionPolicy.hasRoom(2 * 200_000_000L + reserve, 1_000_000_000, 100_000_000))
        assertFalse(CompressionPolicy.hasRoom(2 * 200_000_000L + reserve - 1, 1_000_000_000, 100_000_000))
    }

    // --- Candidates -------------------------------------------------------------------------------------

    private fun item(id: Long, type: MediaType, size: Long, w: Int, h: Int, duration: Long? = null, mime: String? = null, name: String = "f$id") =
        MediaItem(id, type, "content://m/$id", name, size, null, 0, 0, null, null, "DCIM/Camera/", mime, w, h, duration)

    @Test fun candidatesAreRankedBySavingsAndExcludeCopiesBusyAndHopelessItems() {
        val settings = CompressionSettings()
        val items = listOf(
            item(1, MediaType.VIDEO, 360_000_000, 3840, 2160, 60_000),
            item(2, MediaType.VIDEO, 2_000_000, 1280, 720, 10_000), // hopeless
            item(3, MediaType.IMAGE, 8_000_000, 4000, 3000, mime = "image/jpeg"),
            item(4, MediaType.IMAGE, 8_000_000, 4000, 3000, mime = "image/jpeg", name = "f4_compressed.jpg"), // our own output
            item(5, MediaType.VIDEO, 720_000_000, 3840, 2160, 120_000),
        )
        val ranked = CandidateEstimator.rank(items, settings, hevc = true, exclude = setOf(1))
        assertEquals(listOf(5L, 3L), ranked.map { it.item.id })
        assertTrue(ranked.all { it.savingBytes > 0 && it.estimatedBytes < it.item.sizeBytes })
    }

    @Test fun originalsWithACompressedCopyInTheLibraryAreNotOfferedAgain() {
        val settings = CompressionSettings()
        val items = listOf(
            item(3, MediaType.IMAGE, 8_000_000, 4000, 3000, mime = "image/jpeg", name = "IMG_3.jpg"),
            item(6, MediaType.IMAGE, 8_000_000, 4000, 3000, mime = "image/jpeg", name = "IMG_6.jpg"),
        )
        // IMG_3's copy exists (MediaStore renamed it after a clash); its queue record may have been cleared long ago.
        val copied = setOfNotNull(OutputNaming.copyKey("DCIM/Camera/", "img_3_compressed (1).jpg"))
        assertEquals(listOf(6L), CandidateEstimator.rank(items, settings, hevc = true, copied = copied).map { it.item.id })
        // A copy in another folder belongs to another original.
        val elsewhere = setOfNotNull(OutputNaming.copyKey("Pictures/", "IMG_3_compressed.jpg"))
        assertEquals(2, CandidateEstimator.rank(items, settings, hevc = true, copied = elsewhere).size)
    }
}
