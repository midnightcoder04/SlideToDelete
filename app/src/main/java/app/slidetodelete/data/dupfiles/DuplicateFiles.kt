package app.slidetodelete.data.dupfiles

import app.slidetodelete.data.analysis.DuplicateGrouper
import app.slidetodelete.data.analysis.HashEntry
import app.slidetodelete.data.analysis.HashSource
import app.slidetodelete.data.db.FileHashEntity
import app.slidetodelete.data.files.FileEntry
import app.slidetodelete.data.files.RedownloadMatcher
import java.util.Locale

/**
 * One copy in a duplicate group: a file found by the scan ([file]), or an indexed media item ([mediaId]) with the same
 * bytes. Library media are shown but never selectable here: they belong to the media cleanups (Browse, Smart cleanup),
 * so this card never stages or counts them.
 */
data class DupMember(
    val key: String,
    val name: String,
    val folder: String,
    val sizeBytes: Long,
    val modifiedMillis: Long,
    val file: FileEntry? = null,
    val mediaId: Long? = null,
    val mediaUri: String? = null,
) {
    val inLibrary: Boolean get() = mediaId != null
}

/** Files with identical content (same size and full SHA-256). [defaultKeeper] follows [DuplicateFileRules.keeper]. */
data class DuplicateFileGroup(val hash: String, val sizeBytes: Long, val members: List<DupMember>, val defaultKeeper: String) {
    val hasLibraryCopy: Boolean get() = members.any { it.inLibrary }

    /** Copies "Select extra copies" picks: every file except the keeper; library copies always stay. */
    fun extras(keeper: String = defaultKeeper): List<DupMember> = members.filter { !it.inLibrary && it.key != keeper }

    fun reclaimable(keeper: String = defaultKeeper): Long = extras(keeper).sumOf { it.sizeBytes }
}

/** An indexed media item, for telling files the media cleanups already cover apart from the rest. */
data class LibraryMedia(val id: Long, val uri: String, val name: String, val relativePath: String?, val sizeBytes: Long, val modifiedMillis: Long)

/**
 * Rules of "Duplicate files". Pure, so they are unit-tested.
 *
 * Boundary with the media duplicates card: files that are indexed media (found in `media_item` by folder and name)
 * are left out of the scan's candidates, because the media duplicates card already groups them. Media of the same
 * size as a candidate file are added as library members so a document copy of a photo is found (cross-kind); both
 * sides are hashed with the same ContentHasher scheme, from original bytes. A group needs at least one non-library
 * file, so groups made only of library media never appear here.
 */
object DuplicateFileRules {
    /** Smaller files are skipped: they free almost nothing and are often app markers or configuration. */
    const val MIN_BYTES = 64L * 1024

    /** Stop listing after this many files (a scan of a whole volume stays bounded). */
    const val MAX_FILES = 200_000

    fun eligibleSize(size: Long) = size >= MIN_BYTES

    /**
     * Never scanned: hidden folders (any segment starting with '.', which includes the app trash `.SlideToDeleteTrash`
     * and `.thumbnails`) and `Android/data` / `Android/obb`. [path] is a folder path or readable label with '/'.
     */
    fun isExcluded(path: String): Boolean {
        val segments = path.split('/').filter { it.isNotEmpty() }
        if (segments.any { it.startsWith('.') }) return true
        return segments.zipWithNext().any { (a, b) ->
            a.equals("Android", ignoreCase = true) && (b.equals("data", ignoreCase = true) || b.equals("obb", ignoreCase = true))
        }
    }

    /** A cached row is only used for the file's current size and date. */
    fun cacheValid(row: FileHashEntity?, sizeBytes: Long, modifiedMillis: Long): Boolean =
        row != null && row.sizeBytes == sizeBytes && row.modifiedMillis == modifiedMillis

    /** Key that identifies an indexed media item by folder and name, case-insensitively (shared storage ignores case). */
    fun libraryKey(relativePath: String?, name: String): String {
        val folder = relativePath.orEmpty().trim('/').lowercase(Locale.ROOT)
        return "$folder/${name.lowercase(Locale.ROOT)}"
    }

    fun mediaKey(id: Long) = "media:$id"

    /** True for copy-style names ("a (1).pdf", "a - Copy.pdf"). */
    fun isCopyName(name: String) = RedownloadMatcher.originalName(name) != null

    /** True when the folder is (inside) a Download folder. */
    fun inDownloads(folder: String) =
        folder.split('/').any { it.equals("Download", ignoreCase = true) || it.equals("Downloads", ignoreCase = true) }

    /**
     * The copy to keep: a library copy if there is one (it stays anyway); otherwise prefer a copy outside Download,
     * then one without a copy-style name, then the oldest (unknown dates last), then the shortest path.
     */
    fun keeper(members: List<DupMember>): String {
        members.firstOrNull { it.inLibrary }?.let { return it.key }
        return members.minWith(
            compareBy<DupMember> { inDownloads(it.folder) }
                .thenBy { isCopyName(it.name) }
                .thenBy { if (it.modifiedMillis > 0) it.modifiedMillis else Long.MAX_VALUE }
                .thenBy { it.key.length }
                .thenBy { it.key },
        ).key
    }

    /** Members as [HashEntry] for [DuplicateGrouper] (ids are list positions). */
    fun entries(members: List<DupMember>, partial: (DupMember) -> String?, full: (DupMember) -> String?, failed: (DupMember) -> Boolean) =
        members.mapIndexed { i, m -> HashEntry(i.toLong(), m.sizeBytes, partial(m), full(m), failed(m), HashSource.ORIGINAL) }

    /** Which members need a partial hash: those sharing their size with another member and lacking one. */
    fun needingPartial(entries: List<HashEntry>) = DuplicateGrouper.needingPartial(entries)

    fun needingFull(entries: List<HashEntry>) = DuplicateGrouper.needingFull(entries)

    /**
     * Groups of identical content with at least one non-library file and at least two members, largest reclaimable
     * first. [hashOf] gives each member's full hash.
     */
    fun groups(members: List<DupMember>, entries: List<HashEntry>, hashOf: (DupMember) -> String): List<DuplicateFileGroup> =
        DuplicateGrouper.groups(entries)
            .map { ids -> ids.map { members[it.toInt()] } }
            .filter { group -> group.any { !it.inLibrary } }
            .map { group ->
                val sorted = group.sortedWith(compareBy<DupMember> { it.inLibrary.not() }.thenBy { it.key })
                DuplicateFileGroup(hashOf(sorted.first()), sorted.first().sizeBytes, sorted, keeper(sorted))
            }
            .sortedWith(compareByDescending<DuplicateFileGroup> { it.reclaimable() }.thenBy { it.hash })

    /** Reclaimable bytes for the quick-win hint, from cached (location, size, hash) rows: same rule as [groups]. */
    fun hintBytes(rows: List<Triple<String, Long, String>>): Pair<Int, Long> {
        var count = 0
        var bytes = 0L
        rows.groupBy { it.second to it.third }.values.filter { it.size > 1 }.forEach { group ->
            val files = group.filterNot { it.first.startsWith("media:") }
            if (files.isEmpty()) return@forEach
            val extra = if (files.size < group.size) files.size else files.size - 1
            count += extra
            bytes += extra * group.first().second
        }
        return count to bytes
    }
}
