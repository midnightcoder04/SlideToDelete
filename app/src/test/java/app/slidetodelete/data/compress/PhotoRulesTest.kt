package app.slidetodelete.data.compress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class PhotoRulesTest {

    private val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    private fun chunk(type: String, data: ByteArray = ByteArray(0)): ByteArray {
        val out = ByteArrayOutputStream()
        val n = data.size
        out.write(byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte()))
        out.write(type.toByteArray(Charsets.US_ASCII))
        out.write(data)
        out.write(ByteArray(4)) // CRC, not checked
        return out.toByteArray()
    }

    private fun png(vararg chunks: ByteArray) = signature + chunks.fold(ByteArray(0)) { acc, c -> acc + c }

    @Test fun animatedPngIsDetectedByItsChunkOrder() {
        assertTrue(PhotoRules.isAnimatedPng(png(chunk("IHDR", ByteArray(13)), chunk("acTL", ByteArray(8)), chunk("IDAT", ByteArray(10)))))
        assertFalse(PhotoRules.isAnimatedPng(png(chunk("IHDR", ByteArray(13)), chunk("IDAT", ByteArray(10)), chunk("IEND"))))
        // "acTL" inside image data is not a chunk.
        assertFalse(PhotoRules.isAnimatedPng(png(chunk("IHDR", ByteArray(13)), chunk("IDAT", "xxacTLxx".toByteArray()))))
        // Not a PNG at all.
        assertFalse(PhotoRules.isAnimatedPng(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()) + "acTL".toByteArray()))
        assertFalse(PhotoRules.isAnimatedPng(ByteArray(3)))
    }

    @Test fun motionPhotosAreDetectedFromTheirXmp() {
        fun jpegWith(xmp: String) = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + xmp.toByteArray(Charsets.ISO_8859_1)
        assertTrue(PhotoRules.isMotionPhoto(jpegWith("<x:xmpmeta GCamera:MotionPhoto=\"1\" GCamera:MotionPhotoVersion=\"1\">")))
        assertTrue(PhotoRules.isMotionPhoto(jpegWith("<rdf:Description GCamera:MicroVideo=\"1\">")))
        assertTrue(PhotoRules.isMotionPhoto(jpegWith("...MotionPhoto_Data...")))
        assertFalse(PhotoRules.isMotionPhoto(jpegWith("<x:xmpmeta GCamera:MotionPhoto=\"0\">")))
        assertFalse(PhotoRules.isMotionPhoto(jpegWith("plain jpeg")))
    }

    @Test fun exifCopyKeepsDatesAndGpsButNeverOrientationOrSize() {
        val original = mapOf(
            "DateTimeOriginal" to "2024:05:01 10:00:00",
            "GPSLatitude" to "48/1,51/1,2988/100",
            "GPSLatitudeRef" to "N",
            "Make" to "Pixel",
            "Orientation" to "6",
            "ImageWidth" to "4000",
            "UserComment" to "  ",
        )
        val copied = ExifCopy.valuesToCopy { original[it] }
        assertEquals("2024:05:01 10:00:00", copied["DateTimeOriginal"])
        assertEquals("48/1,51/1,2988/100", copied["GPSLatitude"])
        assertEquals("N", copied["GPSLatitudeRef"])
        assertEquals("Pixel", copied["Make"])
        assertFalse("Orientation" in copied)
        assertFalse("ImageWidth" in copied)
        assertFalse("UserComment" in copied) // blank
        assertTrue(ExifCopy.TAGS.none { it in ExifCopy.NEVER })
    }

    @Test fun outputsGoNextToTheOriginalOnlyWhereMediaStoreAcceptsThem() {
        assertEquals("DCIM/Camera/", OutputNaming.relativePath("DCIM/Camera/", isVideo = true))
        assertEquals("Pictures/Trips/", OutputNaming.relativePath("Pictures/Trips", isVideo = false))
        assertEquals("Movies/", OutputNaming.relativePath("Movies/", isVideo = true))
        assertNull(OutputNaming.relativePath("Movies/", isVideo = false)) // images are not accepted under Movies
        assertNull(OutputNaming.relativePath("Download/", isVideo = true))
        assertNull(OutputNaming.relativePath("Android/media/com.whatsapp/WhatsApp/Media/", isVideo = true))
        assertNull(OutputNaming.relativePath(null, isVideo = true))
    }

    @Test fun outputNamesAreRecognisable() {
        assertEquals("VID_1_compressed.mp4", OutputNaming.displayName("VID_1.mp4", "mp4"))
        assertEquals("IMG_2_compressed.jpg", OutputNaming.displayName("IMG_2.PNG", "jpg"))
        assertEquals("noext_compressed.jpg", OutputNaming.displayName("noext", "jpg"))
        assertTrue(OutputNaming.isCompressedCopy("VID_1_compressed.mp4"))
        assertTrue(OutputNaming.isCompressedCopy("VID_1_compressed (1).mp4"))
        assertFalse(OutputNaming.isCompressedCopy("VID_1.mp4"))
    }

    @Test fun iso6709LocationsParse() {
        assertEquals(37.4219f to -122.084f, Iso6709.parse("+37.4219-122.0840/"))
        assertEquals(-33.86f to 151.2f, Iso6709.parse("-33.86+151.2+010.5/"))
        assertNull(Iso6709.parse(null))
        assertNull(Iso6709.parse("garbage"))
        assertNull(Iso6709.parse("+0000.0000+00000.0000/")) // redacted
        assertNull(Iso6709.parse("+95.0+10.0/"))
    }

    // --- Gain maps ------------------------------------------------------------------------------------------

    @Test fun ultraHdrGainMapsAreDetectedFromTheirMetadata() {
        val ultraHdr = "<x:xmpmeta xmlns:hdrgm=\"http://ns.adobe.com/hdr-gain-map/1.0/\" hdrgm:Version=\"1.0\">".toByteArray()
        assertTrue(PhotoRules.hasGainMap(byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + ultraHdr))
        assertTrue(PhotoRules.hasGainMap("<Container:Item Item:Semantic=\"GainMap\" Item:Mime=\"image/jpeg\"/>".toByteArray()))
        assertTrue(PhotoRules.hasGainMap("urn:iso:std:iso:ts:21496:-1".toByteArray()))
        assertFalse(PhotoRules.hasGainMap("<x:xmpmeta><GCamera:MotionPhoto>0</GCamera:MotionPhoto>".toByteArray()))
        assertFalse(PhotoRules.hasGainMap(ByteArray(0)))
    }

    // --- JPEG quality from the quantisation table ---------------------------------------------------------------

    private val standardLuma = intArrayOf(
        16, 11, 10, 16, 24, 40, 51, 61, 12, 12, 14, 19, 26, 58, 60, 55,
        14, 13, 16, 24, 40, 57, 69, 56, 14, 17, 22, 29, 51, 87, 80, 62,
        18, 22, 37, 56, 68, 109, 103, 77, 24, 35, 55, 64, 81, 104, 113, 92,
        49, 64, 78, 87, 103, 121, 120, 101, 72, 92, 95, 98, 112, 100, 103, 99,
    )

    /** libjpeg's jpeg_quality_scaling and table scaling. */
    private fun libjpegTable(quality: Int): IntArray {
        val scale = if (quality < 50) 5000 / quality else 200 - quality * 2
        return IntArray(64) { ((standardLuma[it] * scale + 50) / 100).coerceIn(1, 255) }
    }

    private fun segment(marker: Int, payload: ByteArray): ByteArray {
        val n = payload.size + 2
        return byteArrayOf(0xFF.toByte(), marker.toByte(), (n ushr 8).toByte(), n.toByte()) + payload
    }

    private fun jpeg(vararg segments: ByteArray) = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + segments.fold(ByteArray(0)) { a, s -> a + s }

    private fun dqt(id: Int, table: IntArray, sixteenBit: Boolean = false): ByteArray =
        if (sixteenBit) byteArrayOf((0x10 or id).toByte()) + table.flatMap { listOf((it ushr 8).toByte(), it.toByte()) }.toByteArray()
        else byteArrayOf(id.toByte()) + table.map { it.toByte() }.toByteArray()

    @Test fun jpegQualityIsReadFromTheLuminanceTable() {
        val app1 = segment(0xE1, "Exif\u0000\u0000".toByteArray() + ByteArray(40))
        for (q in listOf(50, 75, 85, 90, 92, 95, 97)) {
            val file = jpeg(app1, segment(0xDB, dqt(0, libjpegTable(q)) + dqt(1, libjpegTable(10))), segment(0xDA, ByteArray(10)))
            val estimate = JpegQuality.estimate(file)!!
            assertTrue("q$q estimated as $estimate", kotlin.math.abs(estimate - q) <= 1)
        }
        // Tables in separate segments, chroma first, and 16-bit precision.
        val split = jpeg(segment(0xDB, dqt(1, libjpegTable(20))), segment(0xDB, dqt(0, libjpegTable(95), sixteenBit = true)))
        assertTrue(kotlin.math.abs(JpegQuality.estimate(split)!! - 95) <= 1)
        // Quality 100 tables are all ones.
        assertEquals(99, JpegQuality.estimate(jpeg(segment(0xDB, dqt(0, IntArray(64) { 1 }))))!!, )
    }

    @Test fun jpegQualityIsNullWithoutATableOrForOtherFormats() {
        assertNull(JpegQuality.estimate(jpeg(segment(0xE0, ByteArray(14)), segment(0xDA, ByteArray(4)), segment(0xDB, dqt(0, libjpegTable(90))))))
        assertNull(JpegQuality.estimate(png(chunk("IHDR", ByteArray(13)))))
        assertNull(JpegQuality.estimate(ByteArray(0)))
        // Truncated segment.
        assertNull(JpegQuality.estimate(jpeg(segment(0xDB, dqt(0, libjpegTable(90)))).copyOf(40)))
    }

    // --- Compressed copies ----------------------------------------------------------------------------------

    @Test fun copiesAreMatchedToTheirOriginalByFolderAndName() {
        val original = OutputNaming.originalKey("DCIM/Camera/", "IMG_1.jpg")
        assertEquals(original, OutputNaming.copyKey("DCIM/Camera/", "IMG_1_compressed.jpg"))
        assertEquals(original, OutputNaming.copyKey("DCIM/Camera", "img_1_compressed (2).JPG"))
        // A PNG original's copy is a JPEG with the same base name.
        assertEquals(OutputNaming.originalKey("Pictures/", "shot.png"), OutputNaming.copyKey("Pictures/", "shot_compressed.jpg"))
        assertNull(OutputNaming.copyKey("DCIM/Camera/", "IMG_1.jpg"))
        assertNull(OutputNaming.copyKey("DCIM/Camera/", "IMG_1_compressed_edit.jpg"))
        assertTrue(OutputNaming.copyKey("Pictures/", "IMG_1_compressed.jpg") != original)
    }
}
