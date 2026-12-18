package app.slidetodelete.ui.components

import android.graphics.ImageDecoder
import android.os.CancellationSignal
import android.util.Size
import androidx.core.net.toUri
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import coil3.size.pxOrElse
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import java.io.IOException
import kotlin.math.max

/**
 * Image model for a small grid cell showing the MediaStore item at [uri]. Loaded through MediaStore's own thumbnail
 * cache (`ContentResolver.loadThumbnail`) at the cell's size instead of decoding the original: a cached thumbnail
 * costs a few milliseconds, where a sampled decode of a 12 MP JPEG or a video frame grab costs tens to hundreds, and
 * a fast fling over a large library requests dozens per second. Full-size views keep using the plain uri.
 */
data class MediaThumbnail(val uri: String)

/** Coil fetcher for [MediaThumbnail]. Register with [MediaThumbnailKeyer]. */
class MediaThumbnailFetcher(private val data: MediaThumbnail, private val options: Options) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val side = max(
            options.size.width.pxOrElse { DEFAULT_PX },
            options.size.height.pxOrElse { DEFAULT_PX },
        ).coerceIn(MIN_PX, MAX_PX)
        val resolver = options.context.contentResolver
        val uri = data.uri.toUri()
        // A cell scrolled away cancels its request; pass that on so MediaProvider stops generating the thumbnail.
        val signal = CancellationSignal()
        val handle = currentCoroutineContext().job.invokeOnCompletion { if (it != null) signal.cancel() }
        val bitmap = try {
            resolver.loadThumbnail(uri, Size(side, side), signal)
        } catch (e: IOException) {
            // No thumbnail (rare: unusual formats). Images fall back to a decode sampled to the cell size.
            if (resolver.getType(uri)?.startsWith("image/") != true) throw e
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                val long = max(info.size.width, info.size.height)
                if (long > side) {
                    val scale = side.toDouble() / long
                    decoder.setTargetSize(max(1, (info.size.width * scale).toInt()), max(1, (info.size.height * scale).toInt()))
                }
            }
        } finally {
            handle.dispose()
        }
        return ImageFetchResult(bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    class Factory : Fetcher.Factory<MediaThumbnail> {
        override fun create(data: MediaThumbnail, options: Options, imageLoader: ImageLoader): Fetcher = MediaThumbnailFetcher(data, options)
    }

    private companion object {
        const val DEFAULT_PX = 256

        /** MediaStore caches thumbnails of about this size; asking for more would decode the original. */
        const val MAX_PX = 512
        const val MIN_PX = 64
    }
}

/** Memory-cache key for [MediaThumbnail]; Coil adds the requested size itself. */
class MediaThumbnailKeyer : Keyer<MediaThumbnail> {
    override fun key(data: MediaThumbnail, options: Options): String = "thumb:" + data.uri
}
