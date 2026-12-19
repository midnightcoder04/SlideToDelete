package app.slidetodelete.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.slidetodelete.R
import app.slidetodelete.data.db.BucketChoiceRow
import app.slidetodelete.data.db.ProtectedBucketRow
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.protect.ProtectionRepository
import app.slidetodelete.ui.components.NavigationRow
import app.slidetodelete.ui.components.SwitchRow
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProtectionUiState(
    val protectFavorites: Boolean = true,
    val buckets: List<ProtectedBucketRow> = emptyList(),
    /** Albums that can still be protected (indexed, not protected yet). */
    val choices: List<BucketChoiceRow> = emptyList(),
    val autoplayAudio: Boolean = false,
)

/** Settings for protection (favourites, protected albums) and audio playback. */
@HiltViewModel
class ProtectionSettingsViewModel @Inject constructor(
    private val protection: ProtectionRepository,
    private val preferences: UserPreferencesRepository,
) : ViewModel() {

    val uiState: StateFlow<ProtectionUiState> = combine(
        protection.protectFavorites,
        protection.protectedBuckets,
        protection.bucketChoices,
        preferences.autoplayAudio,
    ) { favorites, buckets, choices, autoplay ->
        ProtectionUiState(favorites, buckets, choices.filterNot { it.isProtected }, autoplay)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProtectionUiState())

    fun setProtectFavorites(enabled: Boolean) {
        viewModelScope.launch { protection.setProtectFavorites(enabled) }
    }

    fun protect(choice: BucketChoiceRow) {
        viewModelScope.launch { protection.protectBucket(choice.bucketId, choice.bucketName) }
    }

    fun unprotect(bucketId: Long) {
        viewModelScope.launch { protection.unprotectBucket(bucketId) }
    }

    fun setAutoplayAudio(enabled: Boolean) {
        viewModelScope.launch { preferences.setAutoplayAudio(enabled) }
    }
}

/**
 * "Protection": the favourites switch and the protected-albums list (add from a list of indexed albums, remove).
 * Protected items are never suggested for cleanup or shrinking and can never be staged.
 */
@Composable
fun ProtectionSection(modifier: Modifier = Modifier, viewModel: ProtectionSettingsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var picking by rememberSaveable { mutableStateOf(false) }
    SettingsGroup(
        stringResource(R.string.settings_section_protection),
        modifier,
        supporting = stringResource(R.string.settings_protection_body),
    ) {
        SwitchRow(
            title = stringResource(R.string.settings_protect_favorites),
            body = stringResource(R.string.settings_protect_favorites_body),
            checked = state.protectFavorites,
            onCheckedChange = viewModel::setProtectFavorites,
        )
        Text(
            stringResource(R.string.settings_protected_albums),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(start = Spacing.l, end = Spacing.l, top = Spacing.s),
        )
        if (state.buckets.isEmpty()) {
            Text(
                stringResource(R.string.settings_protected_albums_none),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.xs),
            )
        }
        state.buckets.forEach { bucket ->
            val name = bucket.bucketName ?: stringResource(R.string.home_folder_unknown)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = Spacing.l, end = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_shield), contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                Spacer(Modifier.width(Spacing.m))
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.home_folder_details, formatItemCount(bucket.itemCount), formatSize(bucket.totalBytes)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val description = stringResource(R.string.settings_protected_albums_remove_description, name)
                TextButton(onClick = { viewModel.unprotect(bucket.bucketId) }, modifier = Modifier.semantics { contentDescription = description }) {
                    Text(stringResource(R.string.settings_protected_albums_remove))
                }
            }
        }
        TextButton(
            onClick = { picking = true },
            enabled = state.choices.isNotEmpty(),
            modifier = Modifier.padding(horizontal = Spacing.s),
        ) { Text(stringResource(R.string.settings_protected_albums_add)) }
    }
    if (picking) {
        AlbumPickerDialog(
            choices = state.choices,
            onPick = {
                picking = false
                viewModel.protect(it)
            },
            onDismiss = { picking = false },
        )
    }
}

/** A list of the indexed albums (photos, videos and audio folders) that are not protected yet. */
@Composable
private fun AlbumPickerDialog(choices: List<BucketChoiceRow>, onPick: (BucketChoiceRow) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_protected_albums_pick)) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                items(choices, key = { it.bucketId }) { choice ->
                    NavigationRow(
                        title = choice.bucketName ?: stringResource(R.string.home_folder_unknown),
                        body = listOfNotNull(
                            choice.relativePath?.trimEnd('/'),
                            stringResource(R.string.home_folder_details, formatItemCount(choice.itemCount), formatSize(choice.totalBytes)),
                        ).joinToString("\n"),
                        icon = R.drawable.ic_folder,
                        showChevron = false,
                        onClick = { onPick(choice) },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** "Audio": whether audio starts playing by itself on the audio swipe deck. Off by default. */
@Composable
fun AudioSettingsSection(modifier: Modifier = Modifier, viewModel: ProtectionSettingsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SettingsGroup(stringResource(R.string.settings_section_audio), modifier) {
        SwitchRow(
            title = stringResource(R.string.settings_autoplay_audio),
            body = stringResource(R.string.settings_autoplay_audio_body),
            checked = state.autoplayAudio,
            onCheckedChange = viewModel::setAutoplayAudio,
        )
    }
}
