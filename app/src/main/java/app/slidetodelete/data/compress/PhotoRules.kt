package app.slidetodelete.data.compress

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

    /** "IMG_1.jpg" -> "IMG_1_compressed.jpg"; the extension follows the output format. */
    fun displayName(originalName: String, extension: String): String {
        val base = originalName.substringBeforeLast('.', originalName).ifBlank { "media" }
        return "$base$SUFFIX.$extension"
    }

    /** True for files this app produced (also when MediaStore added " (1)" for a name clash), never offered again. */
    fun isCompressedCopy(displayName: String): Boolean =
        displayName.substringBeforeLast('.').replace(COUNTER, "").endsWith(SUFFIX)

    private val COUNTER = Regex("""\s\(\d+\)$""")
}
