package app.slidetodelete.data.compress

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.OutputStream
import java.security.MessageDigest
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Random read access to a file's bytes, so the parser never loads a whole photo. [read] returns fewer bytes than asked
 * only at the end of the file.
 */
interface RandomBytes {
    val size: Long
    fun read(position: Long, length: Int): ByteArray
}

class ArrayBytes(private val bytes: ByteArray) : RandomBytes {
    override val size: Long get() = bytes.size.toLong()
    override fun read(position: Long, length: Int): ByteArray {
        if (position >= bytes.size || length <= 0) return ByteArray(0)
        val from = position.toInt()
        return bytes.copyOfRange(from, minOf(bytes.size, from + length))
    }
}

/** A file opened read-only (a MediaStore file descriptor's channel). */
class ChannelBytes(private val channel: java.nio.channels.FileChannel) : RandomBytes {
    override val size: Long = channel.size()
    override fun read(position: Long, length: Int): ByteArray {
        if (position >= size || length <= 0) return ByteArray(0)
        val buffer = java.nio.ByteBuffer.allocate(minOf(length.toLong(), size - position).toInt())
        while (buffer.hasRemaining()) {
            if (channel.read(buffer, position + buffer.position()) < 0) break
        }
        return if (buffer.position() == buffer.capacity()) buffer.array() else buffer.array().copyOf(buffer.position())
    }
}

/** The container formats a motion photo can come in. */
enum class MotionFormat {
    /** Google Motion Photo format 1.0: `Camera:MotionPhoto` plus a `Container:Directory` item with the video's length. */
    MOTION_PHOTO_V1,

    /** The older Google MicroVideo: `Camera:MicroVideo` with `MicroVideoOffset` (bytes from the video start to the end). */
    MICRO_VIDEO,
}

/** Why a motion photo cannot be turned into a still. Stored by ordinal offset in media_analysis.motion_state; append only. */
enum class MotionUnsupported {
    /** HEIC/AVIF motion photo: its XMP lives in an ISOBMFF item located through `iloc`; not rewritten. */
    HEIF,

    /** Samsung's trailer format (SEF): undocumented records after the video, which truncation would also drop. */
    SAMSUNG_TRAILER,

    /** The motion photo declarations are in extended XMP, which cannot be edited without breaking its GUID. */
    EXTENDED_XMP,

    /** The file's layout does not match what the XMP declares (lengths, item order, no MP4 where the video should be). */
    LAYOUT,

    /** The XMP could not be parsed, or could not be rewritten into a valid packet of the same length. */
    MALFORMED_XMP,

    /** The file ends before the JPEG or the declared video does. */
    TRUNCATED,
}

/**
 * Where everything is in a convertible motion photo. The still is bytes `[0, videoStart)` of the original with the XMP
 * packet at `[xmpStart, xmpStart + rewrittenXmp.size)` replaced by [rewrittenXmp], which has exactly the original
 * packet's length: no other byte moves, so EXIF, ICC profile, MPF offsets, the scan data and any gain map stay
 * byte-identical and valid.
 */
class MotionLayout(
    val format: MotionFormat,
    val fileSize: Long,
    val videoStart: Long,
    /** End of the primary JPEG (after its EOI marker). */
    val primaryEnd: Long,
    val xmpStart: Long,
    val rewrittenXmp: ByteArray,
    /** Secondary items kept in front of the video (an Ultra HDR gain map), by semantic. */
    val keptItems: List<String>,
) {
    val videoBytes: Long get() = fileSize - videoStart
    val stillBytes: Long get() = videoStart
    val xmpEnd: Long get() = xmpStart + rewrittenXmp.size
}

sealed interface MotionScan {
    data object NotMotion : MotionScan
    data class Convertible(val layout: MotionLayout) : MotionScan

    /** A motion photo this app does not convert; [videoBytes] when the embedded clip's size is known anyway. */
    data class Unsupported(val reason: MotionUnsupported, val videoBytes: Long? = null) : MotionScan
}

/**
 * Pure parser and writer for "motion photo to still". Follows the Motion Photo format 1.0 specification
 * (developer.android.com/media/platform/motion-photo-format):
 * - the primary image's XMP carries `Camera:MotionPhoto` (1 = motion photo; 0 or absent = not one) and a
 *   `Container:Directory` whose first item is the primary image (optional `Padding`) and whose secondary items carry
 *   `Length`; the `MotionPhoto` item is the video and must be the last bytes of the file;
 * - an Ultra HDR primary also lists a `GainMap` item, placed before the video item;
 * - item positions are the primary image's length plus its padding plus the lengths of the preceding items;
 * - the MicroVideo properties are the earlier format (`MicroVideoOffset` = bytes from the video start to the end).
 *
 * The still keeps everything up to the video (so a gain map survives) and replaces the XMP packet by one of the same
 * length that no longer declares a motion photo or lists the video item.
 */
object MotionPhoto {

    const val CAMERA_NS = "http://ns.google.com/photos/1.0/camera/"
    const val CONTAINER_NS = "http://ns.google.com/photos/1.0/container/"
    const val ITEM_NS = "http://ns.google.com/photos/1.0/container/item/"
    private const val RDF_NS = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"

    private val XMP_SIGNATURE = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1)
    private val EXTENDED_SIGNATURE = "http://ns.adobe.com/xmp/extension/\u0000".toByteArray(Charsets.ISO_8859_1)

    /** Camera properties removed from the still: the motion photo flags and the old MicroVideo set. */
    private val CAMERA_PROPERTIES = listOf(
        "MotionPhotoPresentationTimestampUs", "MotionPhotoVersion", "MotionPhoto",
        "MicroVideoPresentationTimestampUs", "MicroVideoVersion", "MicroVideoOffset", "MicroVideo",
    )

    private const val CHUNK = 64 * 1024

    // --- Scanning -------------------------------------------------------------------------------------------------

    fun scan(source: RandomBytes): MotionScan {
        val head = source.read(0, 16)
        if (head.size >= 12 && String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp") return scanHeif(source)
        if (head.size < 4 || head[0] != 0xFF.toByte() || head[1] != 0xD8.toByte()) return MotionScan.NotMotion
        val segments = jpegSegments(source) ?: return if (hasSamsungTrailer(source)) unsupported(MotionUnsupported.SAMSUNG_TRAILER) else MotionScan.NotMotion
        val xmp = segments.xmp
        val main = xmp?.let { parseXmp(it.text) }
        val extendedText = segments.extendedText()
        val samsung = hasSamsungTrailer(source)

        if (xmp == null || main == null) {
            if (xmp != null && mentionsMotion(xmp.text)) return unsupported(MotionUnsupported.MALFORMED_XMP)
            if (extendedText != null && mentionsMotion(extendedText)) return unsupported(MotionUnsupported.EXTENDED_XMP)
            return if (samsung) unsupported(MotionUnsupported.SAMSUNG_TRAILER) else MotionScan.NotMotion
        }
        if (!main.isMotion) {
            val extended = extendedText?.let { parseXmp(it) }
            if (extended?.isMotion == true || (extended == null && extendedText != null && mentionsMotion(extendedText))) {
                return unsupported(MotionUnsupported.EXTENDED_XMP)
            }
            return if (samsung) unsupported(MotionUnsupported.SAMSUNG_TRAILER) else MotionScan.NotMotion
        }

        val (format, videoLength) = main.videoLocation() ?: return unsupported(MotionUnsupported.LAYOUT)
        val size = source.size
        if (videoLength <= 0 || videoLength >= size) return unsupported(MotionUnsupported.TRUNCATED)
        if (samsung) return unsupported(MotionUnsupported.SAMSUNG_TRAILER, videoLength)
        val videoStart = size - videoLength
        if (!isMp4At(source, videoStart)) return unsupported(MotionUnsupported.LAYOUT, videoLength)
        if (videoStart <= segments.sosOffset) return unsupported(MotionUnsupported.LAYOUT, videoLength)
        val primaryEnd = primaryEnd(source, segments.sosOffset) ?: return unsupported(MotionUnsupported.TRUNCATED, videoLength)
        if (primaryEnd > videoStart) return unsupported(MotionUnsupported.LAYOUT, videoLength)

        val kept = when (format) {
            MotionFormat.MOTION_PHOTO_V1 -> {
                val items = main.items
                // Primary first, video last and only once, everything in between with a length.
                if (items.isEmpty() || items.first().semantic != "Primary" || items.last().semantic != "MotionPhoto") {
                    return unsupported(MotionUnsupported.LAYOUT, videoLength)
                }
                if (items.count { it.semantic == "MotionPhoto" } != 1 || items.count { it.semantic == "Primary" } != 1) {
                    return unsupported(MotionUnsupported.LAYOUT, videoLength)
                }
                val between = items.subList(1, items.size - 1)
                if (between.any { (it.length ?: -1L) < 0L }) return unsupported(MotionUnsupported.LAYOUT, videoLength)
                var position = primaryEnd + (items.first().padding ?: 0L)
                for (item in between) {
                    val length = item.length!!
                    // Length 0 shares the previous item's data; otherwise an image item must start like a JPEG.
                    if (length > 0 && item.mime.equals("image/jpeg", ignoreCase = true) && !isJpegAt(source, position)) {
                        return unsupported(MotionUnsupported.LAYOUT, videoLength)
                    }
                    position += length
                }
                if (position != videoStart) return unsupported(MotionUnsupported.LAYOUT, videoLength)
                between.map { it.semantic.orEmpty() }
            }
            MotionFormat.MICRO_VIDEO -> {
                // The earlier format has no directory: the video follows the JPEG directly.
                if (primaryEnd != videoStart) return unsupported(MotionUnsupported.LAYOUT, videoLength)
                emptyList()
            }
        }

        val rewritten = rewriteXmp(xmp.text) ?: return unsupported(MotionUnsupported.MALFORMED_XMP, videoLength)
        val check = parseXmp(rewritten) ?: return unsupported(MotionUnsupported.MALFORMED_XMP, videoLength)
        val keptBefore = main.items.filter { it.semantic != "MotionPhoto" }
        if (check.isMotion || check.items != keptBefore) return unsupported(MotionUnsupported.MALFORMED_XMP, videoLength)
        val bytes = rewritten.toByteArray(Charsets.ISO_8859_1)
        if (bytes.size != xmp.length) return unsupported(MotionUnsupported.MALFORMED_XMP, videoLength)
        return MotionScan.Convertible(MotionLayout(format, size, videoStart, primaryEnd, xmp.start, bytes, kept))
    }

    private fun unsupported(reason: MotionUnsupported, videoBytes: Long? = null) = MotionScan.Unsupported(reason, videoBytes)

    /** HEIC/AVIF: a motion photo ends with a top-level `mpvd` box. Detected (for the count), never converted. */
    private fun scanHeif(source: RandomBytes): MotionScan {
        var pos = 0L
        var boxes = 0
        while (pos + 8 <= source.size && boxes < 64) {
            val header = source.read(pos, 16)
            if (header.size < 8) break
            var length = u32(header, 0)
            val type = String(header, 4, 4, Charsets.ISO_8859_1)
            if (length == 1L && header.size >= 16) length = u64(header, 8)
            if (type == "mpvd") return unsupported(MotionUnsupported.HEIF, (source.size - pos - 8).coerceAtLeast(0))
            if (length < 8) break
            pos += length
            boxes++
        }
        return MotionScan.NotMotion
    }

    // --- Writing and checking -------------------------------------------------------------------------------------

    /** Writes the still for [layout] to [out]: the original's bytes up to the video, with the rewritten XMP packet. */
    fun writeStill(source: RandomBytes, layout: MotionLayout, out: OutputStream, checkCancelled: () -> Unit = {}) {
        copyRange(source, 0, layout.xmpStart, out, checkCancelled)
        out.write(layout.rewrittenXmp)
        copyRange(source, layout.xmpEnd, layout.videoStart, out, checkCancelled)
    }

    /**
     * Checks a written still against its original: exactly [MotionLayout.stillBytes] long; every byte outside the XMP
     * packet identical to the original's (the scan data, EXIF, ICC profile and any gain map, compared by SHA-256 of
     * both ranges); the XMP packet the one planned; and parsed again, it is no longer a motion photo and its JPEG ends
     * where the original's did.
     */
    fun verifyStill(original: RandomBytes, layout: MotionLayout, still: RandomBytes): Boolean {
        if (still.size != layout.stillBytes) return false
        val ranges = listOf(0L to layout.xmpStart, layout.xmpEnd to layout.videoStart)
        for ((from, to) in ranges) {
            if (!digest(original, from, to).contentEquals(digest(still, from, to))) return false
        }
        if (!still.read(layout.xmpStart, layout.rewrittenXmp.size).contentEquals(layout.rewrittenXmp)) return false
        if (scan(still) != MotionScan.NotMotion) return false
        val segments = jpegSegments(still) ?: return false
        return primaryEnd(still, segments.sosOffset) == layout.primaryEnd
    }

    fun digest(source: RandomBytes, from: Long, to: Long): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        var pos = from
        while (pos < to) {
            val chunk = source.read(pos, minOf(CHUNK.toLong(), to - pos).toInt())
            if (chunk.isEmpty()) break
            md.update(chunk)
            pos += chunk.size
        }
        return md.digest()
    }

    private fun copyRange(source: RandomBytes, from: Long, to: Long, out: OutputStream, checkCancelled: () -> Unit) {
        var pos = from
        while (pos < to) {
            checkCancelled()
            val chunk = source.read(pos, minOf(CHUNK.toLong(), to - pos).toInt())
            if (chunk.isEmpty()) throw java.io.IOException("unexpected end of file")
            out.write(chunk)
            pos += chunk.size
        }
    }

    // --- JPEG structure -------------------------------------------------------------------------------------------

    /** The main XMP packet: its offset in the file, length and text (ISO-8859-1, so characters map 1:1 to bytes). */
    class XmpPacket(val start: Long, val length: Int, val text: String)

    private class ExtendedChunk(val guid: String, val offset: Long, val data: ByteArray)

    private class Segments(val xmp: XmpPacket?, val extended: List<ExtendedChunk>, val sosOffset: Long) {
        fun extendedText(): String? {
            if (extended.isEmpty()) return null
            val guid = extended.first().guid
            return extended.filter { it.guid == guid }.sortedBy { it.offset }
                .joinToString("") { String(it.data, Charsets.ISO_8859_1) }
        }
    }

    /** Walks the segments before the first scan. Null when this is not a well-formed JPEG header. */
    private fun jpegSegments(source: RandomBytes): Segments? {
        var pos = 2L
        var xmp: XmpPacket? = null
        val extended = ArrayList<ExtendedChunk>()
        while (pos + 4 <= source.size) {
            val header = source.read(pos, 4)
            if (header.size < 4 || header[0] != 0xFF.toByte()) return null
            val marker = header[1].toInt() and 0xFF
            if (marker == 0xFF) {
                pos++ // Fill byte.
                continue
            }
            if (marker == 0xD9 || marker in 0xD0..0xD7 || marker == 0x01) return null // No image data before the end.
            val length = u16(header, 2)
            if (length < 2) return null
            if (marker == 0xDA) return Segments(xmp, extended, pos)
            if (pos + 2 + length > source.size) return null
            if (marker == 0xE1) {
                val payloadStart = pos + 4
                val payloadLength = length - 2
                val sig = source.read(payloadStart, EXTENDED_SIGNATURE.size)
                when {
                    xmp == null && startsWith(sig, XMP_SIGNATURE) -> {
                        val start = payloadStart + XMP_SIGNATURE.size
                        val bytes = source.read(start, payloadLength - XMP_SIGNATURE.size)
                        xmp = XmpPacket(start, bytes.size, String(bytes, Charsets.ISO_8859_1))
                    }
                    startsWith(sig, EXTENDED_SIGNATURE) && payloadLength > EXTENDED_SIGNATURE.size + 40 -> {
                        val body = source.read(payloadStart + EXTENDED_SIGNATURE.size, payloadLength - EXTENDED_SIGNATURE.size)
                        if (body.size >= 40) {
                            extended += ExtendedChunk(String(body, 0, 32, Charsets.ISO_8859_1), u32(body, 36), body.copyOfRange(40, body.size))
                        }
                    }
                }
            }
            pos += 2 + length
        }
        return null
    }

    /**
     * Offset just after the primary image's EOI, scanning from the first SOS: entropy-coded data (with byte stuffing
     * and restart markers) and any further table or scan segments of a progressive JPEG. Null when the file ends first.
     */
    fun primaryEnd(source: RandomBytes, sosOffset: Long): Long? {
        var pos = sosOffset
        while (true) {
            // pos is at a marker segment with a length (SOS, DHT, DQT, DRI, ...).
            val header = source.read(pos, 4)
            if (header.size < 4 || header[0] != 0xFF.toByte()) return null
            val marker = header[1].toInt() and 0xFF
            if (marker == 0xD9) return pos + 2
            val length = u16(header, 2)
            if (length < 2) return null
            pos += 2 + length
            if (marker != 0xDA) continue
            // Entropy-coded data until the next marker that is not stuffing or a restart.
            var found = -1L
            while (found < 0) {
                val chunk = source.read(pos, CHUNK)
                if (chunk.size < 2) return null
                var i = 0
                while (i < chunk.size - 1) {
                    if (chunk[i] == 0xFF.toByte()) {
                        val next = chunk[i + 1].toInt() and 0xFF
                        if (next != 0x00 && next !in 0xD0..0xD7 && next != 0xFF) {
                            found = pos + i
                            break
                        }
                    }
                    i++
                }
                if (found < 0) pos += chunk.size - 1 // Keep the last byte: it may be an FF.
            }
            pos = found
            val m = source.read(pos, 2)
            if (m.size < 2) return null
            if ((m[1].toInt() and 0xFF) == 0xD9) return pos + 2
        }
    }

    private fun isMp4At(source: RandomBytes, position: Long): Boolean {
        val box = source.read(position, 8)
        return box.size == 8 && String(box, 4, 4, Charsets.ISO_8859_1) == "ftyp"
    }

    private fun isJpegAt(source: RandomBytes, position: Long): Boolean {
        val soi = source.read(position, 2)
        return soi.size == 2 && soi[0] == 0xFF.toByte() && soi[1] == 0xD8.toByte()
    }

    /** Samsung's SEF trailer ends with "SEFT"; older Samsung motion photos also carry a "MotionPhoto_Data" marker. */
    private fun hasSamsungTrailer(source: RandomBytes): Boolean {
        if (source.size < 8) return false
        val tail = source.read(source.size - 4, 4)
        return tail.size == 4 && String(tail, Charsets.ISO_8859_1) == "SEFT"
    }

    private fun mentionsMotion(text: String) =
        text.contains(CAMERA_NS) && (text.contains("MotionPhoto") || text.contains("MicroVideo"))

    // --- XMP --------------------------------------------------------------------------------------------------------

    data class DirectoryItem(val mime: String?, val semantic: String?, val length: Long?, val padding: Long?)

    class XmpInfo(
        val motionPhoto: Long?,
        val microVideo: Long?,
        val microVideoOffset: Long?,
        val items: List<DirectoryItem>,
    ) {
        /** Spec: MotionPhoto 1 means motion photo; 0, negative or any other value means not one. */
        val isMotion: Boolean get() = motionPhoto == 1L || (motionPhoto == null && microVideo == 1L)

        /** Format and video length in bytes, or null when the declarations do not locate a video. */
        fun videoLocation(): Pair<MotionFormat, Long>? {
            if (motionPhoto == 1L) {
                val video = items.filter { it.semantic == "MotionPhoto" }
                if (video.size == 1 && (video[0].length ?: 0L) > 0L) return MotionFormat.MOTION_PHOTO_V1 to video[0].length!!
                // A V1 flag without a directory item: only the older offset can still locate the video.
                if (items.isEmpty() && microVideo == 1L && (microVideoOffset ?: 0L) > 0L) return MotionFormat.MICRO_VIDEO to microVideoOffset!!
                return null
            }
            if (microVideo == 1L && (microVideoOffset ?: 0L) > 0L) return MotionFormat.MICRO_VIDEO to microVideoOffset!!
            return null
        }
    }

    /** Reads the motion-photo properties of an XMP packet, whatever prefixes it uses. Null when it is not valid XML. */
    fun parseXmp(text: String): XmpInfo? {
        if (text.contains("<!DOCTYPE") || text.contains("<!ENTITY")) return null // No DTDs: nothing to expand.
        val start = text.indexOf('<')
        if (start < 0) return null
        val doc = try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
            }
            // The packet's bytes are UTF-8; ISO-8859-1 text maps back to them 1:1.
            factory.newDocumentBuilder().parse(ByteArrayInputStream(text.substring(start).trimEnd('\u0000').toByteArray(Charsets.ISO_8859_1)))
        } catch (_: Exception) {
            return null
        }
        val root = doc.documentElement ?: return null
        fun property(ns: String, name: String): Long? {
            val values = ArrayList<String>()
            walk(root) { e ->
                e.getAttributeNodeNS(ns, name)?.let { values += it.value }
                if (e.namespaceURI == ns && e.localName == name) values += e.textContent
            }
            return values.firstNotNullOfOrNull { it.trim().toLongOrNull() } ?: if (values.isNotEmpty()) 0L else null
        }
        val items = ArrayList<DirectoryItem>()
        walk(root) { e ->
            if (e.namespaceURI == CONTAINER_NS && e.localName == "Directory") {
                walk(e) { li ->
                    if (li.namespaceURI == RDF_NS && li.localName == "li") items += item(li)
                }
            }
        }
        return XmpInfo(property(CAMERA_NS, "MotionPhoto"), property(CAMERA_NS, "MicroVideo"), property(CAMERA_NS, "MicroVideoOffset"), items)
    }

    /** One directory entry: attributes of the li itself, of a Container:Item inside it, or child elements. */
    private fun item(li: Element): DirectoryItem {
        fun value(name: String): String? {
            var found: String? = null
            walk(li) { e ->
                if (found == null) {
                    e.getAttributeNodeNS(ITEM_NS, name)?.let { found = it.value }
                    if (found == null && e.namespaceURI == ITEM_NS && e.localName == name) found = e.textContent
                }
            }
            return found?.trim()
        }
        return DirectoryItem(value("Mime"), value("Semantic"), value("Length")?.toLongOrNull(), value("Padding")?.toLongOrNull())
    }

    private fun walk(element: Element, visit: (Element) -> Unit) {
        visit(element)
        var child: Node? = element.firstChild
        while (child != null) {
            if (child is Element) walk(child, visit)
            child = child.nextSibling
        }
    }

    /**
     * The packet without the motion photo declarations, padded with spaces to the original length (XMP packets are
     * meant to be padded so they can be edited in place). Null when the edit would not fit or the markup is not one
     * this can edit safely.
     */
    fun rewriteXmp(text: String): String? {
        val cameraPrefixes = prefixesFor(text, CAMERA_NS)
        val itemPrefixes = prefixesFor(text, ITEM_NS)
        val rdfPrefixes = prefixesFor(text, RDF_NS).ifEmpty { listOf("rdf") }
        var out = text
        for (prefix in cameraPrefixes) {
            for (name in CAMERA_PROPERTIES) {
                val p = Regex.escape(prefix)
                out = out.replace(Regex("""\s+$p:$name\s*=\s*("[^"]*"|'[^']*')"""), "")
                out = out.replace(Regex("""\s*<$p:$name(\s[^>]*)?>[^<]*</$p:$name>"""), "")
                out = out.replace(Regex("""\s*<$p:$name(\s[^>]*)?/>"""), "")
            }
        }
        // The directory entry of the video.
        for (rdf in rdfPrefixes) {
            val r = Regex.escape(rdf)
            val li = Regex("""\s*<$r:li\b[^>]*?(/>|>.*?</$r:li>)""", RegexOption.DOT_MATCHES_ALL)
            out = li.replace(out) { m -> if (itemPrefixes.any { isVideoItem(m.value, it) }) "" else m.value }
        }
        val padding = text.length - out.length
        if (padding < 0) return null
        val end = out.lastIndexOf("<?xpacket end")
        val pad = " ".repeat(padding)
        return if (end >= 0) out.substring(0, end) + pad + out.substring(end) else out + pad
    }

    private fun isVideoItem(markup: String, prefix: String): Boolean {
        val p = Regex.escape(prefix)
        return Regex("""$p:Semantic\s*=\s*("MotionPhoto"|'MotionPhoto')""").containsMatchIn(markup) ||
            Regex("""<$p:Semantic>\s*MotionPhoto\s*</$p:Semantic>""").containsMatchIn(markup)
    }

    private fun prefixesFor(text: String, namespace: String): List<String> =
        Regex("""xmlns:([A-Za-z_][\w.\-]*)\s*=\s*["']${Regex.escape(namespace)}["']""").findAll(text).map { it.groupValues[1] }.distinct().toList()

    // --- Bytes ------------------------------------------------------------------------------------------------------

    private fun startsWith(bytes: ByteArray, prefix: ByteArray): Boolean =
        bytes.size >= prefix.size && prefix.indices.all { bytes[it] == prefix[it] }

    private fun u16(b: ByteArray, at: Int): Int = ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)

    private fun u32(b: ByteArray, at: Int): Long =
        ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or
            ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)

    private fun u64(b: ByteArray, at: Int): Long = (u32(b, at) shl 32) or u32(b, at + 4)
}
