package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.slidetodelete.data.stats.FreedSource

/** How a non-media file is reached. */
enum class FileBackend {
    /** A path on a volume, reachable with all-files access (Tier 3, `full` flavor only). */
    LOCAL,

    /** A document inside a folder the user granted through the system picker (Tier 2). */
    DOCUMENT,
}

/**
 * A non-media file the user staged for deletion (schema v4). Non-media files have no MediaStore id, so they
 * are staged here rather than in `staged_deletion`, keyed by [location]: an absolute path for [FileBackend.LOCAL],
 * a document URI for [FileBackend.DOCUMENT]. [sizeBytes] and [modifiedMillis] are what the user saw; a commit
 * skips the file if it changed since.
 */
@Entity(tableName = "staged_file", indices = [Index("staged_at_millis")])
data class StagedFileEntity(
    @PrimaryKey val location: String,
    val backend: FileBackend,
    /** Granted tree URI for documents; null for local files. */
    @ColumnInfo(name = "tree_uri") val treeUri: String?,
    /** Parent directory path or parent document URI. */
    @ColumnInfo(name = "parent_location") val parentLocation: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "modified_millis") val modifiedMillis: Long,
    @ColumnInfo(name = "staged_at_millis") val stagedAtMillis: Long,
    /** Where it was staged from, e.g. "smart:downloads". Informational only. */
    @ColumnInfo(name = "source_key") val sourceKey: String,
)

/** Lifecycle of an app-trash record. */
enum class TrashRecordState {
    /** Written before the move starts; reconciled on the next start if the app died mid-move. */
    PENDING,

    /** The file sits in the app trash. */
    TRASHED,
}

/**
 * One non-media file in the app-managed trash (schema v4). [trashedLocation] is the trashed file's path for
 * [FileBackend.LOCAL], and for [FileBackend.DOCUMENT] the per-record folder document (inside the tree's trash
 * folder) that holds it. Restore puts the file back at [originalParent]/[originalName], renaming on collision.
 */
@Entity(tableName = "file_trash", indices = [Index("trashed_at_millis")])
data class FileTrashEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val backend: FileBackend,
    val state: TrashRecordState,
    @ColumnInfo(name = "tree_uri") val treeUri: String?,
    @ColumnInfo(name = "original_parent") val originalParent: String,
    @ColumnInfo(name = "original_name") val originalName: String,
    @ColumnInfo(name = "trashed_location") val trashedLocation: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "trashed_at_millis") val trashedAtMillis: Long,
    /**
     * What committing it was counted as (schema v10): [FreedSource.FILES] for files deleted from Review,
     * [FreedSource.MOVED] for phone copies of moved files. A restore takes the amount back from this source.
     */
    @ColumnInfo(name = "source", defaultValue = "FILES") val source: FreedSource = FreedSource.FILES,
)
