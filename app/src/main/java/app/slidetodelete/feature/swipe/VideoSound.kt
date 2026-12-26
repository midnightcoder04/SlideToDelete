package app.slidetodelete.feature.swipe

import android.media.AudioManager
import android.view.KeyEvent
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.view.ViewCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether videos in the swipe decks play with sound. Off each time the app starts; once turned on it stays on for every
 * following video, in any deck, until muted again.
 */
@Singleton
class VideoSound @Inject constructor() {
    private val _on = MutableStateFlow(false)
    val on: StateFlow<Boolean> = _on.asStateFlow()

    fun set(on: Boolean) {
        _on.value = on
    }
}

/**
 * Calls [onPress] when a volume key is pressed while this is composed. The key is not consumed, so the volume changes
 * and the system slider shows as usual; it always controls the media volume here, even while nothing is playing.
 */
@Composable
internal fun VolumeKeyEffect(onPress: () -> Unit) {
    val activity = LocalActivity.current ?: return
    val latest by rememberUpdatedState(onPress)
    DisposableEffect(activity) {
        val view = activity.window.decorView
        val previousStream = activity.volumeControlStream
        activity.volumeControlStream = AudioManager.STREAM_MUSIC
        // Sees keys wherever the focus is, unlike Compose's onKeyEvent.
        val listener = ViewCompat.OnUnhandledKeyEventListenerCompat { _, event ->
            val volumeKey = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
            if (volumeKey && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) latest()
            false
        }
        ViewCompat.addOnUnhandledKeyEventListener(view, listener)
        onDispose {
            ViewCompat.removeOnUnhandledKeyEventListener(view, listener)
            activity.volumeControlStream = previousStream
        }
    }
}
