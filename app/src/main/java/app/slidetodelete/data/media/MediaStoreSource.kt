package app.slidetodelete.data.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Read-only MediaStore queries for images, videos and (with audio access) audio. Never writes to MediaStore. */
@Singleton
class MediaStoreSource @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val imagesUri: Uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    private val videosUri: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    private val audioUri: Uri = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

    /**
     * URIs to observe for changes (used as WorkManager content-URI triggers). Audio is always observed: without audio
     * access a change there only causes a sync that reads nothing new.
     */
    val observedUris: List<Uri> get() = listOf(imagesUri, videosUri, audioUri)

    /**
     * Reads every visible image and video, plus every audio file when [includeAudio] (the caller checked audio
     * access). Trashed and pending items are excluded explicitly so items already in the system trash never enter
     * the index. [onProgress] gets (rowsRead, totalRows).
     *
     * Ids: on Android 11+ every external volume lives in one MediaStore database whose `files` table gives images,
     * videos and audio a single `_ID` space, so an audio id can never equal an image or video id and the index keys
     * rows by that id. Each URI is built from the collection it was read from.
     */
    fun scanAll(includeAudio: Boolean = false, onProgress: (Int, Int) -> Unit = { _, _ -> }): List<MediaItem> {
        val resolver = context.contentResolver
        resolver.query(imagesUri, PROJECTION, queryArgs(), null).use { images ->
            resolver.query(videosUri, PROJECTION, queryArgs(), null).use { videos ->
                val audio = if (includeAudio) resolver.query(audioUri, AUDIO_PROJECTION, queryArgs(), null) else null
                audio.use {
                    val total = (images?.count ?: 0) + (videos?.count ?: 0) + (audio?.count ?: 0)
                    val out = ArrayList<MediaItem>(total)
                    var done = 0
                    val onRow = {
                        done++
                        if (done % PROGRESS_STEP == 0) onProgress(done, total)
                    }
                    images?.let { readAll(it, MediaType.IMAGE, imagesUri, out, onRow) }
                    videos?.let { readAll(it, MediaType.VIDEO, videosUri, out, onRow) }
                    audio?.let { readAudio(it, out, onRow) }
                    onProgress(total, total)
                    return out
                }
            }
        }
    }

    private fun queryArgs() = Bundle().apply {
        putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_EXCLUDE)
        putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE)
        putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.MediaColumns._ID} ASC")
    }

    private fun readAll(
        cursor: Cursor,
        type: MediaType,
        collection: Uri,
        out: MutableList<MediaItem>,
        onRow: () -> Unit,
    ) {
        val id = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        val name = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
        val size = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
        val taken = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
        val added = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
        val modified = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
        val bucketId = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_ID)
        val bucketName = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        val path = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
        val mime = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
        val width = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH)
        val height = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT)
        val duration = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION)
        val favorite = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_FAVORITE)

        while (cursor.moveToNext()) {
            onRow()
            val itemId = cursor.getLong(id)
            out += MediaItem(
                id = itemId,
                type = type,
                uri = ContentUris.withAppendedId(collection, itemId).toString(),
                displayName = cursor.getStringOrNull(name).orEmpty(),
                sizeBytes = cursor.getLongOrNull(size) ?: 0L,
                dateTakenMillis = cursor.getLongOrNull(taken)?.takeIf { it > 0 },
                dateAddedSeconds = cursor.getLongOrNull(added) ?: 0L,
                dateModifiedSeconds = cursor.getLongOrNull(modified) ?: 0L,
                bucketId = cursor.getLongOrNull(bucketId),
                bucketName = cursor.getStringOrNull(bucketName),
                relativePath = cursor.getStringOrNull(path),
                mimeType = cursor.getStringOrNull(mime),
                width = cursor.getIntOrNull(width)?.takeIf { it > 0 },
                height = cursor.getIntOrNull(height)?.takeIf { it > 0 },
                durationMillis = if (type == MediaType.VIDEO) cursor.getLongOrNull(duration) else null,
                isFavorite = (cursor.getIntOrNull(favorite) ?: 0) != 0,
            )
        }
    }

    private fun readAudio(cursor: Cursor, out: MutableList<MediaItem>, onRow: () -> Unit) {
        val id = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        val name = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
        val size = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
        val added = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
        val modified = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
        val bucketId = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_ID)
        val bucketName = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        val path = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
        val mime = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
        val duration = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION)
        val favorite = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_FAVORITE)
        val title = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.TITLE)
        val artist = cursor.getColumnIndexOrThrow(MediaStore.Audio.AudioColumns.ARTIST)
        val album = cursor.getColumnIndexOrThrow(MediaStore.Audio.AudioColumns.ALBUM)
        val isMusic = cursor.getColumnIndexOrThrow(MediaStore.Audio.AudioColumns.IS_MUSIC)
        val isPodcast = cursor.getColumnIndexOrThrow(MediaStore.Audio.AudioColumns.IS_PODCAST)
        val isAudiobook = cursor.getColumnIndexOrThrow(MediaStore.Audio.AudioColumns.IS_AUDIOBOOK)
        val isRingtone = cursor.getColumnIndexOrThrow(MediaStore.Audio.AudioColumns.IS_RINGTONE)
        val isNotification = cursor.getColumnIndexOrThrow(MediaStore.Audio.AudioColumns.IS_NOTIFICATION)
        val isAlarm = cursor.getColumnIndexOrThrow(MediaStore.Audio.AudioColumns.IS_ALARM)
        val isRecording = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            cursor.getColumnIndex(MediaStore.Audio.AudioColumns.IS_RECORDING).takeIf { it >= 0 }
        } else {
            null
        }

        while (cursor.moveToNext()) {
            onRow()
            val itemId = cursor.getLong(id)
            val relativePath = cursor.getStringOrNull(path)
            val mimeType = cursor.getStringOrNull(mime)
            fun flag(i: Int) = (cursor.getIntOrNull(i) ?: 0) != 0
            val flags = AudioFlags(
                isMusic = flag(isMusic),
                isRecording = isRecording?.let(::flag),
                isPodcast = flag(isPodcast),
                isAudiobook = flag(isAudiobook),
                isRingtone = flag(isRingtone),
                isNotification = flag(isNotification),
                isAlarm = flag(isAlarm),
            )
            out += MediaItem(
                id = itemId,
                type = MediaType.AUDIO,
                uri = ContentUris.withAppendedId(audioUri, itemId).toString(),
                displayName = cursor.getStringOrNull(name).orEmpty(),
                sizeBytes = cursor.getLongOrNull(size) ?: 0L,
                dateTakenMillis = null,
                dateAddedSeconds = cursor.getLongOrNull(added) ?: 0L,
                dateModifiedSeconds = cursor.getLongOrNull(modified) ?: 0L,
                bucketId = cursor.getLongOrNull(bucketId),
                bucketName = cursor.getStringOrNull(bucketName),
                relativePath = relativePath,
                mimeType = mimeType,
                width = null,
                height = null,
                durationMillis = cursor.getLongOrNull(duration)?.takeIf { it > 0 },
                isFavorite = flag(favorite),
                audioKind = AudioClassifier.classify(flags, relativePath, mimeType),
                title = cursor.getStringOrNull(title).tag(),
                artist = cursor.getStringOrNull(artist).tag(),
                album = cursor.getStringOrNull(album).tag(),
            )
        }
    }

    /** MediaStore reports missing tags as "<unknown>". */
    private fun String?.tag(): String? = this?.trim()?.takeIf { it.isNotEmpty() && it != MediaStore.UNKNOWN_STRING }

    private fun Cursor.getLongOrNull(i: Int): Long? = if (isNull(i)) null else getLong(i)
    private fun Cursor.getIntOrNull(i: Int): Int? = if (isNull(i)) null else getInt(i)
    private fun Cursor.getStringOrNull(i: Int): String? = if (isNull(i)) null else getString(i)

    private companion object {
        const val PROGRESS_STEP = 250

        val PROJECTION = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.BUCKET_ID,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.IS_FAVORITE,
        )

        /** No DATE_TAKEN, WIDTH or HEIGHT: they mean nothing for audio. IS_RECORDING exists from Android 12. */
        val AUDIO_PROJECTION: Array<String> = buildList {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.DATE_ADDED)
            add(MediaStore.MediaColumns.DATE_MODIFIED)
            add(MediaStore.MediaColumns.BUCKET_ID)
            add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            add(MediaStore.MediaColumns.RELATIVE_PATH)
            add(MediaStore.MediaColumns.MIME_TYPE)
            add(MediaStore.MediaColumns.DURATION)
            add(MediaStore.MediaColumns.IS_FAVORITE)
            add(MediaStore.MediaColumns.TITLE)
            add(MediaStore.Audio.AudioColumns.ARTIST)
            add(MediaStore.Audio.AudioColumns.ALBUM)
            add(MediaStore.Audio.AudioColumns.IS_MUSIC)
            add(MediaStore.Audio.AudioColumns.IS_PODCAST)
            add(MediaStore.Audio.AudioColumns.IS_AUDIOBOOK)
            add(MediaStore.Audio.AudioColumns.IS_RINGTONE)
            add(MediaStore.Audio.AudioColumns.IS_NOTIFICATION)
            add(MediaStore.Audio.AudioColumns.IS_ALARM)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(MediaStore.Audio.AudioColumns.IS_RECORDING)
        }.toTypedArray()
    }
}
