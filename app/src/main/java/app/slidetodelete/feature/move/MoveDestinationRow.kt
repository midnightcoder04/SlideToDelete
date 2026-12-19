package app.slidetodelete.feature.move

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.slidetodelete.R
import app.slidetodelete.data.move.DestinationInfo
import app.slidetodelete.data.move.DestinationVerdict
import app.slidetodelete.data.move.MoveDestinations
import app.slidetodelete.ui.components.NavigationRow
import app.slidetodelete.ui.components.formatSize
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MoveDestinationViewModel @Inject constructor(private val destinations: MoveDestinations) : ViewModel() {
    private val _info = MutableStateFlow<DestinationInfo?>(null)
    val info: StateFlow<DestinationInfo?> = _info

    private val _verdict = MutableStateFlow<DestinationVerdict?>(null)
    val verdict: StateFlow<DestinationVerdict?> = _verdict

    fun refresh() {
        viewModelScope.launch { _info.value = destinations.describe() }
    }

    fun onPicked(uri: Uri) {
        _verdict.value = destinations.accept(uri)
        refresh()
    }
}

/** Settings row: the move destination (SD card or USB folder), tapped to choose another one in the system picker. */
@Composable
fun MoveDestinationSettingsRow(viewModel: MoveDestinationViewModel = hiltViewModel()) {
    val info by viewModel.info.collectAsStateWithLifecycle()
    val verdict by viewModel.verdict.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refresh() }
    val pick = rememberDestinationPicker(viewModel::onPicked)
    val body = when {
        verdict != null && verdict != DestinationVerdict.OK -> stringResource(
            when (verdict) {
                DestinationVerdict.PHONE_STORAGE -> R.string.move_destination_phone
                DestinationVerdict.NOT_MOUNTED -> R.string.move_destination_not_mounted
                else -> R.string.move_destination_not_local
            },
        )
        info == null -> stringResource(R.string.move_destination_none_short)
        else -> listOfNotNull(
            info!!.let { if (it.folder.isEmpty()) it.volumeName else "${it.volumeName} › ${it.folder}" },
            info!!.freeBytes?.let { stringResource(R.string.move_destination_free, formatSize(it)) },
        ).joinToString(" · ")
    }
    NavigationRow(
        title = stringResource(R.string.settings_move_destination),
        body = body,
        trailing = stringResource(if (info == null) R.string.move_destination_choose_short else R.string.move_destination_change),
        showChevron = false,
        onClick = pick,
    )
}
