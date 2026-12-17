package app.slidetodelete.ui.delete

import android.app.Activity
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState

/**
 * Launches a MediaStore write request (trash, restore or delete) whenever [request] becomes non-null.
 *
 * [onLaunched] must clear the request in the ViewModel so it is not launched again after a configuration
 * change. [onResult] gets whether the system reported RESULT_OK; callers re-read MediaStore rather than
 * trusting it, so a result delivered after process death is still handled correctly.
 */
@Composable
fun MediaRequestEffect(
    request: PendingIntent?,
    onLaunched: () -> Unit,
    onResult: (confirmed: Boolean) -> Unit,
) {
    val latestOnResult = rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        latestOnResult.value(it.resultCode == Activity.RESULT_OK)
    }
    LaunchedEffect(request) {
        if (request != null) {
            onLaunched()
            try {
                launcher.launch(IntentSenderRequest.Builder(request).build())
            } catch (_: ActivityNotFoundException) {
                // Treated like a cancel: the caller re-reads MediaStore and nothing is lost.
                latestOnResult.value(false)
            }
        }
    }
}
