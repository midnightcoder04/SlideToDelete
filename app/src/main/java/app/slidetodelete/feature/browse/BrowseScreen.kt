package app.slidetodelete.feature.browse

import app.slidetodelete.ui.access.rememberAccessRequester
import app.slidetodelete.navigation.glideToTop
import app.slidetodelete.navigation.ScrollToTopEffect
import app.slidetodelete.feature.swipe.ViewerMark
import app.slidetodelete.feature.swipe.ViewerDecisions
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import app.slidetodelete.R
import app.slidetodelete.feature.smart.smartSetLabel
import app.slidetodelete.data.browse.BrowseQueryCodec
import app.slidetodelete.data.browse.FilterSpec
import app.slidetodelete.data.browse.SavedFilter
import app.slidetodelete.data.browse.Selection
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.feature.swipe.FullScreenViewer
import app.slidetodelete.ui.components.TileBounds
import app.slidetodelete.ui.components.stagedMessage
import app.slidetodelete.navigation.HideNavigationChrome
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.BackButton
import app.slidetodelete.ui.components.BottomActionBar
import app.slidetodelete.ui.components.DestructiveButton
import app.slidetodelete.ui.components.EmptyState
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import kotlinx.coroutines.launch
import java.text.NumberFormat

@Composable
fun BrowseRoute(
    onBack: (() -> Unit)?,
    onOpenDeck: (DeckId) -> Unit,
    onReview: () -> Unit,
    onFolders: () -> Unit,
    onCompress: (String) -> Unit,
    onTrim: (Long) -> Unit = {},
    onMove: (Int) -> Unit = {},
    viewModel: BrowseViewModel = hiltViewModel(),
    folderScope: FolderScopeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val items = viewModel.pages.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val resources = LocalResources.current
    val openDeck by rememberUpdatedState(onOpenDeck)
    val review by rememberUpdatedState(onReview)
    val compress by rememberUpdatedState(onCompress)
    val trim by rememberUpdatedState(onTrim)
    val move by rememberUpdatedState(onMove)

    val scopeTitle by folderScope.title.collectAsStateWithLifecycle()
    val requestAccess = rememberAccessRequester(folderScope.permissions, folderScope::onPermissionResult)
    var choosingFolders by rememberSaveable { mutableStateOf(false) }
    if (choosingFolders) FolderScopeSheet(onDismiss = { choosingFolders = false }, viewModel = folderScope)

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val count = { n: Int -> NumberFormat.getIntegerInstance().format(n) }
            when (event) {
                is BrowseEvent.OpenDeck -> openDeck(event.deckId)
                is BrowseEvent.Compress -> compress(event.selectionSet)
                is BrowseEvent.Trim -> trim(event.mediaId)
                is BrowseEvent.Move -> move(event.outcome.protectedSkipped)
                BrowseEvent.NotOneVideo -> launch {
                    snackbar.showSnackbar(resources.getString(R.string.smart_trim_select_one))
                }
                is BrowseEvent.Share -> {
                    context.startActivity(shareIntent(event.batch.items, resources.getString(R.string.browse_share_title)))
                    if (event.batch.totalSelected > event.batch.items.size) {
                        launch {
                            snackbar.showSnackbar(
                                resources.getString(R.string.browse_share_capped, count(event.batch.items.size), count(event.batch.totalSelected)),
                            )
                        }
                    }
                }
                is BrowseEvent.Staged -> launch {
                    val result = snackbar.showSnackbar(
                        message = stagedMessage(resources, R.plurals.browse_staged_done, event.outcome),
                        actionLabel = resources.getString(R.string.review_banner_action).takeIf { event.outcome.staged > 0 },
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) review()
                }
                is BrowseEvent.Kept -> launch {
                    snackbar.showSnackbar(resources.getQuantityString(R.plurals.browse_kept_done, event.count, count(event.count)))
                }
                is BrowseEvent.FilterSaved -> launch {
                    snackbar.showSnackbar(resources.getString(R.string.browse_saved_done, event.name))
                }
                BrowseEvent.NothingSelected -> launch {
                    snackbar.showSnackbar(resources.getString(R.string.browse_nothing_selected))
                }
            }
        }
    }

    BrowseScreen(
        state = state,
        items = items,
        snackbar = snackbar,
        // Browse opened on a folder or a result keeps its plain title.
        scopeTitle = scopeTitle.takeIf { onBack == null },
        onScope = { if (scopeTitle == FolderScopeTitle.SelectedPhotos) requestAccess() else choosingFolders = true },
        actions = BrowseActions(
            onBack = onBack,
            onFolders = onFolders,
            onFilterChange = viewModel::updateFilter,
            onResetFilters = viewModel::resetFilters,
            onNameInput = viewModel::setNameInput,
            onSort = viewModel::setSort,
            onColumns = viewModel::setColumns,
            onGroupHeaders = viewModel::setGroupHeaders,
            onSelectionChange = viewModel::setSelection,
            onSelectAll = viewModel::selectAll,
            onInvert = viewModel::invertSelection,
            onClearSelection = viewModel::clearSelection,
            onStage = viewModel::stageSelected,
            onKeep = viewModel::keepSelected,
            onShare = viewModel::shareSelected,
            onCompress = viewModel::compressSelected,
            onMove = viewModel::moveSelected,
            onTrim = viewModel::trimSelected,
            onOpenTrim = { trim(it) },
            onToggleStaged = viewModel::toggleStaged,
            onToggleKept = viewModel::toggleKept,
            onSwipe = viewModel::swipeThisFilter,
            onSave = viewModel::saveFilter,
            onApplySaved = viewModel::applySaved,
            onRenameSaved = viewModel::renameSaved,
            onDeleteSaved = viewModel::deleteSaved,
        ),
    )
}

/** Callbacks of the browse screen, grouped to keep the composable signatures readable. */
class BrowseActions(
    /** Null on the Browse tab (no back arrow); set when Browse was opened on a folder or a cleanup result. */
    val onBack: (() -> Unit)?,
    val onFolders: () -> Unit,
    val onFilterChange: ((FilterSpec) -> FilterSpec) -> Unit,
    val onResetFilters: () -> Unit,
    val onNameInput: (String) -> Unit,
    val onSort: (DeckOrder) -> Unit,
    val onColumns: (Int) -> Unit,
    val onGroupHeaders: (Boolean) -> Unit,
    val onSelectionChange: (Selection) -> Unit,
    val onSelectAll: () -> Unit,
    val onInvert: () -> Unit,
    val onClearSelection: () -> Unit,
    val onStage: () -> Unit,
    val onKeep: () -> Unit,
    val onShare: () -> Unit,
    val onCompress: () -> Unit,
    /** Move the selection to an SD card or USB drive. */
    val onMove: () -> Unit,
    /** Trim the one selected video. */
    val onTrim: () -> Unit,
    /** Trim a video opened in the viewer. */
    val onOpenTrim: (Long) -> Unit,
    /** Delete and Keep in the viewer; the flag says whether the item already is on the delete list, or kept. */
    val onToggleStaged: (MediaItem, Boolean) -> Unit,
    val onToggleKept: (MediaItem, Boolean) -> Unit,
    val onSwipe: () -> Unit,
    val onSave: (String) -> Unit,
    val onApplySaved: (SavedFilter) -> Unit,
    val onRenameSaved: (SavedFilter, String) -> Unit,
    val onDeleteSaved: (SavedFilter) -> Unit,
)

/** Which sheet or dialog is open. */
private sealed interface BrowseOverlay {
    data class Filters(val dimension: FilterDimension?) : BrowseOverlay
    data object SavedList : BrowseOverlay
    data object SaveNew : BrowseOverlay
    data class Rename(val saved: SavedFilter) : BrowseOverlay
    data class Delete(val saved: SavedFilter) : BrowseOverlay
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    state: BrowseUiState,
    items: LazyPagingItems<BrowseEntry>,
    snackbar: SnackbarHostState,
    actions: BrowseActions,
    scopeTitle: FolderScopeTitle? = null,
    onScope: () -> Unit = {},
) {
    var overlay by remember { mutableStateOf<BrowseOverlay?>(null) }
    var viewing by remember { mutableStateOf<Long?>(null) }
    val bounds = remember { TileBounds() }
    var searching by rememberSaveable { mutableStateOf(state.nameInput.isNotEmpty()) }
    val gridState = rememberLazyGridState()
    ScrollToTopEffect { gridState.glideToTop() }

    BackHandler(enabled = state.selecting) { actions.onClearSelection() }
    // The selection bar takes the place of the app's bottom bar while selecting.
    HideNavigationChrome(state.selecting)
    BackHandler(enabled = searching && !state.selecting) {
        searching = false
        actions.onNameInput("")
    }

    // A new filter or sort starts at the top (but returning to the screen or rotating keeps the position).
    var shownQuery by rememberSaveable { mutableStateOf(BrowseQueryCodec.encode(state.query)) }
    LaunchedEffect(state.query) {
        val encoded = BrowseQueryCodec.encode(state.query)
        if (encoded != shownQuery) {
            shownQuery = encoded
            gridState.scrollToItem(0)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = AppInsets.content,
        topBar = {
            if (state.selecting) {
                SelectionTopBar(state, actions)
            } else {
                BrowseTopBar(
                    state = state,
                    searching = searching,
                    onSearchingChange = { open ->
                        searching = open
                        if (!open) actions.onNameInput("")
                    },
                    onOverlay = { overlay = it },
                    actions = actions,
                    scopeTitle = scopeTitle,
                    onScope = onScope,
                )
            }
        },
        bottomBar = {
            AnimatedVisibility(state.selecting, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                SelectionBar(state, actions)
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            FilterChipsRow(state, onOpen = { overlay = BrowseOverlay.Filters(it) }, onFilterChange = actions.onFilterChange, onReset = actions.onResetFilters)
            SummaryRow(state, onSwipe = actions.onSwipe)
            val loadingFirstPage = items.loadState.refresh is LoadState.Loading && items.itemCount == 0
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loadingFirstPage -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    items.itemCount == 0 && state.summary != null -> EmptyResult(state.query.filter.activeCount > 0, actions.onResetFilters)
                    else -> BrowseGrid(
                        bounds = bounds,
                        items = items,
                        state = gridState,
                        columns = state.columns,
                        selection = state.selection,
                        grouped = state.grouped,
                        onOpen = { viewing = it.id },
                        onSelectionChange = actions.onSelectionChange,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        onColumns = actions.onColumns,
                    )
                }
            }
        }
    }

    viewing?.let { startId -> BrowseViewer(startId, items, gridState, bounds, actions, onClose = { viewing = null }) }

    when (val o = overlay) {
        is BrowseOverlay.Filters -> FilterSheet(
            dimension = o.dimension,
            spec = state.query.filter,
            folders = state.folders,
            months = state.months,
            onChange = actions.onFilterChange,
            onReset = actions.onResetFilters,
            onDismiss = { overlay = null },
        )
        BrowseOverlay.SavedList -> SavedFiltersSheet(
            state = state,
            onApply = {
                actions.onApplySaved(it)
                overlay = null
            },
            onSaveNew = { overlay = BrowseOverlay.SaveNew },
            onRename = { overlay = BrowseOverlay.Rename(it) },
            onDelete = { overlay = BrowseOverlay.Delete(it) },
            onDismiss = { overlay = null },
        )
        BrowseOverlay.SaveNew -> NameDialog(
            title = stringResource(R.string.browse_save_title),
            initial = "",
            onConfirm = {
                actions.onSave(it)
                overlay = null
            },
            onDismiss = { overlay = null },
        )
        is BrowseOverlay.Rename -> NameDialog(
            title = stringResource(R.string.browse_rename_title),
            initial = o.saved.name,
            onConfirm = {
                actions.onRenameSaved(o.saved, it)
                overlay = BrowseOverlay.SavedList
            },
            onDismiss = { overlay = BrowseOverlay.SavedList },
        )
        is BrowseOverlay.Delete -> AlertDialog(
            onDismissRequest = { overlay = BrowseOverlay.SavedList },
            title = { Text(stringResource(R.string.browse_delete_saved_title, o.saved.name)) },
            text = { Text(stringResource(R.string.browse_delete_saved_body)) },
            confirmButton = {
                TextButton(onClick = {
                    actions.onDeleteSaved(o.saved)
                    overlay = BrowseOverlay.SavedList
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { overlay = BrowseOverlay.SavedList }) { Text(stringResource(R.string.action_cancel)) } },
        )
        null -> Unit
    }
}

/**
 * The full-screen viewer over the items the grid has loaded. The grid follows along underneath, which both loads more
 * items around the one showing and leaves the grid at that item when the viewer closes.
 */
@Composable
private fun BrowseViewer(
    startId: Long,
    items: LazyPagingItems<BrowseEntry>,
    gridState: LazyGridState,
    bounds: TileBounds,
    actions: BrowseActions,
    onClose: () -> Unit,
) {
    val snapshot = items.itemSnapshotList
    val entries = remember(snapshot) { snapshot.items.filterIsInstance<BrowseEntry.Item>() }
    val byId = remember(entries) { entries.associateBy { it.item.id } }
    val media = remember(entries) { entries.map { it.item } }
    val scope = rememberCoroutineScope()
    FullScreenViewer(
        items = media,
        startId = startId,
        onDismiss = onClose,
        onTrim = {
            onClose()
            actions.onOpenTrim(it.id)
        },
        bounds = bounds,
        decisions = ViewerDecisions(
            markOf = { item -> byId[item.id]?.let { ViewerMark(it.isStaged, it.isKept, it.isProtected) } ?: ViewerMark() },
            onDelete = { item -> actions.onToggleStaged(item, byId[item.id]?.isStaged == true) },
            onKeep = { item -> actions.onToggleKept(item, byId[item.id]?.isKept == true) },
        ),
        onShown = { shown ->
            val list = items.itemSnapshotList
            val index = list.items.indexOfFirst { it is BrowseEntry.Item && it.item.id == shown.id }
            if (index >= 0) {
                val position = list.placeholdersBefore + index
                // Reading the entry is what tells the pager to load around it.
                items[position]
                if (gridState.layoutInfo.visibleItemsInfo.none { it.index == position }) scope.launch { gridState.scrollToItem(position) }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowseTopBar(
    state: BrowseUiState,
    searching: Boolean,
    onSearchingChange: (Boolean) -> Unit,
    onOverlay: (BrowseOverlay) -> Unit,
    actions: BrowseActions,
    scopeTitle: FolderScopeTitle?,
    onScope: () -> Unit,
) {
    var menu by remember { mutableStateOf<String?>(null) }
    TopAppBar(
        title = {
            if (searching) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                TextField(
                    value = state.nameInput,
                    onValueChange = actions.onNameInput,
                    placeholder = { Text(stringResource(R.string.browse_search_hint)) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                    ),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            } else if (scopeTitle != null && state.appliedSaved == null) {
                FolderScopeButton(scopeTitle, onScope)
            } else {
                Text(
                    state.appliedSaved?.name ?: stringResource(R.string.nav_browse),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
            }
        },
        navigationIcon = { actions.onBack?.let { BackButton(it) } },
        actions = {
            IconButton(onClick = { onSearchingChange(!searching) }) {
                Icon(
                    painterResource(if (searching) R.drawable.ic_close else R.drawable.ic_search),
                    contentDescription = stringResource(if (searching) R.string.browse_search_close else R.string.browse_search),
                )
            }
            Box {
                IconButton(onClick = { menu = MENU_SORT }) {
                    Icon(painterResource(R.drawable.ic_sort), contentDescription = stringResource(R.string.browse_sort))
                }
                DropdownMenu(expanded = menu == MENU_SORT, onDismissRequest = { menu = null }) {
                    BrowseSorts.forEach { order ->
                        DropdownMenuItem(
                            text = { Text(stringResource(sortLabel(order))) },
                            leadingIcon = { CheckMark(state.query.sort == order) },
                            onClick = {
                                actions.onSort(order)
                                menu = null
                            },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browse_group_headers)) },
                        leadingIcon = { CheckMark(state.groupHeaders) },
                        enabled = BrowseUiState.groupable(state.query.sort),
                        onClick = { actions.onGroupHeaders(!state.groupHeaders) },
                    )
                }
            }
            Box {
                IconButton(onClick = { menu = MENU_LAYOUT }) {
                    Icon(
                        painterResource(if (state.columns == 0) R.drawable.ic_view_list else R.drawable.ic_grid_view),
                        contentDescription = stringResource(R.string.browse_layout),
                    )
                }
                DropdownMenu(expanded = menu == MENU_LAYOUT, onDismissRequest = { menu = null }) {
                    BrowseLayouts.forEach { columns ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (columns == 0) {
                                        stringResource(R.string.browse_layout_list)
                                    } else {
                                        pluralStringResource(R.plurals.browse_layout_columns, columns, columns)
                                    },
                                )
                            },
                            leadingIcon = { CheckMark(state.columns == columns) },
                            onClick = {
                                actions.onColumns(columns)
                                menu = null
                            },
                        )
                    }
                }
            }
            Box {
                IconButton(onClick = { menu = MENU_MORE }) {
                    Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.action_more))
                }
                DropdownMenu(expanded = menu == MENU_MORE, onDismissRequest = { menu = null }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browse_menu_saved)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_bookmark), contentDescription = null) },
                        onClick = {
                            menu = null
                            onOverlay(BrowseOverlay.SavedList)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browse_menu_save)) },
                        onClick = {
                            menu = null
                            onOverlay(BrowseOverlay.SaveNew)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browse_menu_folders)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_folder), contentDescription = null) },
                        onClick = {
                            menu = null
                            actions.onFolders()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browse_menu_select_all)) },
                        enabled = (state.summary?.itemCount ?: 0) > 0,
                        onClick = {
                            menu = null
                            actions.onSelectAll()
                        },
                    )
                }
            }
        },
    )
}

@Composable
private fun CheckMark(checked: Boolean) {
    if (checked) {
        Icon(painterResource(R.drawable.ic_check), contentDescription = stringResource(R.string.browse_selected_option))
    } else {
        Spacer(Modifier.size(24.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(state: BrowseUiState, actions: BrowseActions) {
    var menuOpen by remember { mutableStateOf(false) }
    TopAppBar(
        title = {
            Text(
                pluralStringResource(
                    R.plurals.browse_selected_count,
                    state.selectedCount,
                    NumberFormat.getIntegerInstance().format(state.selectedCount),
                ),
            )
        },
        navigationIcon = {
            IconButton(onClick = actions.onClearSelection) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.browse_clear_selection))
            }
        },
        actions = {
            TextButton(onClick = actions.onSelectAll, enabled = !state.busy) { Text(stringResource(R.string.review_select_all)) }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.action_more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browse_invert_selection)) },
                        enabled = !state.busy,
                        onClick = {
                            menuOpen = false
                            actions.onInvert()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browse_clear_selection)) },
                        onClick = {
                            menuOpen = false
                            actions.onClearSelection()
                        },
                    )
                }
            }
        },
    )
}

@Composable
private fun FilterChipsRow(
    state: BrowseUiState,
    onOpen: (FilterDimension?) -> Unit,
    onFilterChange: ((FilterSpec) -> FilterSpec) -> Unit,
    onReset: () -> Unit,
) {
    val spec = state.query.filter
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            FilterChip(
                selected = spec.activeCount > 0,
                onClick = { onOpen(null) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_filter), contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = {
                    Text(
                        if (spec.activeCount > 0) {
                            stringResource(R.string.browse_filters_count, spec.activeCount)
                        } else {
                            stringResource(R.string.browse_filters)
                        },
                    )
                },
            )
        }
        spec.smartSet?.let { key ->
            item(key = "smart") {
                FilterChip(
                    selected = true,
                    onClick = { onFilterChange { it.copy(smartSet = null) } },
                    label = { Text(stringResource(R.string.browse_chip_smart, smartSetLabel(key)), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingIcon = {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.browse_clear_filter, smartSetLabel(key)),
                            modifier = Modifier.size(18.dp),
                        )
                    },
                )
            }
        }
        items(FilterDimension.entries, key = { it.name }) { dimension ->
            val active = isActive(dimension, spec)
            FilterChip(
                selected = active,
                onClick = { onOpen(dimension) },
                label = { Text(chipLabel(dimension, spec, state.folders), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = if (active) {
                    {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.browse_clear_filter, stringResource(dimension.title)),
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { onFilterChange { it.cleared(dimension) } },
                        )
                    }
                } else {
                    null
                },
            )
        }
        if (spec.activeCount > 0) {
            item(key = "reset") {
                TextButton(onClick = onReset) { Text(stringResource(R.string.browse_clear_all)) }
            }
        }
    }
}

@Composable
private fun SummaryRow(state: BrowseUiState, onSwipe: () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val summary = state.summary
        Text(
            if (summary == null) {
                stringResource(R.string.browse_counting)
            } else {
                stringResource(R.string.home_folder_details, formatItemCount(summary.itemCount), formatSize(summary.totalBytes))
            },
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp, end = 8.dp),
        )
        FilledTonalButton(onClick = onSwipe, enabled = (summary?.itemCount ?: 0) > 0 && !state.selecting) {
            Icon(painterResource(R.drawable.ic_swipe), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.browse_swipe_these))
        }
    }
}

@Composable
private fun EmptyResult(filtered: Boolean, onReset: () -> Unit) {
    EmptyState(
        title = stringResource(if (filtered) R.string.browse_empty_filtered else R.string.browse_empty),
        icon = if (filtered) R.drawable.ic_filter else R.drawable.ic_browse,
        actionLabel = if (filtered) stringResource(R.string.browse_clear_all) else null,
        onAction = onReset,
    )
}

/**
 * Actions on the selection. The main action (stage for deletion) is a full-width button; the others are labelled
 * buttons that wrap onto a second line at large font sizes instead of squeezing.
 */
@Composable
private fun SelectionBar(state: BrowseUiState, actions: BrowseActions) {
    val haptics = LocalHapticFeedback.current
    BottomActionBar {
        if (state.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        Text(
            stringResource(R.string.home_folder_details, formatItemCount(state.selectedCount), formatSize(state.selectedBytes)),
            style = MaterialTheme.typography.titleSmall,
        )
        val enabled = !state.busy && state.selectedCount > 0
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = actions.onKeep, enabled = enabled) {
                Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.browse_action_keep))
            }
            OutlinedButton(onClick = actions.onShare, enabled = enabled) {
                Icon(painterResource(R.drawable.ic_share), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.browse_action_share))
            }
            OutlinedButton(onClick = actions.onCompress, enabled = enabled) {
                Icon(painterResource(R.drawable.ic_compress), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.browse_action_compress))
            }
            OutlinedButton(onClick = actions.onMove, enabled = enabled) {
                Icon(painterResource(R.drawable.ic_drive_file_move), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.browse_action_move))
            }
            if (state.selectedCount == 1) {
                OutlinedButton(onClick = actions.onTrim, enabled = enabled) {
                    Icon(painterResource(R.drawable.ic_content_cut), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.browse_action_trim))
                }
            }
        }
        DestructiveButton(
            text = stringResource(R.string.browse_action_stage_size, formatSize(state.selectedBytes)),
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                actions.onStage()
            },
            enabled = enabled,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavedFiltersSheet(
    state: BrowseUiState,
    onApply: (SavedFilter) -> Unit,
    onSaveNew: () -> Unit,
    onRename: (SavedFilter) -> Unit,
    onDelete: (SavedFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.navigationBarsPadding()) {
            item(key = "title") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.browse_menu_saved), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onSaveNew) { Text(stringResource(R.string.browse_menu_save)) }
                }
                Text(
                    stringResource(R.string.browse_saved_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (state.saved.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.browse_saved_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(state.saved, key = { it.deckId.key }) { saved ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { onApply(saved) }, modifier = Modifier.weight(1f)) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(saved.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                stringResource(sortLabel(saved.query.sort)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = { onRename(saved) }) {
                        Icon(painterResource(R.drawable.ic_edit), contentDescription = stringResource(R.string.browse_rename))
                    }
                    IconButton(onClick = { onDelete(saved) }) {
                        Icon(painterResource(R.drawable.ic_delete), contentDescription = stringResource(R.string.action_delete))
                    }
                }
            }
        }
    }
}

/** Asks for the name of a saved filter. */
@Composable
internal fun NameDialog(title: String, initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(MAX_NAME_LENGTH) },
                label = { Text(stringResource(R.string.browse_save_name)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private const val MENU_SORT = "sort"
private const val MENU_LAYOUT = "layout"
private const val MENU_MORE = "more"
private const val MAX_NAME_LENGTH = 60
