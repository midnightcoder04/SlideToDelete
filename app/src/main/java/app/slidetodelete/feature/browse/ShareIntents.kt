package app.slidetodelete.feature.browse

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType

/**
 * A chooser for sending [items] (MediaStore content URIs) to another app. Read access is granted per URI via
 * ClipData and FLAG_GRANT_READ_URI_PERMISSION; nothing is copied.
 */
fun shareIntent(items: List<MediaItem>, chooserTitle: String): Intent {
    require(items.isNotEmpty())
    val uris: ArrayList<Uri> = items.mapTo(ArrayList(items.size)) { it.uri.toUri() }
    val mime = when {
        items.all { it.type == MediaType.IMAGE } -> "image/*"
        items.all { it.type == MediaType.VIDEO } -> "video/*"
        else -> "*/*"
    }
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }
    send.type = mime
    send.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return Intent.createChooser(send, chooserTitle)
}
