package app.slidetodelete.ui.access

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/**
 * Returns a function that opens the system folder picker (ACTION_OPEN_DOCUMENT_TREE). [onPicked] receives the
 * tree URI, or nothing when the user backs out; the caller persists the grant via FolderGrantRepository.
 */
@Composable
fun rememberFolderPicker(onPicked: (Uri) -> Unit): () -> Unit {
    val latest = rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) latest.value(uri)
    }
    return remember(launcher) {
        {
            try {
                launcher.launch(null)
            } catch (_: ActivityNotFoundException) {
                // No documents UI on this device; nothing to grant.
            }
        }
    }
}
