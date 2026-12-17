package app.slidetodelete.data.files

import java.util.Locale

/**
 * Recognises names that browsers and file managers give to repeated downloads or copies, and pairs each such
 * file with an original of the same size in the same folder. A pair is only a candidate: callers must confirm a
 * full content-hash match before calling it a duplicate.
 */
object RedownloadMatcher {
    private val PATTERNS = listOf(
        // Most specific first: "name - Copy (2)" must not be read as "name - Copy" + " (2)".
        Regex("""^(.+?) - copy(?: \(\d{1,3}\))?$""", RegexOption.IGNORE_CASE), // "name - Copy", "name - Copy (2)"
        Regex("""^(.+?) ?\((\d{1,3})\)$"""), // "name (1)", "name(2)"
        Regex("""^(.+?)-(\d{1,2})$"""), // "name-1"
        Regex("""^(.+?) copy(?: \d{1,3})?$""", RegexOption.IGNORE_CASE), // "name copy", "name copy 2"
    )

    /** The name the original would have, e.g. "report (1).pdf" -> "report.pdf"; null if [name] is not a copy name. */
    fun originalName(name: String): String? {
        val dot = name.lastIndexOf('.')
        val (stem, ext) = if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
        for (pattern in PATTERNS) {
            val base = pattern.matchEntire(stem)?.groupValues?.get(1)?.trimEnd() ?: continue
            if (base.isNotEmpty()) return base + ext
        }
        return null
    }

    /** (copy, original) pairs in the same folder with equal, non-zero size. */
    fun candidates(files: Collection<FileEntry>): List<Pair<FileEntry, FileEntry>> {
        val byFolderAndName = files.associateBy { it.parentLocation to it.name.lowercase(Locale.ROOT) }
        return files.mapNotNull { copy ->
            val originalName = originalName(copy.name) ?: return@mapNotNull null
            val original = byFolderAndName[copy.parentLocation to originalName.lowercase(Locale.ROOT)] ?: return@mapNotNull null
            if (original.location == copy.location || original.sizeBytes != copy.sizeBytes || copy.sizeBytes <= 0) null else copy to original
        }
    }
}

/** What a downloads/documents scan sorts files into. A file can be in several categories. */
enum class DownloadCategory { APK, COPY, LARGE, OLD }

object DownloadClassifier {
    /** Large documents/archives start here. */
    const val LARGE_BYTES = 10_000_000L

    private val APK = setOf("apk", "apks", "xapk", "apkm")
    private val DOCUMENTS_AND_ARCHIVES = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf", "txt", "csv", "epub", "mobi",
        "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "iso", "img", "exe", "msi", "dmg", "bin",
    )
    private val MEDIA_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "dng", "avif",
        "mp4", "mkv", "mov", "webm", "3gp", "avi", "m4v",
    )

    fun extension(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    fun isApk(name: String) = extension(name) in APK

    fun isDocumentOrArchive(name: String) = extension(name) in DOCUMENTS_AND_ARCHIVES

    /** Photos and videos are handled by the media cleanups; the downloads card leaves them out. */
    fun isPhotoOrVideo(name: String, mimeType: String?): Boolean {
        val mime = mimeType?.lowercase(Locale.ROOT)
        return mime?.startsWith("image/") == true || mime?.startsWith("video/") == true || extension(name) in MEDIA_EXTENSIONS
    }

    fun isLarge(entry: FileEntry) = isDocumentOrArchive(entry.name) && entry.sizeBytes >= LARGE_BYTES

    fun isOld(entry: FileEntry, cutoffMillis: Long) = entry.modifiedMillis in 1 until cutoffMillis
}

/**
 * Picks a name for restoring [name] into a folder where it may already exist: "a.pdf", then "a (restored).pdf",
 * then "a (restored 2).pdf", ... Never returns a name for which [exists] is true.
 */
object RestoreNaming {
    fun available(name: String, exists: (String) -> Boolean): String {
        if (!exists(name)) return name
        val dot = name.lastIndexOf('.')
        val (stem, ext) = if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
        var n = 1
        while (true) {
            val candidate = if (n == 1) "$stem (restored)$ext" else "$stem (restored $n)$ext"
            if (!exists(candidate)) return candidate
            n++
        }
    }
}
