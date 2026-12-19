package app.slidetodelete.feature.swipe

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.slidetodelete.R
import app.slidetodelete.data.db.AlbumChoiceRow
import app.slidetodelete.data.move.AlbumPaths
import app.slidetodelete.data.move.AlbumTarget
import app.slidetodelete.ui.components.NavigationRow
import app.slidetodelete.ui.theme.Spacing
import java.text.NumberFormat

/**
 * Picks the album "Move to an album" files into: the indexed photo and video albums MediaStore lets items be moved to
 * (under DCIM, Pictures or Movies), and "New album" (made in Pictures). Scrolls as a whole, so it works at large font
 * sizes and in landscape.
 */
@Composable
fun AlbumPickerDialog(
    choices: List<AlbumChoiceRow>,
    current: AlbumTarget?,
    onPick: (AlbumTarget) -> Unit,
    onDismiss: () -> Unit,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    val usable = choices.filter { AlbumPaths.isAlbumRoot(it.relativePath) }
    val newTarget = AlbumPaths.newAlbum(name)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (creating) R.string.swipe_album_new else R.string.swipe_album_pick_title)) },
        text = {
            if (creating) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(MAX_NAME) },
                        label = { Text(stringResource(R.string.swipe_album_new_label)) },
                        singleLine = true,
                        isError = name.isNotBlank() && newTarget == null,
                        supportingText = if (name.isNotBlank() && newTarget == null) {
                            { Text(stringResource(R.string.swipe_album_new_invalid)) }
                        } else {
                            null
                        },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { newTarget?.let(onPick) }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        stringResource(R.string.swipe_album_new_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                    if (usable.isEmpty()) {
                        item(key = "none") {
                            Text(
                                stringResource(R.string.swipe_album_pick_none),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = Spacing.s),
                            )
                        }
                    }
                    item(key = "new") {
                        NavigationRow(
                            title = stringResource(R.string.swipe_album_new),
                            icon = R.drawable.ic_edit,
                            showChevron = false,
                            onClick = { creating = true },
                        )
                    }
                    item(key = "divider") { HorizontalDivider() }
                    items(usable, key = { it.bucketId }) { choice ->
                        val label = choice.bucketName ?: choice.relativePath.trimEnd('/').substringAfterLast('/')
                        val selected = current != null && AlbumPaths.samePath(current.relativePath, choice.relativePath)
                        NavigationRow(
                            title = label,
                            body = choice.relativePath.trimEnd('/') + "\n" +
                                pluralStringResource(R.plurals.swipe_album_items, choice.itemCount, NumberFormat.getIntegerInstance().format(choice.itemCount)),
                            icon = if (selected) R.drawable.ic_check else R.drawable.ic_folder,
                            showChevron = false,
                            onClick = { onPick(AlbumTarget(AlbumPaths.normalize(choice.relativePath) ?: choice.relativePath, label)) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (creating) {
                TextButton(onClick = { newTarget?.let(onPick) }, enabled = newTarget != null) { Text(stringResource(R.string.swipe_album_create)) }
            }
        },
        dismissButton = {
            TextButton(onClick = { if (creating) creating = false else onDismiss() }) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

private const val MAX_NAME = 80
