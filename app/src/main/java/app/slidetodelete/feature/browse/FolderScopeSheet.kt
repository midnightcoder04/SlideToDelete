package app.slidetodelete.feature.browse

import android.app.Activity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.slidetodelete.R
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.data.media.FolderChoice
import app.slidetodelete.data.media.FolderScope
import app.slidetodelete.data.media.MediaIndexScheduler
import app.slidetodelete.data.media.MediaStoreSource
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** What Browse's title says about the photos the app works with. */
sealed interface FolderScopeTitle {
    data object All : FolderScopeTitle
    data class Some(val folders: Int) : FolderScopeTitle

    /** Android gave access to selected photos only, so there are no folders to choose from. */
    data object SelectedPhotos : FolderScopeTitle
}

/** The sheet's list: null [folders] while the phone is being read; null [chosen] means all folders. */
data class FolderScopeUiState(val folders: List<FolderChoice>? = null, val chosen: Set<Long>? = null)

@HiltViewModel
class FolderScopeViewModel @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val source: MediaStoreSource,
    private val scheduler: MediaIndexScheduler,
    private val access: AccessRepository,
) : ViewModel() {

    val title: StateFlow<FolderScopeTitle> = combine(preferences.folderScope, access.state) { scope, state ->
        when {
            state.media == AccessStatus.PARTIAL -> FolderScopeTitle.SelectedPhotos
            scope == null -> FolderScopeTitle.All
            else -> FolderScopeTitle.Some(scope.size)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FolderScopeTitle.All)

    private val _uiState = MutableStateFlow(FolderScopeUiState())
    val uiState: StateFlow<FolderScopeUiState> = _uiState.asStateFlow()

    val permissions: Array<String> = access.permissionsFor(AccessTier.MEDIA)

    /** Reads the folders from the phone itself, because the index only knows the chosen ones. */
    fun load() {
        _uiState.value = FolderScopeUiState()
        viewModelScope.launch {
            val folders = withContext(Dispatchers.IO) { FolderScope.choices(source.scanAll()) }
            _uiState.value = FolderScopeUiState(folders, FolderScope.existing(preferences.folderScope.first(), folders))
        }
    }

    fun chooseAll() {
        _uiState.value = _uiState.value.copy(chosen = null)
    }

    fun toggle(bucketId: Long) {
        _uiState.value = _uiState.value.let { it.copy(chosen = FolderScope.toggle(it.chosen, bucketId)) }
    }

    fun apply() {
        val state = _uiState.value
        if (state.folders == null) return
        // Also when the screen behind the sheet goes away with it, as on first launch.
        viewModelScope.launch {
            withContext(NonCancellable) {
                if (preferences.folderScope.first() != state.chosen) {
                    preferences.setFolderScope(state.chosen)
                    scheduler.requestSync(afterCurrent = true)
                }
            }
        }
    }

    fun onPermissionResult(activity: Activity?) {
        viewModelScope.launch {
            access.onRequestResult(activity)
            scheduler.requestSync(afterCurrent = true)
        }
    }
}

/** Browse's title: names the folders in use and opens the list to change them. */
@Composable
internal fun FolderScopeButton(title: FolderScopeTitle, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(onClickLabel = stringResource(R.string.folder_scope_change), role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(end = Spacing.xs)
            .semantics { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            when (title) {
                FolderScopeTitle.All -> stringResource(R.string.folder_scope_all)
                is FolderScopeTitle.Some -> pluralStringResource(R.plurals.folder_scope_some, title.folders, title.folders)
                FolderScopeTitle.SelectedPhotos -> stringResource(R.string.folder_scope_selected_photos)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.xs).size(20.dp).rotate(90f),
        )
    }
}

/** The list of folders to limit the app to. Done applies it; closing the sheet any other way changes nothing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScopeSheet(onDismiss: () -> Unit, viewModel: FolderScopeViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val sheet = rememberBottomSheetState(SheetValue.Hidden)
    val scope = rememberCoroutineScope()
    LaunchedEffect(viewModel) { viewModel.load() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Row(Modifier.fillMaxWidth().padding(start = Spacing.l, end = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.folder_scope_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(
                enabled = state.folders != null,
                onClick = {
                    viewModel.apply()
                    scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
                },
            ) { Text(stringResource(R.string.action_done)) }
        }
        Text(
            stringResource(R.string.folder_scope_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.xs),
        )
        val folders = state.folders
        if (folders == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(Spacing.l).navigationBarsPadding())
            return@ModalBottomSheet
        }
        // Folders with the same name, such as two called Screenshots, are told apart by where they are.
        val sameNames = remember(folders) { folders.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys }
        LazyColumn(contentPadding = PaddingValues(bottom = Spacing.xl), modifier = Modifier.navigationBarsPadding()) {
            item(key = "all") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(selected = state.chosen == null, role = Role.RadioButton, onClick = viewModel::chooseAll)
                        .heightIn(min = 56.dp)
                        .padding(horizontal = Spacing.l),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.folder_scope_all), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    RadioButton(selected = state.chosen == null, onClick = null, modifier = Modifier.padding(Spacing.m))
                }
            }
            items(folders, key = { it.bucketId }) { folder ->
                FolderRow(folder, showsPath = folder.name in sameNames, checked = state.chosen?.contains(folder.bucketId) == true) { viewModel.toggle(folder.bucketId) }
            }
        }
    }
}

@Composable
private fun FolderRow(folder: FolderChoice, showsPath: Boolean, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .heightIn(min = 64.dp)
            .padding(horizontal = Spacing.l, vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = MediaThumbnail(folder.coverUri),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.small),
        )
        Spacer(Modifier.width(Spacing.m))
        Column(Modifier.weight(1f)) {
            Text(
                folder.name ?: stringResource(R.string.home_folder_unknown),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.home_folder_details, formatItemCount(folder.itemCount), formatSize(folder.totalBytes)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (showsPath && folder.relativePath != null) {
                Text(
                    folder.relativePath.trimEnd('/'),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(Spacing.m))
    }
}
