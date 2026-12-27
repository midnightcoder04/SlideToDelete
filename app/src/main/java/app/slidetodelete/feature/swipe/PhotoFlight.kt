package app.slidetodelete.feature.swipe

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.ui.components.TileBounds
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.max
import kotlin.math.min

/**
 * The way of a photo between its tile in a grid and the full screen. Only the thumbnail flies, drawn in one draw phase
 * without layout; the viewer itself appears once it has arrived. When the tile is out of sight, or there is no thumbnail,
 * the viewer fades instead. With system animations off both are skipped.
 */
@Stable
class PhotoFlight internal constructor(private val bounds: TileBounds?, startOpen: Boolean) {
    /** 0: in the tile. 1: full screen. */
    internal val progress = Animatable(if (startOpen || bounds == null) 1f else 0f)

    /** The viewer's own content is hidden while the thumbnail is on its way. */
    var flying by mutableStateOf(false)
        private set
    var closing by mutableStateOf(false)
        private set

    private var tile: Rect? = null
    private var pulled: (Rect) -> Rect = { it }
    internal var painter: AsyncImagePainter? = null
    internal var root: LayoutCoordinates? = null


    val backdropAlpha: Float get() = progress.value

    internal suspend fun open(id: Long) {
        if (progress.value == 1f) return
        if (animated()) {
            tile = tileOf(id)
            flying = tile != null && thumbnailReady()
            progress.animateTo(1f, tween(OPEN_MILLIS, easing = FastOutSlowInEasing))
        } else {
            progress.snapTo(1f)
        }
        flying = false
    }

    /** Runs the way back to the tile of item [id]. [from] turns the photo's full-screen place into where it is now. */
    internal suspend fun close(id: Long, from: (Rect) -> Rect) {
        if (closing) return
        closing = true
        if (bounds == null || !animated()) return
        tile = tileOf(id)
        pulled = from
        flying = tile != null && painter?.state?.value is AsyncImagePainter.State.Success
        progress.animateTo(0f, tween(CLOSE_MILLIS, easing = FastOutSlowInEasing))
    }

    private suspend fun animated() = currentCoroutineContext()[MotionDurationScale]?.scaleFactor != 0f

    /** A cached thumbnail is there at once; anything slower than this would feel like a delay. */
    private suspend fun thumbnailReady(): Boolean = withTimeoutOrNull(THUMBNAIL_WAIT_MILLIS) {
        painter?.state?.first { it is AsyncImagePainter.State.Success || it is AsyncImagePainter.State.Error } is AsyncImagePainter.State.Success
    } ?: false

    private fun tileOf(id: Long): Rect? {
        val origin = root?.takeIf { it.isAttached } ?: return null
        val local = bounds?.onScreen(id)?.translate(-origin.positionOnScreen()) ?: return null
        return local.takeIf { it.overlaps(Rect(Offset.Zero, origin.size.toSize())) }
    }

    /** Where the photo is now, for a screen of [screen] and a photo of [photo] pixels. */
    internal fun place(screen: Size, photo: Size): Rect? {
        val start = tile ?: return null
        val scale = min(screen.width / photo.width, screen.height / photo.height)
        val fitted = Size(photo.width * scale, photo.height * scale).let {
            Rect(Offset((screen.width - it.width) / 2, (screen.height - it.height) / 2), it)
        }
        return lerp(start, pulled(fitted), progress.value)
    }

    private companion object {
        const val OPEN_MILLIS = 280
        const val CLOSE_MILLIS = 230
        const val THUMBNAIL_WAIT_MILLIS = 120L
    }
}

@Composable
internal fun rememberPhotoFlight(bounds: TileBounds?, uri: String, startOpen: Boolean): PhotoFlight {
    val flight = remember { PhotoFlight(bounds, startOpen) }
    val context = LocalContext.current
    val request = remember(uri) { ImageRequest.Builder(context).data(MediaThumbnail(uri)).size(THUMBNAIL_PX).build() }
    flight.painter = if (bounds != null) rememberAsyncImagePainter(request) else null
    return flight
}

/** Draws the flying thumbnail, cropped to its tile at one end and complete at the other. */
internal fun Modifier.photoFlight(flight: PhotoFlight): Modifier = onPlaced { flight.root = it }.drawBehind {
    if (!flight.flying) return@drawBehind
    val painter = flight.painter ?: return@drawBehind
    val photo = painter.intrinsicSize
    if (!photo.isSpecified || photo.width <= 0f || photo.height <= 0f) return@drawBehind
    val place = flight.place(size, photo) ?: return@drawBehind
    val scale = max(place.width / photo.width, place.height / photo.height)
    val drawn = Size(photo.width * scale, photo.height * scale)
    val corner = CornerRadius(TILE_CORNER.toPx() * (1f - flight.progress.value))
    clipPath(Path().apply { addRoundRect(RoundRect(place, corner)) }) {
        translate(place.center.x - drawn.width / 2, place.center.y - drawn.height / 2) {
            with(painter) { draw(drawn) }
        }
    }
}

private const val THUMBNAIL_PX = 512
private val TILE_CORNER = 12.dp
