package app.slidetodelete.feature.home

import app.slidetodelete.data.media.MediaBreakdown
import app.slidetodelete.data.storage.DeviceStorage

/**
 * How the phone's storage splits for the home ring, as fractions of the total that add up to at most 1:
 * photos, videos, everything else that is used (apps, system, other files) and free space.
 *
 * The media index and the storage totals are read separately, so media can briefly exceed "used"; shares are
 * clamped so the ring never overflows.
 */
data class StorageShares(val photos: Float, val videos: Float, val other: Float, val free: Float, val usedPercent: Int) {
    companion object {
        val Empty = StorageShares(0f, 0f, 0f, 0f, 0)

        fun of(storage: DeviceStorage, media: MediaBreakdown): StorageShares {
            val total = storage.totalBytes
            if (total <= 0L) return Empty
            val used = storage.usedBytes.coerceAtMost(total)
            val photos = media.photos.bytes.coerceIn(0L, used)
            val videos = media.videos.bytes.coerceIn(0L, used - photos)
            val other = (used - photos - videos).coerceAtLeast(0L)
            val t = total.toDouble()
            return StorageShares(
                photos = (photos / t).toFloat(),
                videos = (videos / t).toFloat(),
                other = (other / t).toFloat(),
                free = ((total - used) / t).toFloat(),
                usedPercent = Math.round(used * 100.0 / t).toInt().coerceIn(0, 100),
            )
        }
    }
}
