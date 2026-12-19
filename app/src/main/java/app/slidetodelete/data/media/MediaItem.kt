package app.slidetodelete.data.media

/**
 * Stored by name in `media_item.media_type`. [AUDIO] was added in schema v8; every photo-and-video query names
 * IMAGE and VIDEO explicitly (see `MediaSql.IS_VISUAL`), so audio rows never show up where photos and videos are meant.
 */
enum class MediaType { IMAGE, VIDEO, AUDIO }

/**
 * What an audio file is, derived once at index time from MediaStore's flags and its folder (see [AudioClassifier]).
 * Stored by name in `media_item.audio_kind`; null for images and videos.
 */
enum class AudioKind { MUSIC, RECORDING, CHAT, PODCAST, TONE, OTHER }

/**
 * One photo, video or audio file as indexed from MediaStore. [uri] is the `content://` URI as a string so the model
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
    /** Videos and audio. */
    val durationMillis: Long?,
    /** MediaStore IS_FAVORITE (starred in the gallery or music app). Protected from cleanup suggestions by default. */
    val isFavorite: Boolean = false,
    /** Audio only. */
    val audioKind: AudioKind? = null,
    /** Audio tags (MediaStore TITLE, ARTIST, ALBUM); null for images and videos and for untagged files. */
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
) {
    /** Best guess at when the item was created, in epoch millis. */
    val effectiveDateMillis: Long
        get() = dateTakenMillis ?: (dateModifiedSeconds.takeIf { it > 0 } ?: dateAddedSeconds) * 1000
}
