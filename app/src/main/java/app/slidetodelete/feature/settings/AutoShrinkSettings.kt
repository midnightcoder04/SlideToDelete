package app.slidetodelete.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.slidetodelete.R
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.compress.AutoOriginalAction
import app.slidetodelete.data.compress.AutoShrinkAge
import app.slidetodelete.data.compress.AutoShrinkKinds
import app.slidetodelete.data.compress.AutoShrinkPlanner
import app.slidetodelete.data.compress.AutoShrinkScheduler
import app.slidetodelete.data.compress.AutoShrinkSettings
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.ui.components.ChipRow
import app.slidetodelete.ui.components.SwitchRow
import app.slidetodelete.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AutoShrinkUiState(
    val settings: AutoShrinkSettings = AutoShrinkSettings(),
    val originals: AutoOriginalAction = AutoOriginalAction.REVIEW,
)

@HiltViewModel
class AutoShrinkSettingsViewModel @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val scheduler: AutoShrinkScheduler,
    private val access: AccessRepository,
) : ViewModel() {

    private val manageMedia = MutableStateFlow(access.canManageMedia())

    val uiState: StateFlow<AutoShrinkUiState> = combine(
        preferences.autoShrinkSettings,
        preferences.compressionSettings,
        manageMedia,
    ) { settings, compression, manage ->
        AutoShrinkUiState(settings, AutoShrinkPlanner.originalAction(compression.originals, manage))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutoShrinkUiState())

    /** MANAGE_MEDIA is granted in system settings; re-read it when the screen comes back. */
    fun refresh() {
        manageMedia.value = access.canManageMedia()
    }

    fun update(transform: (AutoShrinkSettings) -> AutoShrinkSettings) {
        viewModelScope.launch {
            val updated = transform(preferences.autoShrinkSettings.first())
            preferences.setAutoShrinkSettings(updated)
            scheduler.sync(updated)
        }
    }
}

/**
 * "Auto-shrink" (off by default): what, older than what, and an honest account of when it runs and what happens to
 * the originals. Charging is not a choice: the run only ever happens while charging and idle.
 */
@Composable
fun AutoShrinkSection(modifier: Modifier = Modifier, viewModel: AutoShrinkSettingsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    val settings = state.settings
    SettingsGroup(modifier, title = stringResource(R.string.settings_section_auto_shrink)) {
        SwitchRow(
            title = stringResource(R.string.settings_auto_shrink),
            body = stringResource(R.string.settings_auto_shrink_body),
            checked = settings.enabled,
            onCheckedChange = { on -> viewModel.update { it.copy(enabled = on) } },
        )
        Column(
            Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(stringResource(R.string.settings_auto_shrink_what), style = MaterialTheme.typography.labelLarge)
            ChipRow(
                AutoShrinkKinds.entries,
                settings.kinds,
                { kinds -> viewModel.update { it.copy(kinds = kinds) } },
                { stringResource(kindLabel(it)) },
                enabled = settings.enabled,
            )
            Text(
                stringResource(R.string.settings_auto_shrink_what_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(stringResource(R.string.settings_auto_shrink_age), style = MaterialTheme.typography.labelLarge)
            ChipRow(
                AutoShrinkAge.entries,
                settings.olderThan,
                { age -> viewModel.update { it.copy(olderThan = age) } },
                { stringResource(ageLabel(it)) },
                enabled = settings.enabled,
            )
            Text(
                stringResource(
                    when (state.originals) {
                        AutoOriginalAction.KEEP -> R.string.settings_auto_shrink_originals_keep
                        AutoOriginalAction.TRASH_ON_OPEN -> R.string.settings_auto_shrink_originals_manage
                        AutoOriginalAction.REVIEW -> R.string.settings_auto_shrink_originals_review
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun kindLabel(kinds: AutoShrinkKinds): Int = when (kinds) {
    AutoShrinkKinds.PHOTOS -> R.string.settings_auto_shrink_photos
    AutoShrinkKinds.VIDEOS -> R.string.settings_auto_shrink_videos
    AutoShrinkKinds.BOTH -> R.string.settings_auto_shrink_both
}

private fun ageLabel(age: AutoShrinkAge): Int = when (age) {
    AutoShrinkAge.MONTHS_6 -> R.string.settings_auto_shrink_6_months
    AutoShrinkAge.YEAR_1 -> R.string.settings_auto_shrink_1_year
    AutoShrinkAge.YEARS_2 -> R.string.settings_auto_shrink_2_years
}
