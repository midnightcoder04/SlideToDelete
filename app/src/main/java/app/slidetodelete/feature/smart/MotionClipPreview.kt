package app.slidetodelete.feature.smart

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import app.slidetodelete.feature.swipe.keepScreenSmooth
import app.slidetodelete.R
import app.slidetodelete.data.media.MediaItem as LibraryItem
import app.slidetodelete.ui.components.formatSize
import coil3.compose.AsyncImage

/**
 * Plays the clip embedded in a motion photo: the file read from [clipStart] on, so the player sees just the MP4 that
 * the still will no longer contain. Read-only. If the clip cannot be played the photo is shown instead.
 */
@OptIn(UnstableApi::class)
@Composable
fun MotionClipDialog(item: LibraryItem, clipBytes: Long, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipStart = (item.sizeBytes - clipBytes).coerceAtLeast(0L)
    val player = remember(item.id) {
        ExoPlayer.Builder(context).build().apply {
            keepScreenSmooth()
            val source = ProgressiveMediaSource.Factory(OffsetDataSource.Factory(context, clipStart, clipBytes))
                .createMediaSource(MediaItem.fromUri(item.uri))
            setMediaSource(source)
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LifecycleStartEffect(player) {
        player.playWhenReady = true
        onStopOrDispose { player.playWhenReady = false }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            ContentFrame(
                player = player,
                modifier = Modifier.fillMaxSize(),
                surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                contentScale = ContentScale.Fit,
                shutter = {
                    AsyncImage(model = item.uri, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                },
            )
            FilledTonalIconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp)) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_close))
            }
            Text(
                if (clipBytes > 0) stringResource(R.string.smart_motion_preview_caption, formatSize(clipBytes)) else stringResource(R.string.smart_motion_preview_caption_unknown),
                color = Color.White,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.6f))
                    .safeDrawingPadding()
                    .padding(16.dp),
            )
        }
    }
}

/** A read-only view of `[offset, offset + length)` of the underlying content, as if it were a file of its own. */
@OptIn(UnstableApi::class)
private class OffsetDataSource(private val upstream: DataSource, private val offset: Long, private val length: Long) : DataSource {

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val remaining = (length - dataSpec.position).coerceAtLeast(0L)
        val wanted = if (dataSpec.length == C.LENGTH_UNSET.toLong()) remaining else minOf(dataSpec.length, remaining)
        upstream.open(dataSpec.buildUpon().setPosition(offset + dataSpec.position).setLength(wanted).build())
        return wanted
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = upstream.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri

    override fun close() = upstream.close()

    class Factory(private val context: Context, private val offset: Long, private val length: Long) : DataSource.Factory {
        override fun createDataSource(): DataSource = OffsetDataSource(DefaultDataSource.Factory(context).createDataSource(), offset, length)
    }
}
