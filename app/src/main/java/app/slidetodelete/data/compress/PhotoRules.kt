package app.slidetodelete.data.compress

import kotlin.math.roundToInt

/**
 * Pure checks on the first bytes of a photo, so nothing that a JPEG re-encode would damage is ever touched.
 * Callers pass the head of the file (see [HEAD_BYTES]).
 */
object PhotoRules {
    /** Enough to cover a JPEG's APP1/XMP segments and a PNG's chunks before the image data. */
    const val HEAD_BYTES = 256 * 1024

    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    /**
     * True for an animated PNG (APNG): it has an `acTL` chunk before the first `IDAT`. Walks the chunk list instead
     * of searching for the text, so pixel data that happens to contain "acTL" is not mistaken for animation.
     */
    fun isAnimatedPng(head: ByteArray): Boolean {
        if (head.size < PNG_SIGNATURE.size || !PNG_SIGNATURE.indices.all { head[it] == PNG_SIGNATURE[it] }) return false
        var pos = PNG_SIGNATURE.size
        while (pos + 8 <= head.size) {
            val length = readInt(head, pos)
            if (length < 0) return false
            val type = String(head, pos + 4, 4, Charsets.US_ASCII)
            when (type) {
                "acTL" -> return true
                "IDAT", "IEND" -> return false
            }
            val next = pos.toLong() + 12 + length
            if (next > Int.MAX_VALUE) return false
            pos = next.toInt()
        }
        return false
    }

    /**
     * True for motion photos (Google "MotionPhoto"/"MicroVideo", Samsung motion photos): a JPEG with a video
     * appended and announced in its XMP. Re-encoding the JPEG would silently drop the video.
     */
    fun isMotionPhoto(head: ByteArray): Boolean {
        val text = String(head, Charsets.ISO_8859_1)
        return MOTION_MARKERS.any { text.contains(it) }
    }

    /**
     * True for Ultra HDR / gain-map JPEGs: an SDR base image plus a gain map that phones and browsers use to show the
     * photo brighter on HDR screens. The similarity check only sees the SDR base, so "Looks identical" skips them.
     * The markers are in the XMP (Adobe/Google "hdrgm" gain-map namespace, the Google container listing a "GainMap"
     * item, Apple's HDR gain map) or the ISO 21496-1 gain-map metadata. The decoder's own gain-map check (Android 14+)
     * is applied as well; this one also covers Android 11-13.
     */
    fun hasGainMap(head: ByteArray): Boolean {
        val text = String(head, Charsets.ISO_8859_1)
        return GAIN_MAP_MARKERS.any { text.contains(it) }
    }

    private val GAIN_MAP_MARKERS = listOf(
        "http://ns.adobe.com/hdr-gain-map/1.0/",
        "hdrgm:Version",
        "Item:Semantic=\"GainMap\"",
        "<Item:Semantic>GainMap<",
        "urn:com:apple:photo:2020:aux:hdrgainmap",
        "urn:iso:std:iso:ts:21496:-1",
    )

    private val MOTION_MARKERS = listOf(
        "GCamera:MotionPhoto=\"1\"",
        "Camera:MotionPhoto=\"1\"",
        "GCamera:MicroVideo=\"1\"",
        "<GCamera:MotionPhoto>1<",
        "<GCamera:MicroVideo>1<",
        "MotionPhoto_Data",
    )

    private fun readInt(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xff) shl 24) or ((b[at + 1].toInt() and 0xff) shl 16) or
            ((b[at + 2].toInt() and 0xff) shl 8) or (b[at + 3].toInt() and 0xff)
}

/**
 * EXIF tags copied from the original photo to its compressed copy. Orientation is not copied: the decoder applies
 * it to the pixels, so the copy is stored upright and gets orientation "normal". Size, thumbnail, compression and
 * maker-note tags describe the old encoding and are left to the encoder.
 */
object ExifCopy {
    const val ORIENTATION_NORMAL = "1"

    /** ExifInterface tag names (spelled out so this stays plain Kotlin). */
    val TAGS: List<String> = listOf(
        // Dates
        "DateTime", "DateTimeOriginal", "DateTimeDigitized", "OffsetTime", "OffsetTimeOriginal", "OffsetTimeDigitized",
        "SubSecTime", "SubSecTimeOriginal", "SubSecTimeDigitized",
        // Location
        "GPSVersionID", "GPSLatitudeRef", "GPSLatitude", "GPSLongitudeRef", "GPSLongitude", "GPSAltitudeRef", "GPSAltitude",
        "GPSTimeStamp", "GPSDateStamp", "GPSProcessingMethod", "GPSSpeedRef", "GPSSpeed", "GPSImgDirectionRef",
        "GPSImgDirection", "GPSDestBearingRef", "GPSDestBearing", "GPSHPositioningError", "GPSMapDatum",
        // Camera and exposure
        "Make", "Model", "Software", "Artist", "Copyright", "ImageDescription", "UserComment",
        "LensMake", "LensModel", "FNumber", "ExposureTime", "ISOSpeedRatings", "PhotographicSensitivity",
        "FocalLength", "FocalLengthIn35mmFilm", "Flash", "WhiteBalance", "ExposureProgram", "ExposureBiasValue",
        "MeteringMode", "ApertureValue", "ShutterSpeedValue", "BrightnessValue", "MaxApertureValue",
        "SceneCaptureType", "DigitalZoomRatio", "ColorSpace", "ImageUniqueID",
    )

    /** Tags that must never be copied (they describe the original encoding or would rotate the upright copy). */
    val NEVER: Set<String> = setOf(
        "Orientation", "ImageWidth", "ImageLength", "PixelXDimension", "PixelYDimension", "Compression",
        "JPEGInterchangeFormat", "JPEGInterchangeFormatLength", "ThumbnailImageWidth", "ThumbnailImageLength", "MakerNote",
    )

    /** The tag values to write on the copy, given the original's values ([read] returns null for absent tags). */
    fun valuesToCopy(read: (String) -> String?): Map<String, String> =
        TAGS.filter { it !in NEVER }.mapNotNull { tag -> read(tag)?.takeIf { it.isNotBlank() }?.let { tag to it } }.toMap()
}

/** Where and under which name a compressed copy is written. */
object OutputNaming {
    const val SUFFIX = "_compressed"

    /** Motion photo turned into a still (schema v9). */
    const val STILL_SUFFIX = "_still"

    /** Trimmed video (schema v9). */
    const val TRIM_SUFFIX = "_trimmed"

    /** Top-level folders MediaStore accepts new images / videos in (Android 11+). */
    private val IMAGE_ROOTS = setOf("DCIM", "Pictures")
    private val VIDEO_ROOTS = setOf("DCIM", "Movies", "Pictures")

    /**
     * The relative path for the copy: the original's own folder when MediaStore accepts new items of that type
     * there, otherwise null (the item is skipped with [SkipReason.FOLDER_NOT_WRITABLE] rather than put elsewhere).
     */
    fun relativePath(originalRelativePath: String?, isVideo: Boolean): String? {
        val path = originalRelativePath?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val normalised = if (path.endsWith("/")) path else "$path/"
        val root = normalised.substringBefore('/')
        val allowed = if (isVideo) VIDEO_ROOTS else IMAGE_ROOTS
        return if (allowed.any { it.equals(root, ignoreCase = true) }) normalised else null
    }

    /** "IMG_1.jpg" -> "IMG_1_compressed.jpg" ([suffix] "_still" -> "IMG_1_still.jpg"); the extension follows the output. */
    fun displayName(originalName: String, extension: String, suffix: String = SUFFIX): String {
        val base = originalName.substringBeforeLast('.', originalName).ifBlank { "media" }
        return "$base$suffix.$extension"
    }

    /**
     * For a copy's [displayName] in [relativePath] (named with [suffix]), the key of the original it was made from
     * (same folder, same base name, any extension); null for anything else. Compare with [originalKey].
     */
    fun copyKey(relativePath: String?, displayName: String, suffix: String = SUFFIX): String? {
        val base = displayName.substringBeforeLast('.').replace(COUNTER, "")
        if (!base.endsWith(suffix)) return null
        return key(relativePath, base.removeSuffix(suffix))
    }

    /** The key under which a copy of [displayName] in [relativePath] would be found by [copyKey]. */
    fun originalKey(relativePath: String?, displayName: String): String =
        key(relativePath, displayName.substringBeforeLast('.', displayName))

    private fun key(relativePath: String?, base: String): String {
        val path = relativePath?.trim().orEmpty().let { if (it.isEmpty() || it.endsWith("/")) it else "$it/" }
        return "${path.lowercase()}|${base.lowercase()}"
    }

    /** True for files this app produced (also when MediaStore added " (1)" for a name clash), never offered again. */
    fun isCompressedCopy(displayName: String): Boolean =
        displayName.substringBeforeLast('.').replace(COUNTER, "").endsWith(SUFFIX)

    private val COUNTER = Regex("""\s\(\d+\)$""")
}

/**
 * The quality a JPEG was saved at, read from its luminance quantisation table (pure). Expressed on the libjpeg scale:
 * the table is compared with the standard luminance table that libjpeg scales by quality. Cameras that use their own
 * tables get the libjpeg quality whose table is the same size overall, which is what the size estimate needs.
 */
object JpegQuality {
    /** The standard (quality 50) luminance table, ITU T.81 Annex K. Order does not matter for the sum. */
    private val STANDARD_LUMA = intArrayOf(
        16, 11, 10, 16, 24, 40, 51, 61, 12, 12, 14, 19, 26, 58, 60, 55,
        14, 13, 16, 24, 40, 57, 69, 56, 14, 17, 22, 29, 51, 87, 80, 62,
        18, 22, 37, 56, 68, 109, 103, 77, 24, 35, 55, 64, 81, 104, 113, 92,
        49, 64, 78, 87, 103, 121, 120, 101, 72, 92, 95, 98, 112, 100, 103, 99,
    )
    private val STANDARD_SUM = STANDARD_LUMA.sum().toDouble()

    /** The estimated quality (1-100) of the JPEG whose first bytes are [head], or null when no table is found. */
    fun estimate(head: ByteArray): Int? {
        val table = lumaTable(head) ?: return null
        val scale = 100.0 * table.sum() / STANDARD_SUM // libjpeg: scale = q < 50 ? 5000 / q : 200 - 2q
        val quality = if (scale <= 100.0) (200.0 - scale) / 2.0 else 5000.0 / scale
        return quality.roundToInt().coerceIn(1, 100)
    }

    /** The 64 values of quantisation table 0 (luminance), or null. */
    internal fun lumaTable(jpeg: ByteArray): IntArray? {
        if (jpeg.size < 4 || jpeg[0] != 0xFF.toByte() || jpeg[1] != 0xD8.toByte()) return null
        var pos = 2
        while (pos + 4 <= jpeg.size) {
            if (jpeg[pos] != 0xFF.toByte()) return null
            val marker = jpeg[pos + 1].toInt() and 0xFF
            if (marker == 0xFF) {
                pos++ // Fill byte.
                continue
            }
            if (marker == 0xDA || marker == 0xD9) return null // Image data or end: no table before it.
            val length = u16(jpeg, pos + 2)
            if (length < 2 || pos + 2 + length > jpeg.size) return null
            if (marker == 0xDB) {
                var p = pos + 4
                val end = pos + 2 + length
                while (p < end) {
                    val precision = (jpeg[p].toInt() and 0xFF) shr 4
                    val id = jpeg[p].toInt() and 0x0F
                    val size = if (precision == 0) 64 else 128
                    if (p + 1 + size > end) return null
                    if (id == 0) return IntArray(64) { i -> if (precision == 0) jpeg[p + 1 + i].toInt() and 0xFF else u16(jpeg, p + 1 + 2 * i) }
                    p += 1 + size
                }
            }
            pos += 2 + length
        }
        return null
    }

    private fun u16(b: ByteArray, at: Int): Int = ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)
}
