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
}
