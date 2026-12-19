package app.slidetodelete.data.compress

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Synthetic motion photos, byte by byte, so every offset is known. */
private object Synth {
    fun u16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())
    fun u32(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())

    fun segment(marker: Int, payload: ByteArray) = byteArrayOf(0xFF.toByte(), marker.toByte()) + u16(payload.size + 2) + payload

    fun xmpSegment(xmp: String) = segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1) + xmp.toByteArray(Charsets.UTF_8))

    fun extendedSegment(guid: String, full: Long, offset: Long, data: ByteArray) =
        segment(0xE1, "http://ns.adobe.com/xmp/extension/\u0000".toByteArray(Charsets.ISO_8859_1) + guid.toByteArray(Charsets.ISO_8859_1) + u32(full) + u32(offset) + data)

    val exif = segment(0xE1, "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + ByteArray(40) { (it * 7).toByte() } + byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
    val icc = segment(0xE2, "ICC_PROFILE\u0000".toByteArray(Charsets.ISO_8859_1) + ByteArray(64) { (it * 3).toByte() })
    val dqt = segment(0xDB, byteArrayOf(0) + ByteArray(64) { 1 })
    val sof = segment(0xC0, byteArrayOf(8, 0, 16, 0, 16, 1, 1, 0x11, 0))
    val dht = segment(0xC4, ByteArray(20) { it.toByte() })
    val sos = segment(0xDA, byteArrayOf(1, 1, 0, 0, 63, 0))

    /** Entropy data with byte stuffing (FF 00) and a restart marker, so the scan must not stop early. */
    val scan = byteArrayOf(0x12, 0x34, 0xFF.toByte(), 0x00, 0x56, 0xFF.toByte(), 0xD3.toByte(), 0x78, 0x9A.toByte(), 0xFF.toByte(), 0x00, 0x01)
    val eoi = byteArrayOf(0xFF.toByte(), 0xD9.toByte())
    val soi = byteArrayOf(0xFF.toByte(), 0xD8.toByte())

    fun jpeg(vararg before: ByteArray, progressive: Boolean = false): ByteArray {
        var out = soi
        before.forEach { out += it }
        out += dqt + sof + dht + sos + scan
        if (progressive) out += dht + sos + scan
        return out + eoi
    }

    fun gainMap() = soi + segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/>".toByteArray(Charsets.ISO_8859_1)) + dqt + sof + sos + scan + eoi

    fun mp4(size: Int = 300) = u32(24) + "ftypisom".toByteArray(Charsets.ISO_8859_1) + ByteArray(12) + u32((size - 24).toLong()) + "mdat".toByteArray(Charsets.ISO_8859_1) + ByteArray(size - 32) { (it % 251).toByte() }

    fun v1Xmp(videoLength: Int, gainMapLength: Int? = null, padding: Int = 0, extra: String = "", flag: String = "1") = """<?xpacket begin="﻿" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="Adobe XMP Core 5.1.0-jc003">
  <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
    <rdf:Description rdf:about=""
        xmlns:hdrgm="http://ns.adobe.com/hdr-gain-map/1.0/"
        xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
        xmlns:Container="http://ns.google.com/photos/1.0/container/"
        xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
        $extra
      GCamera:MotionPhoto="$flag"
      GCamera:MotionPhotoVersion="1"
      GCamera:MotionPhotoPresentationTimestampUs="968644">
      <Container:Directory>
        <rdf:Seq>
          <rdf:li rdf:parseType="Resource">
            <Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="$padding"/>
          </rdf:li>""" + (gainMapLength?.let { """
          <rdf:li rdf:parseType="Resource">
            <Container:Item Item:Mime="image/jpeg" Item:Semantic="GainMap" Item:Length="$it"/>
          </rdf:li>""" } ?: "") + """
          <rdf:li rdf:parseType="Resource">
            <Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="$videoLength" Item:Padding="0"/>
          </rdf:li>
        </rdf:Seq>
      </Container:Directory>
    </rdf:Description>
  </rdf:RDF>
</x:xmpmeta>
""" + " ".repeat(200) + "\n<?xpacket end=\"w\"?>"

    fun microXmp(offset: Int) = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
<rdf:Description rdf:about="" xmlns:GCamera="http://ns.google.com/photos/1.0/camera/" GCamera:MicroVideo="1" GCamera:MicroVideoVersion="1" GCamera:MicroVideoOffset="$offset" GCamera:MicroVideoPresentationTimestampUs="1500000"/>
</rdf:RDF></x:xmpmeta>"""

    /** Element-form properties, the Camera prefix and a different rdf layout. */
    fun elementXmp(videoLength: Int) = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
<rdf:Description rdf:about="" xmlns:Camera="http://ns.google.com/photos/1.0/camera/" xmlns:Container="http://ns.google.com/photos/1.0/container/" xmlns:Item="http://ns.google.com/photos/1.0/container/item/">
<Camera:MotionPhoto>1</Camera:MotionPhoto>
<Camera:MotionPhotoVersion>1</Camera:MotionPhotoVersion>
<Container:Directory><rdf:Seq>
<rdf:li><Container:Item><Item:Mime>image/jpeg</Item:Mime><Item:Semantic>Primary</Item:Semantic></Container:Item></rdf:li>
<rdf:li><Container:Item><Item:Mime>video/mp4</Item:Mime><Item:Semantic>MotionPhoto</Item:Semantic><Item:Length>$videoLength</Item:Length></Container:Item></rdf:li>
</rdf:Seq></Container:Directory>
</rdf:Description></rdf:RDF></x:xmpmeta>"""
}

class MotionPhotoTest {

    private fun still(file: ByteArray): Pair<MotionLayout, ByteArray> {
        val scan = MotionPhoto.scan(ArrayBytes(file))
        assertTrue("expected convertible, got $scan", scan is MotionScan.Convertible)
        val layout = (scan as MotionScan.Convertible).layout
        val out = ByteArrayOutputStream()
        MotionPhoto.writeStill(ArrayBytes(file), layout, out)
        return layout to out.toByteArray()
    }

    /** Every byte outside the XMP packet is the original's; the packet keeps its length. */
    private fun assertOnlyXmpChanged(original: ByteArray, still: ByteArray, layout: MotionLayout) {
        assertEquals(layout.videoStart.toInt(), still.size)
        val xs = layout.xmpStart.toInt()
        val xe = layout.xmpEnd.toInt()
        assertArrayEquals(original.copyOfRange(0, xs), still.copyOfRange(0, xs))
        assertArrayEquals(original.copyOfRange(xe, still.size), still.copyOfRange(xe, still.size))
        assertEquals(original.copyOfRange(xs, xe).size, still.copyOfRange(xs, xe).size)
    }

    @Test fun motionPhotoV1BecomesAStillWithOnlyTheXmpRewritten() {
        val video = Synth.mp4(500)
        val file = Synth.jpeg(Synth.exif, Synth.xmpSegment(Synth.v1Xmp(video.size)), Synth.icc) + video
        val (layout, still) = still(file)
        assertEquals(MotionFormat.MOTION_PHOTO_V1, layout.format)
        assertEquals(500L, layout.videoBytes)
        assertEquals(file.size - 500, still.size)
        assertOnlyXmpChanged(file, still, layout)
        assertTrue(MotionPhoto.verifyStill(ArrayBytes(file), layout, ArrayBytes(still)))
        assertEquals(MotionScan.NotMotion, MotionPhoto.scan(ArrayBytes(still)))

        val xmp = String(layout.rewrittenXmp, Charsets.ISO_8859_1)
        assertFalse(xmp.contains("MotionPhoto="))
        assertFalse(xmp.contains("MotionPhotoPresentationTimestampUs"))
        assertFalse(xmp.contains("Semantic=\"MotionPhoto\""))
        assertTrue(xmp.contains("Semantic=\"Primary\""))
        assertTrue(xmp.endsWith("<?xpacket end=\"w\"?>"))
        val info = MotionPhoto.parseXmp(xmp)!!
        assertFalse(info.isMotion)
        assertEquals(listOf("Primary"), info.items.map { it.semantic })
    }

    @Test fun ultraHdrMotionPhotoKeepsItsGainMap() {
        val gain = Synth.gainMap()
        val video = Synth.mp4(400)
        val file = Synth.jpeg(Synth.xmpSegment(Synth.v1Xmp(video.size, gainMapLength = gain.size))) + gain + video
        val (layout, still) = still(file)
        assertEquals(listOf("GainMap"), layout.keptItems)
        assertOnlyXmpChanged(file, still, layout)
        // The gain map is the last thing in the still, byte for byte.
        assertArrayEquals(gain, still.copyOfRange(still.size - gain.size, still.size))
        val info = MotionPhoto.parseXmp(String(layout.rewrittenXmp, Charsets.ISO_8859_1))!!
        assertEquals(listOf("Primary", "GainMap"), info.items.map { it.semantic })
        assertEquals(gain.size.toLong(), info.items[1].length)
        assertTrue(MotionPhoto.verifyStill(ArrayBytes(file), layout, ArrayBytes(still)))
    }

    @Test fun paddingAfterThePrimaryIsHonoured() {
        val video = Synth.mp4(200)
        val file = Synth.jpeg(Synth.xmpSegment(Synth.v1Xmp(video.size, padding = 4))) + ByteArray(4) + video
        val (layout, still) = still(file)
        assertEquals(file.size - 200, still.size)
        assertEquals(layout.primaryEnd + 4, layout.videoStart)
    }

    @Test fun microVideoBecomesAStill() {
        val video = Synth.mp4(256)
        val file = Synth.jpeg(Synth.exif, Synth.xmpSegment(Synth.microXmp(video.size))) + video
        val (layout, still) = still(file)
        assertEquals(MotionFormat.MICRO_VIDEO, layout.format)
        assertOnlyXmpChanged(file, still, layout)
        val xmp = String(layout.rewrittenXmp, Charsets.ISO_8859_1)
        assertFalse(xmp.contains("MicroVideo"))
        assertTrue(MotionPhoto.verifyStill(ArrayBytes(file), layout, ArrayBytes(still)))
    }

    @Test fun elementFormPropertiesAreReadAndRemoved() {
        val video = Synth.mp4(300)
        val file = Synth.jpeg(Synth.xmpSegment(Synth.elementXmp(video.size))) + video
        val (layout, still) = still(file)
        val xmp = String(layout.rewrittenXmp, Charsets.ISO_8859_1)
        assertFalse(xmp.contains("<Camera:MotionPhoto>"))
        assertFalse(xmp.contains(">MotionPhoto<"))
        assertTrue(MotionPhoto.verifyStill(ArrayBytes(file), layout, ArrayBytes(still)))
    }

    @Test fun progressiveJpegsAreScannedToTheirRealEnd() {
        val video = Synth.mp4(300)
        val file = Synth.jpeg(Synth.xmpSegment(Synth.v1Xmp(video.size)), progressive = true) + video
        val (layout, _) = still(file)
        assertEquals((file.size - 300).toLong(), layout.primaryEnd)
    }

    @Test fun xmpPastTheFirst256KbIsFound() {
        // Four large APP2 segments push the XMP well past PhotoRules.HEAD_BYTES.
        val filler = Array(5) { Synth.segment(0xE2, ByteArray(60_000) { 7 }) }
        val video = Synth.mp4(300)
        val file = Synth.jpeg(*filler, Synth.xmpSegment(Synth.v1Xmp(video.size))) + video
        val (layout, still) = still(file)
        assertTrue(layout.xmpStart > PhotoRules.HEAD_BYTES)
        assertOnlyXmpChanged(file, still, layout)
    }

    @Test fun extendedXmpIsLeftAloneWhenTheDeclarationsAreInTheMainPacket() {
        val ext = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"/></x:xmpmeta>".toByteArray()
        val guid = "0123456789ABCDEF0123456789ABCDEF"
        val video = Synth.mp4(300)
        val file = Synth.jpeg(
            Synth.xmpSegment(Synth.v1Xmp(video.size, extra = "xmlns:xmpNote=\"http://ns.adobe.com/xmp/note/\" xmpNote:HasExtendedXMP=\"$guid\"")),
            Synth.extendedSegment(guid, ext.size.toLong(), 0, ext),
        ) + video
        val (layout, still) = still(file)
        assertOnlyXmpChanged(file, still, layout)
        assertTrue(String(layout.rewrittenXmp, Charsets.ISO_8859_1).contains("HasExtendedXMP=\"$guid\""))
    }

    @Test fun declarationsOnlyInExtendedXmpAreSkipped() {
        val guid = "0123456789ABCDEF0123456789ABCDEF"
        val video = Synth.mp4(300)
        val ext = Synth.v1Xmp(video.size).substringAfter("?>").substringBefore("<?xpacket").toByteArray()
        val main = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">" +
            "<rdf:Description rdf:about=\"\" xmlns:xmpNote=\"http://ns.adobe.com/xmp/note/\" xmpNote:HasExtendedXMP=\"$guid\"/></rdf:RDF></x:xmpmeta>"
        val half = ext.size / 2
        val file = Synth.jpeg(
            Synth.xmpSegment(main),
            Synth.extendedSegment(guid, ext.size.toLong(), 0, ext.copyOfRange(0, half)),
            Synth.extendedSegment(guid, ext.size.toLong(), half.toLong(), ext.copyOfRange(half, ext.size)),
        ) + video
        assertEquals(MotionScan.Unsupported(MotionUnsupported.EXTENDED_XMP), MotionPhoto.scan(ArrayBytes(file)))
    }

    @Test fun notMotionPhotos() {
        assertEquals(MotionScan.NotMotion, MotionPhoto.scan(ArrayBytes(Synth.jpeg(Synth.exif))))
        val plainXmp = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"/></x:xmpmeta>"
        assertEquals(MotionScan.NotMotion, MotionPhoto.scan(ArrayBytes(Synth.jpeg(Synth.xmpSegment(plainXmp)))))
        // MotionPhoto="0" means "not a motion photo", even with a video appended (spec).
        val video = Synth.mp4(300)
        assertEquals(MotionScan.NotMotion, MotionPhoto.scan(ArrayBytes(Synth.jpeg(Synth.xmpSegment(Synth.v1Xmp(video.size, flag = "0"))) + video)))
        // Not a JPEG at all.
        assertEquals(MotionScan.NotMotion, MotionPhoto.scan(ArrayBytes("hello world, not an image".toByteArray())))
        assertEquals(MotionScan.NotMotion, MotionPhoto.scan(ArrayBytes(ByteArray(0))))
    }

    @Test fun malformedXmpIsSkipped() {
        val broken = Synth.v1Xmp(300).replace("</rdf:Seq>", "")
        val file = Synth.jpeg(Synth.xmpSegment(broken)) + Synth.mp4(300)
        assertEquals(MotionScan.Unsupported(MotionUnsupported.MALFORMED_XMP), MotionPhoto.scan(ArrayBytes(file)))
        val dtd = "<!DOCTYPE x [<!ENTITY e \"1\">]>" + Synth.v1Xmp(300)
        assertTrue(MotionPhoto.scan(ArrayBytes(Synth.jpeg(Synth.xmpSegment(dtd)) + Synth.mp4(300))) is MotionScan.Unsupported)
    }

    @Test fun truncatedFilesAreSkipped() {
        val video = Synth.mp4(300)
        val full = Synth.jpeg(Synth.xmpSegment(Synth.v1Xmp(video.size))) + video
        // The video was cut short: the declared length now reaches into the JPEG, where there is no MP4.
        val cut = full.copyOfRange(0, full.size - 100)
        assertTrue(MotionPhoto.scan(ArrayBytes(cut)) is MotionScan.Unsupported)
        // Declared longer than the whole file.
        val tooLong = Synth.jpeg(Synth.xmpSegment(Synth.v1Xmp(10_000_000))) + video
        assertEquals(MotionScan.Unsupported(MotionUnsupported.TRUNCATED), MotionPhoto.scan(ArrayBytes(tooLong)))
        // Cut inside the JPEG header.
        assertEquals(MotionScan.NotMotion, MotionPhoto.scan(ArrayBytes(full.copyOfRange(0, 40))))
    }

    @Test fun aLengthThatDoesNotLandOnTheVideoIsSkipped() {
        val video = Synth.mp4(300)
        val file = Synth.jpeg(Synth.xmpSegment(Synth.v1Xmp(video.size - 8))) + video
        assertEquals(MotionScan.Unsupported(MotionUnsupported.LAYOUT, 292), MotionPhoto.scan(ArrayBytes(file)))
        // Something between the JPEG and the video that the directory does not list.
        val gap = Synth.jpeg(Synth.xmpSegment(Synth.v1Xmp(video.size))) + ByteArray(16) + video
        assertEquals(MotionScan.Unsupported(MotionUnsupported.LAYOUT, 300), MotionPhoto.scan(ArrayBytes(gap)))
    }

    @Test fun samsungTrailersAndHeifMotionPhotosAreSkipped() {
        val video = Synth.mp4(300)
        val sef = "MotionPhoto_Data".toByteArray() + video + ByteArray(20) + "SEFHxxxxSEFT".toByteArray()
        val samsung = Synth.jpeg(Synth.exif) + sef
        assertEquals(MotionScan.Unsupported(MotionUnsupported.SAMSUNG_TRAILER), MotionPhoto.scan(ArrayBytes(samsung)))
        // Google XMP on a Samsung file: still skipped, the trailer would be lost too.
        val both = Synth.jpeg(Synth.xmpSegment(Synth.v1Xmp(video.size + 32))) + video + ByteArray(20) + "SEFHxxxxSEFT".toByteArray()
        assertTrue((MotionPhoto.scan(ArrayBytes(both)) as MotionScan.Unsupported).reason == MotionUnsupported.SAMSUNG_TRAILER)

        val heif = Synth.u32(24) + "ftypheic".toByteArray() + ByteArray(12) + Synth.u32(16) + "meta".toByteArray() + ByteArray(8) +
            Synth.u32(108) + "mpvd".toByteArray() + video.copyOfRange(0, 100)
        assertEquals(MotionUnsupported.HEIF, (MotionPhoto.scan(ArrayBytes(heif)) as MotionScan.Unsupported).reason)
        val plainHeif = Synth.u32(24) + "ftypheic".toByteArray() + ByteArray(12) + Synth.u32(16) + "meta".toByteArray() + ByteArray(8)
        assertEquals(MotionScan.NotMotion, MotionPhoto.scan(ArrayBytes(plainHeif)))
    }

    @Test fun verificationCatchesAnyChangedByteOutsideTheXmp() {
        val video = Synth.mp4(300)
        val file = Synth.jpeg(Synth.exif, Synth.xmpSegment(Synth.v1Xmp(video.size))) + video
        val (layout, still) = still(file)
        val tampered = still.copyOf().also { it[it.size - 5] = (it[it.size - 5] + 1).toByte() } // In the scan data.
        assertFalse(MotionPhoto.verifyStill(ArrayBytes(file), layout, ArrayBytes(tampered)))
        assertFalse(MotionPhoto.verifyStill(ArrayBytes(file), layout, ArrayBytes(still.copyOfRange(0, still.size - 1))))
        // Writing the original's bytes back (with the video) fails: still a motion photo, and too long.
        assertFalse(MotionPhoto.verifyStill(ArrayBytes(file), layout, ArrayBytes(file)))
    }

    @Test fun rewriteNeverGrowsThePacket() {
        val xmp = Synth.v1Xmp(300)
        val rewritten = MotionPhoto.rewriteXmp(xmp)!!
        assertEquals(xmp.length, rewritten.length)
        // Without any motion declarations nothing changes at all.
        val plain = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/>"
        assertEquals(plain, MotionPhoto.rewriteXmp(plain))
    }
}
