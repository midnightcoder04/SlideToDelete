package app.slidetodelete.data.media

import app.slidetodelete.data.db.FolderTotal
import app.slidetodelete.data.db.TypeTotal

data class TypeSummary(val count: Int, val bytes: Long) {
    companion object {
        val Empty = TypeSummary(0, 0L)
    }
}

/**
 * Indexed photos vs videos, plus audio (only indexed with audio access). [totalCount] and [totalBytes] are the photo
 * and video library ("N photos and videos"); audio is reported on its own and has its own segment in the Home ring.
 */
data class MediaBreakdown(val photos: TypeSummary, val videos: TypeSummary, val audio: TypeSummary = TypeSummary.Empty) {
    val totalCount: Int get() = photos.count + videos.count
    val totalBytes: Long get() = photos.bytes + videos.bytes

    companion object {
        val Empty = MediaBreakdown(TypeSummary.Empty, TypeSummary.Empty)

        fun from(totals: List<TypeTotal>): MediaBreakdown {
            fun of(type: MediaType) = totals.filter { it.mediaType == type }
                .fold(TypeSummary.Empty) { acc, t -> TypeSummary(acc.count + t.itemCount, acc.bytes + t.totalBytes) }
            return MediaBreakdown(photos = of(MediaType.IMAGE), videos = of(MediaType.VIDEO), audio = of(MediaType.AUDIO))
        }
    }
}

/** One MediaStore bucket. [name] is null for items without a bucket name. */
data class FolderSummary(
    val bucketId: Long?,
    val name: String?,
    val itemCount: Int,
    val totalBytes: Long,
    val coverUri: String,
    val isProtected: Boolean = false,
)

fun FolderTotal.toSummary() = FolderSummary(
    bucketId = bucketId,
    name = bucketName?.takeIf { it.isNotBlank() },
    itemCount = itemCount,
    totalBytes = totalBytes,
    coverUri = coverUri,
    isProtected = isProtected,
)
