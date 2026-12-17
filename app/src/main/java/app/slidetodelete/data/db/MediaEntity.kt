package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType

/** Room mirror of MediaStore images and videos (trashed and pending items excluded). */
@Entity(
    tableName = "media_item",
    indices = [
        Index("bucket_id"),
        Index("size_bytes"),
        Index("media_type"),
    ],
)
data class MediaEntity(
    @PrimaryKey val id: Long,
    @ColumnInfo(name = "media_type") val mediaType: MediaType,
    val uri: String,
    @ColumnInfo(name = "display_name") val displayName: String,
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
)
