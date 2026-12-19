package app.slidetodelete.data.audio

import app.slidetodelete.data.db.AudioRow
import app.slidetodelete.data.db.toModel
import app.slidetodelete.data.media.AudioKind
import app.slidetodelete.data.media.MediaItem

/** One audio file on the Audio screen with what the user (and the protection rules) decided about it. */
data class AudioEntry(
    val item: MediaItem,
    val isKept: Boolean = false,
    /** A favourite (while "Protect favourites" is on) or in a protected album: shown with a shield, never staged. */
    val isProtected: Boolean = false,
    /** Content hash read from original bytes, when the duplicate scan reached this file. */
    val fullHash: String? = null,
) {
    val id: Long get() = item.id
    val kind: AudioKind get() = item.audioKind ?: AudioKind.OTHER
}

/** The cards at the top of the Audio screen: one per [AudioKind], plus exact duplicates. */
enum class AudioCategory(val kind: AudioKind?) {
    MUSIC(AudioKind.MUSIC),
    RECORDINGS(AudioKind.RECORDING),
    CHAT(AudioKind.CHAT),
    PODCASTS(AudioKind.PODCAST),
    TONES(AudioKind.TONE),
    OTHER(AudioKind.OTHER),
    DUPLICATES(null),
}

data class CategorySummary(val category: AudioCategory, val count: Int, val bytes: Long)

/**
 * Identical audio files (same original-bytes hash). The keeper is a protected copy when there is one, otherwise the
 * oldest (first added, then lowest id). Kept and protected copies are never offered for removal.
 */
data class AudioDuplicateGroup(val hash: String, val items: List<AudioEntry>, val keeperId: Long) {
    val removable: List<AudioEntry> get() = items.filter { it.id != keeperId && !it.isKept && !it.isProtected }
    val reclaimableBytes: Long get() = removable.sumOf { it.item.sizeBytes }
}

enum class AudioSort { SIZE, DATE, DURATION, NAME }

/** A folder that holds audio, for the folder filter. */
data class AudioFolder(val bucketId: Long, val name: String?, val count: Int)

/** Everything the Audio screen shows, computed from one read of the audio rows. */
data class AudioSnapshot(
    /** Audio files not staged (staged ones wait in Review). */
    val entries: List<AudioEntry>,
    val categories: List<CategorySummary>,
    val duplicates: List<AudioDuplicateGroup>,
    val folders: List<AudioFolder>,
    /** True when at least one audio file has been hashed, i.e. the duplicate scan has run over audio. */
    val duplicateScanRan: Boolean,
) {
    val totalBytes: Long get() = entries.sumOf { it.item.sizeBytes }

    companion object {
        val Empty = AudioSnapshot(emptyList(), emptyList(), emptyList(), emptyList(), duplicateScanRan = false)
    }
}

/** Pure computations behind the Audio screen (unit-tested). */
object AudioAnalysis {

    fun snapshot(rows: List<AudioRow>): AudioSnapshot = snapshot(
        rows.filter { !it.isStaged }.map { AudioEntry(it.media.toModel(), it.isKept, it.isProtected, it.fullHash) },
        duplicateScanRan = rows.any { it.fullHash != null },
    )

    fun snapshot(entries: List<AudioEntry>, duplicateScanRan: Boolean): AudioSnapshot {
        val duplicates = duplicates(entries)
        val byKind = entries.groupBy { it.kind }
        val categories = AudioCategory.entries.map { category ->
            if (category == AudioCategory.DUPLICATES) {
                val removable = duplicates.flatMap { it.removable }
                CategorySummary(category, removable.size, removable.sumOf { it.item.sizeBytes })
            } else {
                val list = byKind[category.kind].orEmpty()
                CategorySummary(category, list.size, list.sumOf { it.item.sizeBytes })
            }
        }
        val folders = entries.filter { it.item.bucketId != null }
            .groupBy { it.item.bucketId!! }
            .map { (id, list) -> AudioFolder(id, list.firstNotNullOfOrNull { it.item.bucketName }, list.size) }
            .sortedWith(compareBy<AudioFolder, String?>(nullsLast(String.CASE_INSENSITIVE_ORDER)) { it.name }.thenBy { it.bucketId })
        return AudioSnapshot(entries, categories, duplicates, folders, duplicateScanRan)
    }

    /** Groups of 2+ files with the same original-bytes hash and size; groups with nothing removable are dropped. */
    fun duplicates(entries: List<AudioEntry>): List<AudioDuplicateGroup> =
        entries.filter { it.fullHash != null }
            .groupBy { it.fullHash!! to it.item.sizeBytes }
            .filterValues { it.size > 1 }
            .map { (key, members) ->
                val pool = members.filter { it.isProtected }.ifEmpty { members }
                val keeper = pool.minWith(compareBy<AudioEntry> { it.item.dateAddedSeconds }.thenBy { it.id })
                AudioDuplicateGroup(key.first, members.sortedBy { it.id }, keeper.id)
            }
            .filter { it.removable.isNotEmpty() }
            .sortedWith(compareByDescending<AudioDuplicateGroup> { it.reclaimableBytes }.thenBy { it.hash })

    /** The list under the cards: [category] (null = all) and folder [bucketId] (null = all), in [sort] order. */
    fun list(snapshot: AudioSnapshot, category: AudioCategory?, bucketId: Long?, sort: AudioSort): List<AudioEntry> {
        val base = when (category) {
            null -> snapshot.entries
            AudioCategory.DUPLICATES -> snapshot.duplicates.flatMap { it.items }
            else -> snapshot.entries.filter { it.kind == category.kind }
        }
        val inFolder = if (bucketId == null) base else base.filter { it.item.bucketId == bucketId }
        // Duplicates stay grouped (copies next to each other); everything else follows the chosen order.
        if (category == AudioCategory.DUPLICATES) return inFolder
        return inFolder.sortedWith(comparator(sort))
    }

    fun comparator(sort: AudioSort): Comparator<AudioEntry> = when (sort) {
        AudioSort.SIZE -> compareByDescending<AudioEntry> { it.item.sizeBytes }.thenByDescending { it.id }
        AudioSort.DATE -> compareByDescending<AudioEntry> { it.item.effectiveDateMillis }.thenByDescending { it.id }
        AudioSort.DURATION -> compareByDescending<AudioEntry> { it.item.durationMillis ?: -1L }.thenByDescending { it.item.sizeBytes }
            .thenByDescending { it.id }
        AudioSort.NAME -> compareBy<AudioEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.item.title ?: it.item.displayName }.thenBy { it.id }
    }
}
