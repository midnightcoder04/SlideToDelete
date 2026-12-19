package app.slidetodelete.feature.swipe

import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import app.slidetodelete.R
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.feature.audio.rememberAudioPlayerState
import app.slidetodelete.feature.audio.audioTitle
import app.slidetodelete.feature.audio.audioKindIcon
import app.slidetodelete.feature.audio.AudioSeekBar
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.util.DurationFormat
import coil3.compose.AsyncImage
import java.text.DateFormat
import kotlin.coroutines.cancellation.CancellationException
import java.util.Date
import androidx.media3.common.MediaItem as PlayerMediaItem

/**
 * Plays [uri] on a loop with its own ExoPlayer, which is released when this leaves composition and paused
 * while the app is in the background. Only compose one of these at a time (the top card, or the full-screen
 * viewer). A TextureView surface is used because the card is rotated and translated while dragging.
 * The video thumbnail stays visible until the first frame renders.
 */
@OptIn(UnstableApi::class)
@Composable
fun LoopingVideo(uri: String, muted: Boolean, modifier: Modifier = Modifier, playing: Boolean = true) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(PlayerMediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (muted) 0f else 1f
            // Only take audio focus when sound is on, so muted cards never interrupt music.
            setAudioAttributes(AudioAttributes.DEFAULT, !muted)
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LifecycleStartEffect(player, playing) {
        player.playWhenReady = playing
        onStopOrDispose { player.playWhenReady = false }
    }
    ContentFrame(
        player = player,
        modifier = modifier,
        surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
        contentScale = ContentScale.Fit,
        shutter = {
            AsyncImage(model = uri, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        },
    )
}

/**
 * Full-screen view of one item: pinch-zoom and pan for photos (double-tap toggles zoom), sound on for videos.
 * With [showDetails] an info button toggles a panel with the file's name, size, date, resolution and folder; with
 * [onTrim] videos get a trim button.
 *
 * The predictive back gesture shrinks and rounds the viewer as the user drags, then closes it; cancelling the
 * gesture springs it back. The handler is registered on the dialog's own back dispatcher (a Compose Dialog is a
 * ComponentDialog), after the dialog's default back callback, so it takes precedence.
 */
@Composable
fun FullScreenViewer(item: MediaItem, onDismiss: () -> Unit, showDetails: Boolean = false, onTrim: ((MediaItem) -> Unit)? = null) {
    var detailsOpen by rememberSaveable(item.id) { mutableStateOf(showDetails) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val backProgress = remember { Animatable(0f) }
        val dismiss by rememberUpdatedState(onDismiss)
        PredictiveBackHandler { events ->
            try {
                events.collect { backProgress.snapTo(it.progress) }
                dismiss()
            } catch (e: CancellationException) {
                backProgress.animateTo(0f)
                throw e
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = backProgress.value
                    val s = 1f - BACK_SCALE * p
                    scaleX = s
                    scaleY = s
                    alpha = 1f - BACK_FADE * p
                    shape = RoundedCornerShape(BACK_CORNER * p)
                    clip = p > 0f
                }
                .background(Color.Black),
        ) {
            when (item.type) {
                MediaType.IMAGE -> ZoomableImage(item.uri, Modifier.fillMaxSize())
                MediaType.VIDEO -> LoopingVideo(item.uri, muted = false, modifier = Modifier.fillMaxSize())
                MediaType.AUDIO -> AudioViewer(item, Modifier.fillMaxSize().safeDrawingPadding())
            }
            Row(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp)) {
                if (onTrim != null && item.type == MediaType.VIDEO) {
                    FilledTonalIconButton(onClick = { onTrim(item) }) {
                        Icon(painterResource(R.drawable.ic_content_cut), contentDescription = stringResource(R.string.viewer_trim))
                    }
                    Spacer(Modifier.width(8.dp))
                }
                if (showDetails) {
                    FilledTonalIconButton(onClick = { detailsOpen = !detailsOpen }) {
                        Icon(painterResource(R.drawable.ic_info), contentDescription = stringResource(R.string.viewer_details))
                    }
                    Spacer(Modifier.width(8.dp))
                }
                FilledTonalIconButton(onClick = onDismiss) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_close))
                }
            }
            if (showDetails && detailsOpen) {
                MediaDetails(item, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

@Composable
private fun MediaDetails(item: MediaItem, modifier: Modifier = Modifier) {
    val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.effectiveDateMillis))
    val lines = buildList {
        add(formatSize(item.sizeBytes))
        add(date)
        if (item.width != null && item.height != null && item.width > 0 && item.height > 0) {
            add(stringResource(R.string.swipe_resolution, item.width, item.height))
        }
        item.durationMillis?.let { add(DurationFormat.format(it)) }
        item.mimeType?.let { add(it) }
    }
    Column(
        modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.7f))
            .safeDrawingPadding()
            .padding(16.dp),
    ) {
        Text(item.displayName, color = Color.White, style = MaterialTheme.typography.titleMedium)
        Text(lines.joinToString(" · "), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium)
        val folder = item.relativePath ?: item.bucketName
        if (!folder.isNullOrBlank()) {
            Text(folder, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Audio full screen: artwork or a large icon, the title, and play controls (nothing plays until play is tapped). */
@Composable
private fun AudioViewer(item: MediaItem, modifier: Modifier = Modifier) {
    val player = rememberAudioPlayerState()
    val playing = player.currentUri == item.uri && player.isPlaying
    Column(modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
            Icon(painterResource(audioKindIcon(item.audioKind)), contentDescription = null, tint = Color.White, modifier = Modifier.size(96.dp))
            AsyncImage(model = MediaThumbnail(item.uri), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(16.dp))
        Text(item.audioTitle(), color = Color.White, style = MaterialTheme.typography.titleLarge)
        item.artist?.let { Text(it, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium) }
        Spacer(Modifier.height(16.dp))
        FilledTonalIconButton(onClick = { player.toggle(item.uri) }, modifier = Modifier.size(64.dp)) {
            Icon(
                painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                contentDescription = stringResource(if (playing) R.string.audio_pause else R.string.audio_play, item.audioTitle()),
            )
        }
        if (player.currentUri == item.uri) AudioSeekBar(player, item.durationMillis, contentColor = Color.White)
    }
}

@Composable
private fun ZoomableImage(uri: String, modifier: Modifier = Modifier) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    AsyncImage(
        model = uri,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = DOUBLE_TAP_SCALE
                        }
                    },
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, MAX_SCALE)
                    // Keep the image edge within the screen at the current zoom.
                    val maxX = size.width * (scale - 1f) / 2f
                    val maxY = size.height * (scale - 1f) / 2f
                    offset = if (scale == 1f) {
                        Offset.Zero
                    } else {
                        Offset(
                            (offset.x + pan.x * scale).coerceIn(-maxX, maxX),
                            (offset.y + pan.y * scale).coerceIn(-maxY, maxY),
                        )
                    }
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    )
}

private const val MAX_SCALE = 6f
private const val BACK_SCALE = 0.12f
private const val BACK_FADE = 0.25f
private val BACK_CORNER = 32.dp
private const val DOUBLE_TAP_SCALE = 2.5f
