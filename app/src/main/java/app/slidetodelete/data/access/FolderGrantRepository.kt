package app.slidetodelete.data.access

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import app.slidetodelete.data.move.MoveStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** A folder the user granted through the system picker. [label] is e.g. "Download/Telegram". */
data class FolderGrant(val treeUri: String, val label: String, val volume: String?)

/**
 * Tier 2: persisted `ACTION_OPEN_DOCUMENT_TREE` grants. Only grants with both read and write count, because
 * cleaning means moving files into the app trash. The list is re-read from the system on every [refresh], since
 * grants can disappear (app data cleared, folder deleted).
 */
@Singleton
class FolderGrantRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val moveStore: MoveStore,
) {
    private val _grants = MutableStateFlow(read())
    val grants: StateFlow<List<FolderGrant>> = _grants.asStateFlow()

    fun refresh() {
        _grants.value = read()
    }

    /** Persists the grant the picker returned. Returns false when the system refused (e.g. not persistable). */
    fun add(treeUri: Uri): Boolean = try {
        context.contentResolver.takePersistableUriPermission(treeUri, FLAGS)
        refresh()
        true
    } catch (_: SecurityException) {
        refresh()
        false
    }

    /** Gives the grant back to the system. Files in the folder are not touched. */
    fun revoke(grant: FolderGrant) {
        try {
            context.contentResolver.releasePersistableUriPermission(grant.treeUri.toUri(), FLAGS)
        } catch (_: SecurityException) {
            // Already gone.
        }
        refresh()
    }

    private fun read(): List<FolderGrant> =
        context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission && it.isWritePermission && isTree(it.uri) }
            // The move destination (an SD card or USB folder) is a grant too, but never a folder to clean.
            .filter { it.uri.toString() != moveStore.destination.value?.treeUri }
            .map { permission ->
                val docId = DocumentsContract.getTreeDocumentId(permission.uri)
                FolderGrant(permission.uri.toString(), FolderLabels.label(docId), FolderLabels.volume(docId))
            }
            .sortedBy { it.label.lowercase() }

    private fun isTree(uri: Uri) = try {
        DocumentsContract.isTreeUri(uri)
    } catch (_: IllegalArgumentException) {
        false
    }

    companion object {
        const val FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}

/** Readable names for external-storage document ids such as `primary:Download/Telegram`. */
object FolderLabels {
    fun label(documentId: String): String {
        val path = documentId.substringAfter(':', documentId).trim('/')
        return path.ifEmpty { documentId.substringBefore(':') }
    }

    /** "primary" for internal storage, the volume id (e.g. "1A2B-3C4D") for SD cards, null if unknown. */
    fun volume(documentId: String): String? = documentId.substringBefore(':', "").ifEmpty { null }
}
