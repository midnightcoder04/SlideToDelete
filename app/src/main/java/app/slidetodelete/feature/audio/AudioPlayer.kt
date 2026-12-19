package app.slidetodelete.feature.audio

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.slidetodelete.R
import app.slidetodelete.util.DurationFormat
import kotlinx.coroutines.delay
import androidx.media3.common.MediaItem as PlayerMediaItem

/**
 * One shared ExoPlayer for a screen's audio (the Audio list, the audio swipe deck, the viewer). Plays one file at a
 * time; starting another replaces it. Sound is on (audio is the content), so it takes audio focus and pauses when
 * focus is lost or headphones are unplugged. Nothing plays until [play]/[toggle] is called.
 */
@Stable
class AudioPlayerState internal constructor(private val player: ExoPlayer) {
    /** The file loaded in the player, playing or paused; null when stopped. */
    var currentUri by mutableStateOf<String?>(null)
        internal set
    var isPlaying by mutableStateOf(false)
        internal set
    var positionMillis by mutableLongStateOf(0L)
        internal set
    var durationMillis by mutableLongStateOf(0L)
        internal set

    /** Play/pause [uri]; another file is started from the beginning. */
    fun toggle(uri: String) {
        if (uri != currentUri) return play(uri)
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
        }
    }

    fun play(uri: String) {
        currentUri = uri
        positionMillis = 0L
        durationMillis = 0L
        player.setMediaItem(PlayerMediaItem.fromUri(uri))
        player.prepare()
        player.play()
    }

    fun pause() = player.pause()

    fun stop() {
        player.stop()
        player.clearMediaItems()
        currentUri = null
        isPlaying = false
        positionMillis = 0L
        durationMillis = 0L
    }

    fun seekTo(millis: Long) {
        player.seekTo(millis)
        positionMillis = millis
    }

    internal fun readPosition() {
        positionMillis = player.currentPosition.coerceAtLeast(0L)
        val d = player.duration
        if (d != C.TIME_UNSET && d > 0) durationMillis = d
    }
}

/**
 * The screen's [AudioPlayerState]. Released when the screen leaves composition and paused whenever the app goes to
 * the background, so playback stops on leaving the screen.
 */
@Composable
fun rememberAudioPlayerState(): AudioPlayerState {
    val context = LocalContext.current
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            setHandleAudioBecomingNoisy(true)
        }
    }
    val state = remember(player) { AudioPlayerState(player) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                state.isPlaying = isPlaying
                state.readPosition()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                state.readPosition()
            }

            override fun onPlayerError(error: PlaybackException) {
                state.stop()
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LifecycleStartEffect(player) { onStopOrDispose { player.pause() } }
    LaunchedEffect(state.isPlaying) {
        while (state.isPlaying) {
            state.readPosition()
            delay(POSITION_POLL_MILLIS)
        }
    }
    return state
}

@OptIn(ExperimentalMaterial3Api::class)
/** Seek bar with elapsed and total time for the file loaded in [player]. Dragging seeks when released. */
@Composable
fun AudioSeekBar(player: AudioPlayerState, fallbackDurationMillis: Long?, modifier: Modifier = Modifier, contentColor: Color = Color.Unspecified) {
    val duration = player.durationMillis.takeIf { it > 0 } ?: fallbackDurationMillis ?: 0L
    var dragging by remember { mutableStateOf(false) }
    val sliderState = remember { SliderState() }
    val fraction = if (duration > 0) (player.positionMillis.toFloat() / duration).coerceIn(0f, 1f) else 0f
    // Follow playback, except while the user drags the thumb.
    LaunchedEffect(fraction, dragging) { if (!dragging) sliderState.value = fraction }
    val label = stringResource(R.string.audio_seek)
    Column(modifier.fillMaxWidth()) {
        Slider(
            state = sliderState,
            onValueChange = {
                dragging = true
                sliderState.value = it
            },
            onValueChangeFinished = {
                if (duration > 0) player.seekTo((sliderState.value * duration).toLong())
                dragging = false
            },
            enabled = duration > 0,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
        Row(Modifier.fillMaxWidth()) {
            val shown = if (dragging) (sliderState.value * duration).toLong() else player.positionMillis
            Text(
                DurationFormat.format(shown),
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                modifier = Modifier.weight(1f),
            )
            Text(DurationFormat.format(duration), style = MaterialTheme.typography.labelSmall, color = contentColor)
        }
    }
}

private const val POSITION_POLL_MILLIS = 250L
