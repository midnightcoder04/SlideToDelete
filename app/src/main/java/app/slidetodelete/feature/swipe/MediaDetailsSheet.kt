package app.slidetodelete.feature.swipe

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import app.slidetodelete.R
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.util.DurationFormat
import java.text.DateFormat
import java.util.Date

/** Everything the phone knows about the file on the card: name, folder, size, resolution, length and date. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaDetailsSheet(item: MediaItem, onDismiss: () -> Unit) {
    val date = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT).format(Date(item.effectiveDateMillis))
    val rows = listOfNotNull(
        R.string.details_name to item.displayName,
        (item.relativePath ?: item.bucketName)?.takeIf { it.isNotBlank() }?.let { R.string.details_folder to it },
        R.string.details_size to formatSize(item.sizeBytes),
        if ((item.width ?: 0) > 0 && (item.height ?: 0) > 0) {
            R.string.details_resolution to stringResource(R.string.swipe_resolution, item.width!!, item.height!!)
        } else {
            null
        },
        item.durationMillis?.let { R.string.details_length to DurationFormat.format(it) },
        // Without a capture time all there is is when the file last changed.
        (if (item.dateTakenMillis != null) R.string.details_taken else R.string.details_changed) to date,
    )
    ModalBottomSheet(onDismissRequest = onDismiss) {
        SelectionContainer {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = Spacing.xl, end = Spacing.xl, bottom = Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                rows.forEach { (label, value) ->
                    Column(Modifier.semantics(mergeDescendants = true) {}) {
                        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(value, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}
