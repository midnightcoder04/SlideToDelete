package app.slidetodelete.feature.swipe

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.slidetodelete.R
import app.slidetodelete.data.browse.BrowseQuery
import app.slidetodelete.data.browse.BrowseQueryCodec
import app.slidetodelete.data.browse.CustomDeckRepository
import app.slidetodelete.data.browse.FilterSpec
import app.slidetodelete.data.browse.browseQuery
import app.slidetodelete.data.db.FolderDeckRow
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.DeckStats
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.feature.browse.BrowseSorts
import app.slidetodelete.feature.browse.FilterDimension
import app.slidetodelete.feature.browse.FilterSheet
import app.slidetodelete.feature.browse.NameDialog
import app.slidetodelete.feature.browse.chipLabel
import app.slidetodelete.feature.browse.cleared
import app.slidetodelete.feature.browse.isActive
import app.slidetodelete.feature.browse.sortLabel
import app.slidetodelete.ui.components.SheetBackHandler
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.YearMonth
import javax.inject.Inject

/** Which parts of a filter make sense for a deck. */
object FilterDeckRows {
    /** All but "Kept and on the delete list": a deck never shows those. */
    val dimensions: List<FilterDimension> = FilterDimension.entries - FilterDimension.VISIBILITY

    /** The deck the app already has for [query], so the whole library does not become a second, unnamed deck. */
    fun existingDeck(query: BrowseQuery): DeckId? = DeckId.All.takeIf { query == it.browseQuery() }
}

data class FilterDeckUiState(
    val query: BrowseQuery = BrowseQuery(),
    val folders: List<FolderDeckRow> = emptyList(),
    val months: List<YearMonth> = emptyList(),
    /** What the deck would offer; null until counted. */
    val stats: DeckStats? = null,
) {
    val canStart: Boolean get() = (stats?.undecidedCount ?: 0) > 0
}

/** A filter put together on the Swipe tab. It stays as it was while the app is open, so it can be changed a little and run again. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FilterDeckViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val swipeRepository: SwipeRepository,
    private val customDecks: CustomDeckRepository,
    private val clock: Clock,
) : ViewModel() {

    private val query = savedState.getStateFlow(KEY_QUERY, "").map { BrowseQueryCodec.decode(it) ?: BrowseQuery() }

    val uiState: StateFlow<FilterDeckUiState> = combine(
        // The query and its count together, so the number on screen always belongs to the rows above it.
        query.flatMapLatest { q ->
            val deck = q.toDeckDefinition(DeckId.Custom(CustomDeckRepository.FILTER_PREFIX + BrowseQueryCodec.deckHash(q)), clock.instant(), clock.zone)
            swipeRepository.observeStats(deck).map<DeckStats, Pair<BrowseQuery, DeckStats?>> { q to it }.onStart { emit(q to null) }
        },
        swipeRepository.observeFolderDecks(),
        swipeRepository.observeMonthDecks(),
    ) { (q, stats), folders, months ->
        FilterDeckUiState(q, folders, months.mapNotNull { row -> runCatching { YearMonth.parse(row.month) }.getOrNull() }, stats)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FilterDeckUiState())

    private fun update(change: (BrowseQuery) -> BrowseQuery) {
        savedState[KEY_QUERY] = BrowseQueryCodec.encode(change(current()))
    }

    private fun current(): BrowseQuery = savedState.get<String>(KEY_QUERY)?.let(BrowseQueryCodec::decode) ?: BrowseQuery()

    fun changeFilter(change: (FilterSpec) -> FilterSpec) = update { it.copy(filter = change(it.filter)) }

    fun setOrder(order: DeckOrder) = update { it.copy(sort = order) }

    /** The same filter always gives the same deck, so it goes on where it was left. */
    fun start(onReady: (DeckId) -> Unit) {
        viewModelScope.launch { onReady(FilterDeckRows.existingDeck(current()) ?: customDecks.deckFor(current())) }
    }

    fun save(name: String, onSaved: (String) -> Unit) {
        if (name.isBlank()) return
        viewModelScope.launch { onSaved(customDecks.save(name, current()).name) }
    }

    private companion object {
        const val KEY_QUERY = "filter_deck_query"
    }
}

@Composable
fun FilterDeckSheet(
    onStart: (DeckId) -> Unit,
    onSaved: (String) -> Unit,
    onDismiss: () -> Unit,
    viewModel: FilterDeckViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var saving by rememberSaveable { mutableStateOf(false) }
    FilterDeckSheet(
        state = state,
        onChange = viewModel::changeFilter,
        onOrder = viewModel::setOrder,
        onStart = { viewModel.start(onStart) },
        onSave = { saving = true },
        onDismiss = onDismiss,
    )
    if (saving) {
        NameDialog(
            title = stringResource(R.string.browse_save_title),
            initial = "",
            onConfirm = { name ->
                saving = false
                viewModel.save(name, onSaved)
            },
            onDismiss = { saving = false },
        )
    }
}

/**
 * What to swipe, as one short list: a row per kind of filter with its value, each opening only its own choices, then the
 * order and how much is left to sort.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterDeckSheet(
    state: FilterDeckUiState,
    onChange: ((FilterSpec) -> FilterSpec) -> Unit,
    onOrder: (DeckOrder) -> Unit,
    onStart: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val spec = state.query.filter
    var editing by rememberSaveable { mutableStateOf<FilterDimension?>(null) }
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        SheetBackHandler(sheetState, onDismiss)
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.l), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.filter_deck_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                TextButton(onClick = { onChange { FilterSpec() } }, enabled = spec.activeCount > 0) { Text(stringResource(R.string.browse_clear_all)) }
            }
            // The rows scroll on small screens and with large text; the count and the buttons stay in view.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                FilterDeckRows.dimensions.forEach { dimension ->
                    val active = isActive(dimension, spec)
                    ValueRow(
                        title = stringResource(dimension.title),
                        value = if (active) chipLabel(dimension, spec, state.folders) else stringResource(R.string.filter_deck_any),
                        highlighted = active,
                        onClick = { editing = dimension },
                    )
                }
                OrderRow(state.query.sort, onOrder)
            }
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.m),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.End),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    state.stats?.let { stats ->
                        if (stats.undecidedCount == 0) {
                            stringResource(R.string.filter_deck_nothing)
                        } else {
                            stringResource(R.string.home_folder_details, formatItemCount(stats.undecidedCount), formatSize(stats.undecidedBytes))
                        }
                    }.orEmpty(),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                TextButton(onClick = onSave, enabled = spec.activeCount > 0) { Text(stringResource(R.string.action_save)) }
                Button(onClick = onStart, enabled = state.canStart) { Text(stringResource(R.string.home_start_action)) }
            }
        }
    }
    editing?.let { dimension ->
        FilterSheet(
            dimension = dimension,
            spec = spec,
            folders = state.folders,
            months = state.months,
            onChange = onChange,
            onReset = { onChange { it.cleared(dimension) } },
            onDismiss = { editing = null },
        )
    }
}

/** One line per choice, so that all of them fit on a phone without scrolling; a value that is set stands out. */
@Composable
private fun ValueRow(title: String, value: String, highlighted: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = Spacing.l, vertical = Spacing.s),
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            value,
            style = MaterialTheme.typography.labelLarge,
            color = if (highlighted) colors.primary else colors.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun OrderRow(order: DeckOrder, onOrder: (DeckOrder) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ValueRow(stringResource(R.string.filter_deck_order), stringResource(sortLabel(order)), highlighted = true, onClick = { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            BrowseSorts.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(stringResource(sortLabel(choice))) },
                    onClick = {
                        open = false
                        onOrder(choice)
                    },
                )
            }
        }
    }
}
