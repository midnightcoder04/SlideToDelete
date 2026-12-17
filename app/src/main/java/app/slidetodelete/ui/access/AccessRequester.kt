package app.slidetodelete.ui.access

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/**
 * Returns a function that shows the system permission dialog for [permissions]. When it closes,
 * [onResult] receives the current Activity (for rationale checks), whatever the user chose; callers re-read
 * state from AccessRepository instead of trusting the result map.
 */
@Composable
fun rememberAccessRequester(permissions: Array<String>, onResult: (Activity?) -> Unit): () -> Unit {
    val activity = LocalActivity.current
    val latestOnResult = rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        latestOnResult.value(activity)
    }
    return remember(launcher, permissions) { { launcher.launch(permissions) } }
}
