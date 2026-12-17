package app.slidetodelete.data.files

import app.slidetodelete.data.db.FileBackend
import app.slidetodelete.data.db.StagedFileEntity

/**
 * A non-media file found by a scan. [location] is an absolute path ([FileBackend.LOCAL]) or a document URI
 * ([FileBackend.DOCUMENT]); [parentLocation] likewise. [folder] is a readable folder path for display.
 */
data class FileEntry(
    val location: String,
    val backend: FileBackend,
    val treeUri: String?,
    val parentLocation: String,
    val name: String,
    val sizeBytes: Long,
    val modifiedMillis: Long,
    val mimeType: String?,
    val folder: String,
)

fun FileEntry.toStaged(nowMillis: Long, sourceKey: String) = StagedFileEntity(
    location = location,
    backend = backend,
    treeUri = treeUri,
    parentLocation = parentLocation,
    displayName = name,
    sizeBytes = sizeBytes,
    modifiedMillis = modifiedMillis,
    stagedAtMillis = nowMillis,
    sourceKey = sourceKey,
)

/** Name of the hidden app-trash folder, on each volume (Tier 3) or inside each granted tree (Tier 2). */
const val APP_TRASH_DIR_NAME = ".SlideToDeleteTrash"
