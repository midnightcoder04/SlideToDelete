package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.slidetodelete.data.media.AudioKind
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType

/**
 * Room mirror of MediaStore images and videos, and (since v8, when audio access is granted) audio files. Trashed and
 * pending items are excluded. Photo-and-video queries must say so explicitly (`MediaSql.IS_VISUAL`).
 *
 * The indices back the browser and deck sort orders (see DeckQueryBuilder.orderClause), so a page of a large library
 * is read in index order instead of sorting the whole table for every page. SQLite appends the rowid (`id`) to every
 * index, which provides the `id` tie-breaker of each order without listing it.
 */
@Entity(
    tableName = "media_item",
    indices = [
        Index("bucket_id"),
        Index("size_bytes"),
        Index("media_type"),
        Index("effective_date_millis"),
        Index("display_name"),
        Index("duration_millis", "size_bytes"),
    ],
)
data class MediaEntity(
    @PrimaryKey val id: Long,
    @ColumnInfo(name = "media_type") val mediaType: MediaType,
    val uri: String,
    /** NOCASE so the name sort (case-insensitive) can read its index. LIKE ignores column collation. */
    @ColumnInfo(name = "display_name", collate = ColumnInfo.NOCASE) val displayName: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "date_taken_millis") val dateTakenMillis: Long?,
    @ColumnInfo(name = "date_added_seconds") val dateAddedSeconds: Long,
    @ColumnInfo(name = "date_modified_seconds") val dateModifiedSeconds: Long,
    @ColumnInfo(name = "bucket_id") val bucketId: Long?,
    @ColumnInfo(name = "bucket_name") val bucketName: String?,
    @ColumnInfo(name = "relative_path") val relativePath: String?,
    @ColumnInfo(name = "mime_type") val mimeType: String?,
    val width: Int?,
    val height: Int?,
    @ColumnInfo(name = "duration_millis") val durationMillis: Long?,
    /**
     * Stored copy of MediaItem.effectiveDateMillis (date taken, else modified, else added) so date sorts, date
     * filters and month grouping can use an index. Always derived from the columns above; never set it directly.
     */
    @ColumnInfo(name = "effective_date_millis") val effectiveDateMillis: Long =
        dateTakenMillis ?: (dateModifiedSeconds.takeIf { it > 0 } ?: dateAddedSeconds) * 1000,
    // v8 columns. Declared last so a fresh table has the same column order as one migrated with ALTER TABLE.
    /** MediaStore IS_FAVORITE. Read by the protection rules (`MediaSql.IS_PROTECTED`). */
    @ColumnInfo(name = "is_favorite", defaultValue = "0") val isFavorite: Boolean = false,
    /** Audio only: an [AudioKind] name. */
    @ColumnInfo(name = "audio_kind") val audioKind: AudioKind? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
)

fun MediaEntity.toModel() = MediaItem(
    id = id,
    type = mediaType,
    uri = uri,
    displayName = displayName,
    sizeBytes = sizeBytes,
    dateTakenMillis = dateTakenMillis,
    dateAddedSeconds = dateAddedSeconds,
    dateModifiedSeconds = dateModifiedSeconds,
    bucketId = bucketId,
    bucketName = bucketName,
    relativePath = relativePath,
    mimeType = mimeType,
    width = width,
    height = height,
    durationMillis = durationMillis,
    isFavorite = isFavorite,
    audioKind = audioKind,
    title = title,
    artist = artist,
    album = album,
)

fun MediaItem.toEntity() = MediaEntity(
    id = id,
    mediaType = type,
    uri = uri,
    displayName = displayName,
    sizeBytes = sizeBytes,
    dateTakenMillis = dateTakenMillis,
    dateAddedSeconds = dateAddedSeconds,
    dateModifiedSeconds = dateModifiedSeconds,
    bucketId = bucketId,
    bucketName = bucketName,
    relativePath = relativePath,
    mimeType = mimeType,
    width = width,
    height = height,
    durationMillis = durationMillis,
    isFavorite = isFavorite,
    audioKind = audioKind,
    title = title,
    artist = artist,
    album = album,
)
