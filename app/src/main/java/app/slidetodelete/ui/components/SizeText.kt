package app.slidetodelete.ui.components

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.slidetodelete.R
import app.slidetodelete.util.ByteFormat
import app.slidetodelete.util.SizeUnit
import java.text.NumberFormat

/** Localised size string such as "1.5 GB". */
@Composable
@ReadOnlyComposable
fun formatSize(bytes: Long): String {
    val size = ByteFormat.format(bytes)
    val res = when (size.unit) {
        SizeUnit.B -> R.string.size_b
        SizeUnit.KB -> R.string.size_kb
        SizeUnit.MB -> R.string.size_mb
        SizeUnit.GB -> R.string.size_gb
        SizeUnit.TB -> R.string.size_tb
    }
    return stringResource(res, size.value)
}

/** "1 item" / "1,234 items". */
@Composable
@ReadOnlyComposable
fun formatItemCount(count: Int): String =
    pluralStringResource(R.plurals.item_count, count, NumberFormat.getIntegerInstance().format(count))

/** [formatSize] outside composition (notifications, workers). */
fun formatSize(resources: Resources, bytes: Long): String {
    val size = ByteFormat.format(bytes)
    val res = when (size.unit) {
        SizeUnit.B -> R.string.size_b
        SizeUnit.KB -> R.string.size_kb
        SizeUnit.MB -> R.string.size_mb
        SizeUnit.GB -> R.string.size_gb
        SizeUnit.TB -> R.string.size_tb
    }
    return resources.getString(res, size.value)
}
