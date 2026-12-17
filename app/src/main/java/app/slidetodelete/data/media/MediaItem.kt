package app.slidetodelete.data.media

enum class MediaType { IMAGE, VIDEO }

/**
 * One photo or video as indexed from MediaStore. [uri] is the `content://` URI as a string so the model
 * stays free of Android types (use `uri.toUri()` at call sites).
 */
data class MediaItem(
    val id: Long,
    val type: MediaType,
    val uri: String,
    val displayName: String,
    val sizeBytes: Long,
    /** EXIF/container capture time in epoch millis, if MediaStore knows it. */
    val dateTakenMillis: Long?,
    /** Epoch seconds, as MediaStore stores them. */
    val dateAddedSeconds: Long,
    val dateModifiedSeconds: Long,
    val bucketId: Long?,
    val bucketName: String?,
    /** e.g. "DCIM/Camera/". */
    val relativePath: String?,
    val mimeType: String?,
    val width: Int?,
    val height: Int?,
    /** Videos only. */
    val durationMillis: Long?,
) {
    /** Best guess at when the item was created, in epoch millis. */
    val effectiveDateMillis: Long
        get() = dateTakenMillis ?: (dateModifiedSeconds.takeIf { it > 0 } ?: dateAddedSeconds) * 1000
}
