package app.slidetodelete.feature.audio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.audio.AudioCategory
import app.slidetodelete.data.audio.AudioEntry
import app.slidetodelete.data.audio.AudioSort
import app.slidetodelete.data.audio.CategorySummary
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.access.rememberAccessRequester
import app.slidetodelete.ui.components.AccessPrompt
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.BottomActionBar
import app.slidetodelete.ui.components.ContentPhase
import app.slidetodelete.ui.components.DestructiveButton
import app.slidetodelete.ui.components.EmptyState
import app.slidetodelete.ui.components.IconBadge
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.ui.components.PhaseContent
import app.slidetodelete.ui.components.ProtectedBadge
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.ThumbnailRow
import app.slidetodelete.ui.components.TopBarAction
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.components.stagedMessage
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.StorageCategory
import app.slidetodelete.ui.theme.appColors
import app.slidetodelete.util.DurationFormat
import java.text.DateFormat
import java.util.Date

@Composable
fun AudioRoute(onBack: () -> Unit, onNavigate: (AppRoute) -> Unit, viewModel: AudioViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val context = LocalContext.current
    val navigate by rememberUpdatedState(onNavigate)
    val request = rememberAccessRequester(viewModel.permissions) { activity -> viewModel.onAudioRequestResult(activity) }

    // Audio access is asked for here and only here: once, when the screen is first opened without it.
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.accessResolved, state.access) {
        if (state.accessResolved && state.access == AccessStatus.NOT_REQUESTED && !asked) {
            asked = true
            request()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is AudioEvent.Staged -> {
                    val result = snackbar.showSnackbar(
                        stagedMessage(resources, R.plurals.audio_staged_done, event.outcome),
                        actionLabel = resources.getString(R.string.smart_go_review).takeIf { event.outcome.staged > 0 },
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) navigate(AppRoute.Review)
                }
                AudioEvent.ProtectedItem -> snackbar.showSnackbar(resources.getString(R.string.protected_item_message))
                AudioEvent.ScanStarted -> snackbar.showSnackbar(resources.getString(R.string.audio_duplicates_scan_started))
                is AudioEvent.Move -> navigate(AppRoute.Moves(event.protectedSkipped))
            }
        }
    }

    AudioScreen(
        state = state,
        snackbar = snackbar,
        actions = AudioActions(
            onBack = onBack,
            onRequestAccess = {
                if (state.access == AccessStatus.PERMANENTLY_DENIED) context.startActivity(viewModel.appSettingsIntent()) else request()
            },
            onCategory = viewModel::setCategory,
            onFolder = viewModel::setFolder,
            onSort = viewModel::setSort,
            onToggle = viewModel::toggle,
            onClearSelection = viewModel::clearSelection,
            onStage = viewModel::stageSelected,
            onMove = viewModel::moveSelected,
            onSelectDuplicateExtras = viewModel::selectDuplicateExtras,
            onScanDuplicates = viewModel::startDuplicateScan,
            onSwipe = { navigate(AppRoute.SwipeDeck(DeckId.Audio.key)) },
        ),
    )
}

class AudioActions(
    val onBack: () -> Unit,
    val onRequestAccess: () -> Unit,
    val onCategory: (AudioCategory?) -> Unit,
    val onFolder: (Long?) -> Unit,
    val onSort: (AudioSort) -> Unit,
    val onToggle: (AudioEntry) -> Unit,
    val onClearSelection: () -> Unit,
    val onStage: () -> Unit,
    val onMove: () -> Unit,
    val onSelectDuplicateExtras: () -> Unit,
    val onScanDuplicates: () -> Unit,
    val onSwipe: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioScreen(state: AudioUiState, snackbar: SnackbarHostState, actions: AudioActions) {
    val player = rememberAudioPlayerState()
    var sortMenu by remember { mutableStateOf(false) }
    Scaffold(
        contentWindowInsets = AppInsets.content,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            AppTopBar(
                stringResource(R.string.audio_title),
                onBack = actions.onBack,
                actions = {
                    if (state.hasAccess) {
                        Box {
                            TopBarAction(R.drawable.ic_sort, stringResource(R.string.audio_sort), { sortMenu = true })
                            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                AudioSort.entries.forEach { sort ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(sort.label())) },
                                        leadingIcon = if (sort == state.sort) {
                                            { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
                                        } else {
                                            null
                                        },
                                        onClick = {
                                            sortMenu = false
                                            actions.onSort(sort)
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (state.selectedCount > 0) {
                BottomActionBar {
                    Text(
                        stringResource(R.string.home_folder_details, formatItemCount(state.selectedCount), formatSize(state.selectedBytes)),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        TextButton(onClick = actions.onClearSelection, enabled = !state.busy) { Text(stringResource(R.string.audio_clear_selection)) }
                        OutlinedButton(onClick = actions.onMove, enabled = !state.busy) { Text(stringResource(R.string.browse_action_move)) }
                    }
                    DestructiveButton(
                        text = stringResource(R.string.audio_stage_selected, formatItemCount(state.selectedCount), formatSize(state.selectedBytes)),
                        onClick = actions.onStage,
                        enabled = !state.busy,
                    )
                }
            }
        },
    ) { padding ->
        when {
            !state.accessResolved -> LoadingState(Modifier.padding(padding))
            !state.hasAccess -> AudioAccess(state.access, actions.onRequestAccess, Modifier.padding(padding))
            else -> PhaseContent(
                phase = when {
                    state.loading || (state.snapshot.entries.isEmpty() && state.indexing) -> ContentPhase.LOADING
                    state.snapshot.entries.isEmpty() -> ContentPhase.EMPTY
                    else -> ContentPhase.CONTENT
                },
                modifier = Modifier.fillMaxSize(),
                loading = { LoadingState(Modifier.padding(padding), text = stringResource(R.string.audio_loading)) },
                empty = {
                    EmptyState(
                        title = stringResource(R.string.audio_empty_title),
                        body = stringResource(R.string.audio_empty_body),
                        icon = R.drawable.ic_music_note,
                        modifier = Modifier.padding(padding),
                    )
                },
            ) {
                AudioList(state, player, actions, listPadding(padding))
            }
        }
    }
}

@Composable
private fun AudioAccess(status: AccessStatus, onRequest: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(Spacing.screen)) {
        AccessPrompt(
            title = stringResource(R.string.audio_access_title),
            body = stringResource(
                if (status == AccessStatus.PERMANENTLY_DENIED) R.string.audio_access_body_settings else R.string.audio_access_body,
            ),
            actionLabel = stringResource(
                if (status == AccessStatus.PERMANENTLY_DENIED) R.string.audio_access_open_settings else R.string.audio_access_allow,
            ),
            onAction = onRequest,
            icon = R.drawable.ic_music_note,
        )
    }
}

@Composable
private fun AudioList(state: AudioUiState, player: AudioPlayerState, actions: AudioActions, contentPadding: PaddingValues) {
    LazyColumn(
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "summary") {
            Text(
                stringResource(R.string.home_folder_details, formatItemCount(state.snapshot.entries.size), formatSize(state.snapshot.totalBytes)),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item(key = "categories") {
            CategoryCards(
                categories = state.snapshot.categories.filter { it.count > 0 || it.category == AudioCategory.DUPLICATES },
                selected = state.category,
                onSelect = { actions.onCategory(if (it == state.category) null else it) },
                modifier = Modifier.padding(vertical = Spacing.s),
            )
        }
        item(key = "filters") {
            Filters(state, actions)
        }
        if (state.category == AudioCategory.DUPLICATES) {
            item(key = "duplicates") { DuplicatesNote(state, actions) }
        }
        if (state.list.isEmpty()) {
            item(key = "none") {
                Text(
                    stringResource(R.string.audio_list_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = Spacing.l),
                )
            }
        }
        items(state.list, key = { it.id }) { entry ->
            AudioRow(
                entry = entry,
                selected = entry.id in state.selected,
                enabled = !state.busy,
                player = player,
                onToggle = { actions.onToggle(entry) },
                modifier = Modifier.animateItem(),
            )
        }
    }
}

/** Two cards per row (they wrap under each other at large font sizes); tapping one filters the list to it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryCards(
    categories: List<CategorySummary>,
    selected: AudioCategory?,
    onSelect: (AudioCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
        maxItemsInEachRow = 2,
    ) {
        categories.forEach { summary ->
            val isSelected = summary.category == selected
            AppCard(
                modifier = Modifier.weight(1f).heightIn(min = 96.dp),
                onClick = { onSelect(summary.category) },
                containerColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                contentPadding = PaddingValues(Spacing.m),
            ) {
                val audioAccent = MaterialTheme.appColors.category(StorageCategory.AUDIO)
                IconBadge(
                    painterResource(summary.category.icon()),
                    size = 36.dp,
                    containerColor = audioAccent.container,
                    contentColor = audioAccent.onContainer,
                )
                Spacer(Modifier.height(Spacing.s))
                Text(stringResource(summary.category.label()), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.home_folder_details, formatItemCount(summary.count), formatSize(summary.bytes)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filters(state: AudioUiState, actions: AudioActions) {
    var folderMenu by remember { mutableStateOf(false) }
    Column {
        SectionHeader(
            state.category?.let { stringResource(it.label()) } ?: stringResource(R.string.audio_all),
            supporting = stringResource(R.string.audio_sorted_by, stringResource(state.sort.label())),
            action = if (state.category != null) {
                { TextButton(onClick = { actions.onCategory(null) }) { Text(stringResource(R.string.audio_show_all)) } }
            } else {
                null
            },
        )
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Box {
                val folderName = state.bucketId?.let { id -> state.snapshot.folders.firstOrNull { it.bucketId == id }?.name }
                OutlinedButton(onClick = { folderMenu = true }) {
                    Icon(painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.s))
                    Text(
                        if (state.bucketId == null) stringResource(R.string.audio_all_folders) else folderName ?: stringResource(R.string.home_folder_unknown),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                DropdownMenu(expanded = folderMenu, onDismissRequest = { folderMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.audio_all_folders)) },
                        onClick = {
                            folderMenu = false
                            actions.onFolder(null)
                        },
                    )
                    state.snapshot.folders.forEach { folder ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        R.string.audio_folder_option,
                                        folder.name ?: stringResource(R.string.home_folder_unknown),
                                        formatItemCount(folder.count),
                                    ),
                                )
                            },
                            onClick = {
                                folderMenu = false
                                actions.onFolder(folder.bucketId)
                            },
                        )
                    }
                }
            }
            OutlinedButton(onClick = actions.onSwipe) {
                Icon(painterResource(R.drawable.ic_swipe), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(Spacing.s))
                Text(stringResource(R.string.audio_swipe))
            }
        }
    }
}

@Composable
private fun DuplicatesNote(state: AudioUiState, actions: AudioActions) {
    AppCard(Modifier.padding(vertical = Spacing.s)) {
        if (!state.snapshot.duplicateScanRan) {
            Text(stringResource(R.string.audio_duplicates_not_scanned), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = actions.onScanDuplicates) { Text(stringResource(R.string.audio_duplicates_scan)) }
        } else {
            Text(stringResource(R.string.audio_duplicates_body), style = MaterialTheme.typography.bodyMedium)
            if (state.duplicateExtras.isNotEmpty()) {
                TextButton(onClick = actions.onSelectDuplicateExtras, enabled = !state.busy) {
                    Text(stringResource(R.string.audio_duplicates_select_extras, formatItemCount(state.duplicateExtras.size)))
                }
            }
        }
    }
}

/**
 * One audio file: checkbox (or the shield when protected), artwork or a kind icon, title/artist or file name,
 * duration, size, date and folder, and a play/pause button. The playing row grows a seek bar.
 */
@Composable
private fun AudioRow(
    entry: AudioEntry,
    selected: Boolean,
    enabled: Boolean,
    player: AudioPlayerState,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = entry.item
    val loaded = player.currentUri == item.uri
    val playing = loaded && player.isPlaying
    val date = remember(item.effectiveDateMillis) { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(item.effectiveDateMillis)) }
    val unknownFolder = stringResource(R.string.home_folder_unknown)
    Column(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) MaterialTheme.appColors.destructiveContainer.copy(alpha = 0.5f) else Color.Transparent),
    ) {
        ThumbnailRow(
            title = item.audioTitle(),
            model = MediaThumbnail(item.uri),
            placeholderIcon = audioKindIcon(item.audioKind),
            placeholderUnderModel = true,
            subtitle = listOfNotNull(item.artist, item.durationMillis?.let(DurationFormat::format), formatSize(item.sizeBytes)).joinToString(" · "),
            supporting = listOf(date, item.bucketName?.takeIf { it.isNotBlank() } ?: unknownFolder).joinToString(" · "),
            modifier = Modifier.toggleable(value = selected, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() }),
            leadingContent = {
                if (entry.isProtected) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { ProtectedBadge() }
                } else {
                    Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
                }
            },
            trailingContent = {
                FilledTonalIconButton(onClick = { player.toggle(item.uri) }) {
                    Icon(
                        painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                        contentDescription = stringResource(if (playing) R.string.audio_pause else R.string.audio_play, item.audioTitle()),
                    )
                }
            },
        )
        if (loaded) {
            AudioSeekBar(player, item.durationMillis, Modifier.padding(horizontal = Spacing.m))
        }
    }
}
