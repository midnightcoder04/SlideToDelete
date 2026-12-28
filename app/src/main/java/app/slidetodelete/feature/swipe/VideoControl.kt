package app.slidetodelete.feature.swipe

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import app.slidetodelete.R
import app.slidetodelete.ui.theme.OnPhoto
import app.slidetodelete.ui.theme.PhotoScrim
import app.slidetodelete.util.DurationFormat
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What holding a video does. */
enum class Skim { BACK, FORWARD }

/**
 * Where a [LoopingVideo] is, and the ways to get it elsewhere: the line at the bottom ([scrubTo]) and holding the video
 * ([skim]). One per video.
 */
@Stable
class VideoControl {
    /** 0 until the video is loaded. */
    var durationMillis by mutableLongStateOf(0L)
        internal set
    internal var playedMillis by mutableLongStateOf(0L)

    /** Where the line or a rewind wants the video, while either is in use. */
    internal var target by mutableStateOf<Long?>(null)

    /** Held down: plays fast in one direction for as long as that lasts. */
    var skim by mutableStateOf<Skim?>(null)

    var scrubbing by mutableStateOf(false)
        private set

    val positionMillis: Long get() = target ?: playedMillis
    val fraction: Float get() = if (durationMillis > 0) (positionMillis.toFloat() / durationMillis).coerceIn(0f, 1f) else 0f

    /** Jumping around, so the player itself waits. */
    internal val holdsPlayer: Boolean by derivedStateOf { scrubbing || skim == Skim.BACK }

    /** Follows the finger; the video stays there until [endScrub]. */
    fun scrubTo(fraction: Float) {
        if (durationMillis <= 0) return
        scrubbing = true
        target = lastFrame((fraction.coerceIn(0f, 1f) * durationMillis).toLong())
    }

    fun endScrub() {
        scrubbing = false
    }

    internal fun rewindBy(millis: Long) {
        target = (positionMillis - millis).coerceAtLeast(0L)
    }

    /** Not quite the end, which would start the video over. */
    private fun lastFrame(millis: Long) = millis.coerceIn(0L, (durationMillis - END_GAP_MILLIS).coerceAtLeast(0L))

    private companion object {
        const val END_GAP_MILLIS = 50L
    }
}

/** Connects [control] to [player] for as long as this is composed. */
@OptIn(UnstableApi::class)
@Composable
internal fun VideoControlEffect(control: VideoControl, player: ExoPlayer) {
    LaunchedEffect(control, player) {
        launch {
            while (true) {
                if (control.target == null) control.playedMillis = player.currentPosition.coerceAtLeast(0L)
                player.duration.let { if (it != C.TIME_UNSET && it > 0) control.durationMillis = it }
                delay(POSITION_POLL_MILLIS)
            }
        }
        // Only the newest place counts: while one is being looked up, others just replace each other.
        launch {
            snapshotFlow { control.target }.filterNotNull().collect { millis ->
                player.setSeekParameters(SeekParameters(ROUGHLY_MICROS, ROUGHLY_MICROS))
                player.seekTo(millis)
                player.awaitReady()
            }
        }
        snapshotFlow { control.holdsPlayer }.collect { holds ->
            val end = control.target
            if (!holds && end != null) {
                player.setSeekParameters(SeekParameters.EXACT)
                player.seekTo(end)
                control.playedMillis = end
                control.target = null
            }
        }
    }
    LaunchedEffect(control, player, control.skim) {
        when (control.skim) {
            Skim.FORWARD -> try {
                player.setPlaybackSpeed(SKIM_SPEED)
                awaitCancellation()
            } finally {
                player.setPlaybackSpeed(1f)
            }
            // Players cannot play backwards, so it goes back in small jumps.
            Skim.BACK -> {
                var last = withFrameMillis { it }
                while (true) {
                    delay(REWIND_STEP_MILLIS)
                    val now = withFrameMillis { it }
                    control.rewindBy(((now - last) * SKIM_SPEED).toLong())
                    last = now
                }
            }
            null -> Unit
        }
    }
}

/** Until the frame of the last seek is there, or it takes too long. */
private suspend fun ExoPlayer.awaitReady() {
    withTimeoutOrNull(SEEK_WAIT_MILLIS) {
        while (playbackState == Player.STATE_BUFFERING) withFrameMillis { }
    }
}

/**
 * Holding a video plays it fast until the finger lifts or starts to move: forward on the right half, backward on the
 * left. Watches only, so swipes still work, except that the release after a hold is consumed: it must not count as a tap.
 * [enabled] is asked when a finger comes down, [canStart] when it has been held long enough.
 */
internal fun Modifier.holdToSkim(control: VideoControl, enabled: () -> Boolean = { true }, canStart: () -> Boolean = { true }): Modifier = composed {
    val haptics = LocalHapticFeedback.current
    val latestEnabled by rememberUpdatedState(enabled)
    val latestCanStart by rememberUpdatedState(canStart)
    pointerInput(control) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!latestEnabled()) return@awaitEachGesture

            /** Waits for the finger to lift (true) or to move or be joined by another one (false). */
            suspend fun AwaitPointerEventScope.awaitLift(): Boolean {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: return false
                    if (event.changes.size > 1) return false
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) return false
                    if (!change.pressed) {
                        if (control.skim != null) change.consume()
                        return true
                    }
                }
            }
            val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitLift() }
            if (ended == null && latestCanStart()) {
                control.skim = if (down.position.x < size.width / 2f) Skim.BACK else Skim.FORWARD
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                try {
                    awaitLift()
                } finally {
                    control.skim = null
                }
            }
        }
    }
}

/** Says what holding the video is doing. */
@Composable
internal fun SkimLabel(control: VideoControl, modifier: Modifier = Modifier) {
    val skim = control.skim ?: return
    Text(
        stringResource(if (skim == Skim.BACK) R.string.swipe_video_rewind else R.string.swipe_video_fast),
        color = OnPhoto,
        style = MaterialTheme.typography.labelLarge,
        modifier = modifier
            .background(PhotoScrim.copy(alpha = 0.6f), CircleShape)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/**
 * The line under a video: shows where it is and jumps to where it is touched or dragged. Like the video, it always runs
 * from left to right.
 */
@Composable
internal fun VideoLine(control: VideoControl, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.audio_seek)
    Box(modifier.fillMaxWidth().height(LINE_TOUCH_HEIGHT)) {
        // The space stays, so nothing moves once the video is loaded.
        if (control.durationMillis <= 0) return@Box
        Box(
            Modifier
                .matchParentSize()
                .systemGestureExclusion()
                .semantics {
                    contentDescription = label
                    stateDescription = DurationFormat.format(control.positionMillis)
                    progressBarRangeInfo = ProgressBarRangeInfo(control.fraction, 0f..1f)
                    setProgress { to ->
                        control.scrubTo(to)
                        control.endScrub()
                        true
                    }
                }
                .pointerInput(control) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        try {
                            control.scrubTo(down.position.x / size.width)
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                if (!change.pressed) break
                                control.scrubTo(change.position.x / size.width)
                            }
                        } finally {
                            control.endScrub()
                        }
                    }
                }
                .drawBehind {
                    val thick = (if (control.scrubbing) 8.dp else 4.dp).toPx()
                    val top = Offset(0f, (size.height - thick) / 2f)
                    val round = CornerRadius(thick / 2f)
                    drawRoundRect(PhotoScrim.copy(alpha = 0.35f), top - Offset(1f, 1f), Size(size.width + 2f, thick + 2f), round)
                    drawRoundRect(OnPhoto.copy(alpha = 0.35f), top, Size(size.width, thick), round)
                    drawRoundRect(OnPhoto, top, Size(size.width * control.fraction, thick), round)
                },
        )
        if (control.scrubbing) {
            Text(
                "${DurationFormat.format(control.positionMillis)} / ${DurationFormat.format(control.durationMillis)}",
                color = OnPhoto,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-32).dp)
                    .background(PhotoScrim.copy(alpha = 0.7f), CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

internal val LINE_TOUCH_HEIGHT = 40.dp
private const val SKIM_SPEED = 2f
private const val POSITION_POLL_MILLIS = 100L
private const val REWIND_STEP_MILLIS = 60L
private const val SEEK_WAIT_MILLIS = 600L

/** How far from the wanted place a frame may be while the video is being moved; exact would be slower. */
private const val ROUGHLY_MICROS = 100_000L
