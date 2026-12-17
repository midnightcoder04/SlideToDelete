package app.slidetodelete.ui.access

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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

/**
 * Asks once per screen for ACCESS_MEDIA_LOCATION when [needed] (media access granted, original access not).
 * Android grants it without a dialog of its own once media access exists; it is what lets the app read original,
 * unredacted bytes for duplicate hashing and keep GPS data in compressed copies. [onResult] runs afterwards.
 */
@Composable
fun OriginalMediaAccessEffect(needed: Boolean, onResult: () -> Unit) {
    val latest = rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { latest.value() }
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(needed) {
        if (needed && !asked) {
            asked = true
            launcher.launch(app.slidetodelete.data.access.MediaPermissions.ACCESS_MEDIA_LOCATION)
        }
    }
}
