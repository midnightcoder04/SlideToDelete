package app.slidetodelete.data.move

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import androidx.core.net.toUri
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.FolderGrantRepository
import app.slidetodelete.data.access.FolderLabels
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** The destination as shown to the user. [freeBytes] is null when unknown. */
data class DestinationInfo(
    val treeUri: String,
    /** e.g. "SanDisk SD card". */
    val volumeName: String,
    /** Folder inside the volume, e.g. "Backup" (empty for the volume's top level). */
    val folder: String,
    val freeBytes: Long?,
    val available: Boolean,
)

/**
 * Chooses, checks and remembers the move destination. Only folders of the platform's external-storage provider on a
 * mounted volume other than the phone's own storage are accepted ([VolumeRules.checkDestination]); the picker is also
 * opened with `Intent.EXTRA_LOCAL_ONLY`, which hides roots without `DocumentsContract.Root.FLAG_LOCAL_ONLY` (cloud
 * drives). Apps cannot read a provider's root flags themselves (root queries need MANAGE_DOCUMENTS), hence the
 * authority check as the enforced rule.
 */
@Singleton
class MoveDestinations @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val store: MoveStore,
    private val grants: FolderGrantRepository,
    private val access: AccessRepository,
) {
    private val storage: StorageManager? get() = context.getSystemService(StorageManager::class.java)

    val destination get() = store.destination

    /** Checks [uri] from the picker; on [DestinationVerdict.OK] persists the grant and makes it the destination. */
    fun accept(uri: Uri): DestinationVerdict {
        val docId = try {
            DocumentsContract.getTreeDocumentId(uri)
        } catch (_: IllegalArgumentException) {
            null
        }
        val verdict = VolumeRules.checkDestination(uri.authority, docId, mountedVolumes())
        if (verdict != DestinationVerdict.OK || docId == null) return verdict
        try {
            context.contentResolver.takePersistableUriPermission(uri, FolderGrantRepository.FLAGS)
        } catch (_: SecurityException) {
            return DestinationVerdict.NOT_LOCAL_STORAGE
        }
        val previous = store.destination.value
        store.setDestination(SavedDestination(uri.toString(), VolumeRules.volumeOfDocId(docId) ?: return DestinationVerdict.NOT_LOCAL_STORAGE))
        if (previous != null && previous.treeUri != uri.toString()) release(previous.treeUri)
        grants.refresh()
        return verdict
    }

    /** Forgets the destination and gives its permission back. Files already moved stay where they are. */
    fun clear() {
        val previous = store.destination.value ?: return
        store.setDestination(null)
        release(previous.treeUri)
        grants.refresh()
    }

    suspend fun describe(): DestinationInfo? = withContext(Dispatchers.IO) {
        val saved = store.destination.value ?: return@withContext null
        val volume = volumeFor(saved.volume)
        val docId = runCatching { DocumentsContract.getTreeDocumentId(saved.treeUri.toUri()) }.getOrNull().orEmpty()
        val folder = docId.substringAfter(':', "").trim('/')
        val target = target()
        DestinationInfo(
            treeUri = saved.treeUri,
            volumeName = volume?.getDescription(context) ?: FolderLabels.volume(docId) ?: saved.volume,
            folder = folder,
            freeBytes = target?.freeBytes(),
            available = target?.isAvailable() == true,
        )
    }

    /** The destination as a [MoveTarget], or null when none is chosen. */
    fun target(): SafMoveTarget? {
        val saved = store.destination.value ?: return null
        val tree = saved.treeUri.toUri()
        return SafMoveTarget(
            resolver = context.contentResolver,
            tree = tree,
            available = { hasPermission(saved.treeUri) && volumeFor(saved.volume)?.state == Environment.MEDIA_MOUNTED },
            volumeDirectory = { volumeFor(saved.volume)?.directory },
            canUsePaths = { access.hasAllFilesAccess() },
        )
    }

    /** The volume ("primary" or a lower-case UUID) of the destination, or null. */
    fun destinationVolume(): String? = store.destination.value?.volume

    /** "primary" or a lower-case UUID for a local path. */
    fun volumeOfPath(path: String): Pair<String, String>? {
        val volume = storage?.getStorageVolume(File(path)) ?: return null
        val dir = volume.directory?.path ?: return null
        return (if (volume.isPrimary) VolumeRules.PRIMARY else VolumeRules.normalize(volume.uuid) ?: return null) to dir
    }

    private fun mountedVolumes(): Set<String> = storage?.storageVolumes.orEmpty()
        .filter { it.state == Environment.MEDIA_MOUNTED }
        .mapNotNullTo(HashSet()) { if (it.isPrimary) VolumeRules.PRIMARY else VolumeRules.normalize(it.uuid) }

    private fun volumeFor(volume: String): StorageVolume? = storage?.storageVolumes.orEmpty().firstOrNull {
        if (it.isPrimary) volume == VolumeRules.PRIMARY else VolumeRules.normalize(it.uuid) == VolumeRules.normalize(volume)
    }

    private fun hasPermission(treeUri: String): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.uri.toString() == treeUri && it.isReadPermission && it.isWritePermission }

    private fun release(treeUri: String) {
        try {
            context.contentResolver.releasePersistableUriPermission(treeUri.toUri(), FolderGrantRepository.FLAGS)
        } catch (_: SecurityException) {
            // Already gone.
        }
    }

    companion object {
        /** Picker intent extras: local roots only (no cloud drives). */
        fun pickerIntent(input: Intent): Intent = input.putExtra(Intent.EXTRA_LOCAL_ONLY, true)
    }
}
