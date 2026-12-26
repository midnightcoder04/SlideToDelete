package app.slidetodelete.feature.swipe

import app.slidetodelete.navigation.glideToTop
import app.slidetodelete.navigation.ScrollToTopEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.ContentPhase
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.ui.components.PhaseContent
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.theme.Spacing
import coil3.compose.AsyncImage
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.slidetodelete.data.swipe.DeckListOptions
import app.slidetodelete.data.swipe.DeckSort
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.CenteredMessage
import app.slidetodelete.ui.components.TopBarAction
import java.text.NumberFormat

@Composable
fun DeckPickerRoute(
    onOpenDeck: (DeckId) -> Unit,
    viewModel: DeckPickerViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lastDeck by viewModel.lastDeck.collectAsStateWithLifecycle()
    val options by viewModel.options.collectAsStateWithLifecycle()
    DeckPickerScreen(
        state = state,
        onOpenDeck = onOpenDeck,
        lastDeck = lastDeck,
        options = options,
        onSort = viewModel::setSort,
        onHideFinished = viewModel::setHideFinished,
        onStartRound = { size -> viewModel.startRound(size) { onOpenDeck(DeckId.Round) } },
    )
}

/** The Swipe tab: pick what to swipe through. Staged items are reached through the app-wide Review pill. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckPickerScreen(
    state: DeckPickerUiState,
    onOpenDeck: (DeckId) -> Unit,
    lastDeck: DeckEntry? = null,
    /** Null until read. */
    options: DeckListOptions? = DeckListOptions(),
    onSort: (DeckSort) -> Unit = {},
    onHideFinished: (Boolean) -> Unit = {},
    onStartRound: (Int) -> Unit = {},
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val listState = rememberLazyListState()
    ScrollToTopEffect(scrollBehavior) { listState.glideToTop() }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    // Another set of decks starts at the top; by itself the list would follow the item it showed first.
    val search = { text: String, open: Boolean ->
        searching = open
        query = text
        listState.requestScrollToItem(0)
    }
    val closeSearch = { search("", false) }
    BackHandler(enabled = searching) { closeSearch() }
    val resources = LocalResources.current
    val shown = options ?: DeckListOptions()
    val decks = remember(state, shown, query, resources) {
        DeckArranger.arrange(state, query, shown) { deckTitle(resources, it.id, it.label) }
    }
    val menuActions: @Composable RowScope.() -> Unit = {
        TopBarAction(
            if (searching) R.drawable.ic_close else R.drawable.ic_search,
            stringResource(if (searching) R.string.browse_search_close else R.string.deck_search),
            { if (searching) closeSearch() else search("", true) },
        )
        SortMenu(shown, onSort, onHideFinished)
    }
    Scaffold(
        // The search bar does not collapse, so it must not take part in the scroll.
        modifier = if (searching) Modifier else Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = AppInsets.content,
        topBar = {
            if (searching) {
                SearchBar(query, { search(it, true) }, menuActions)
            } else {
                AppTopBar(stringResource(R.string.deck_picker_title), large = true, scrollBehavior = scrollBehavior, actions = menuActions)
            }
        },
    ) { padding ->
        PhaseContent(
            phase = if (state.loading || options == null) ContentPhase.LOADING else ContentPhase.CONTENT,
            modifier = Modifier.fillMaxSize(),
            loading = { LoadingState(Modifier.padding(padding)) },
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val contentPadding = listPadding(padding)
                val direction = LocalLayoutDirection.current
                val listWidth = maxWidth - contentPadding.calculateStartPadding(direction) - contentPadding.calculateEndPadding(direction)
                val columns = monthColumns(listWidth.value, LocalDensity.current.fontScale)
                LazyColumn(
                    state = listState,
                    contentPadding = contentPadding,
                    verticalArrangement = Arrangement.spacedBy(Spacing.s),
                ) {
                    if (!searching) {
                        item(key = "intro") {
                            Text(
                                stringResource(R.string.deck_picker_intro),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = Spacing.s),
                            )
                        }
                        // Always composed: an item added above the first one later would sit out of view until scrolled to.
                        item(key = "continue") {
                            AnimatedVisibility(lastDeck != null) { lastDeck?.let { ContinueCard(it, onClick = { onOpenDeck(it.id) }) } }
                        }
                        if (state.canStartRound) {
                            item(key = "round") {
                                val surprise = remember(state) { SurpriseDeck.pick(state) }
                                QuickRoundCard(
                                    onStart = onStartRound,
                                    onSurprise = surprise?.let { { onOpenDeck(it.id) } },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }
                    decks.onThisDay?.let { entry ->
                        item(key = entry.id.key) { OnThisDayCard(entry, onClick = { onOpenDeck(entry.id) }, Modifier.animateItem()) }
                    }
                    if (decks.isEmpty) {
                        item(key = "nothing") {
                            CenteredMessage(
                                if (query.isBlank()) stringResource(R.string.deck_all_hidden) else stringResource(R.string.deck_search_nothing, query.trim()),
                            )
                        }
                    }
                    deckSection("builtins", R.string.deck_section_quick, decks.builtIns, onOpenDeck)
                    deckSection("categories", R.string.deck_section_categories, decks.categories, onOpenDeck)
                    deckSection("saved", R.string.deck_section_saved, decks.saved, onOpenDeck)
                    deckSection("folders", R.string.deck_section_folders, decks.folders, onOpenDeck)
                    if (decks.months.isNotEmpty()) {
                        item(key = "months-header") {
                            SectionHeader(
                                stringResource(R.string.deck_section_months),
                                supporting = monthsDone(decks.monthsDone, decks.monthsTotal),
                            )
                        }
                        decks.months.forEach { group ->
                            if (group.year != null) {
                                item(key = "year-${group.year}") { YearHeader(group.year, group.done, group.total) }
                            }
                            items(group.months.chunked(columns), key = { "row-${it.first().id.key}" }) { row ->
                                MonthRow(row, columns, underYear = group.year != null, onOpenDeck, Modifier.animateItem())
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.deckSection(key: String, title: Int, decks: List<DeckEntry>, onOpenDeck: (DeckId) -> Unit) {
    if (decks.isEmpty()) return
    item(key = "$key-header") { SectionHeader(stringResource(title)) }
    items(decks, key = { it.id.key }) { entry ->
        DeckRow(
            entry,
            deckTitle(entry.id, entry.label),
            entry.description ?: deckDescription(entry.id),
            onClick = { onOpenDeck(entry.id) },
            Modifier.animateItem(),
        )
    }
}

@Composable
private fun monthsDone(done: Int, total: Int): String {
    val format = NumberFormat.getIntegerInstance()
    return pluralStringResource(R.plurals.deck_months_done, total, format.format(done), format.format(total))
}

@Composable
private fun YearHeader(year: Int, done: Int, total: Int) {
    Row(Modifier.fillMaxWidth().padding(top = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
        Text(
            // A year, not a quantity: no thousands separator.
            "%d".format(year),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        Spacer(Modifier.width(Spacing.s))
        Text(monthsDone(done, total), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, actions: @Composable RowScope.() -> Unit) {
    TopAppBar(
        title = {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            TextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text(stringResource(R.string.deck_search)) },
                singleLine = true,
                colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        actions = actions,
    )
}

@Composable
private fun SortMenu(options: DeckListOptions, onSort: (DeckSort) -> Unit, onHideFinished: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TopBarAction(R.drawable.ic_sort, stringResource(R.string.deck_sort), { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DeckSort.entries.forEach { sort ->
                DropdownMenuItem(
                    text = { Text(stringResource(sort.label)) },
                    leadingIcon = { MenuCheck(sort == options.sort) },
                    onClick = {
                        open = false
                        onSort(sort)
                    },
                    modifier = Modifier.semantics { selected = sort == options.sort },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.deck_hide_finished)) },
                leadingIcon = { MenuCheck(options.hideFinished) },
                onClick = {
                    open = false
                    onHideFinished(!options.hideFinished)
                },
                modifier = Modifier.semantics { selected = options.hideFinished },
            )
        }
    }
}

/** A tick for the chosen entry; the same empty space otherwise, so the labels line up. */
@Composable
private fun MenuCheck(checked: Boolean) {
    if (checked) Icon(painterResource(R.drawable.ic_check), contentDescription = null) else Spacer(Modifier.size(24.dp))
}

@get:StringRes
private val DeckSort.label: Int
    get() = when (this) {
        DeckSort.DEFAULT -> R.string.deck_sort_default
        DeckSort.DATE -> R.string.deck_sort_date
        DeckSort.NAME -> R.string.deck_sort_name
        DeckSort.SIZE -> R.string.deck_sort_size
        DeckSort.LEFT -> R.string.deck_sort_left
    }

/** Short sessions: a round of a few random items, or any unfinished deck. */
@Composable
private fun QuickRoundCard(onStart: (Int) -> Unit, onSurprise: (() -> Unit)?, modifier: Modifier = Modifier) {
    AppCard(modifier, containerColor = MaterialTheme.colorScheme.secondaryContainer, contentPadding = PaddingValues(Spacing.l)) {
        Text(
            stringResource(R.string.deck_round),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(R.string.deck_round_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Spacer(Modifier.height(Spacing.s))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            DeckId.Round.SIZES.forEach { size ->
                val number = NumberFormat.getIntegerInstance().format(size)
                val spoken = pluralStringResource(R.plurals.deck_round_start, size, number)
                Button(onClick = { onStart(size) }, modifier = Modifier.semantics { contentDescription = spoken }) {
                    Text(number, modifier = Modifier.clearAndSetSemantics {})
                }
            }
            if (onSurprise != null) {
                TextButton(onClick = onSurprise) { Text(stringResource(R.string.deck_surprise)) }
            }
        }
    }
}

/** Back into the deck swiped last, with how much of it is left. */
@Composable
private fun ContinueCard(entry: DeckEntry, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) {
        Row(Modifier.padding(Spacing.l), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_swipe), contentDescription = null)
            Spacer(Modifier.width(Spacing.l))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.deck_continue), style = MaterialTheme.typography.labelLarge)
                Text(deckTitle(entry.id, entry.label), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    pluralStringResource(
                        R.plurals.swipe_remaining,
                        entry.undecidedCount,
                        NumberFormat.getIntegerInstance().format(entry.undecidedCount),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
        }
    }
}

/** One deck: cover, title, what it is, size, and how much of it is still to sort (bar plus count). */
@Composable
private fun DeckRow(entry: DeckEntry, title: String, description: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.size(64.dp),
            ) {
                if (entry.coverUri != null) {
                    AsyncImage(
                        model = entry.coverUri.let(::MediaThumbnail),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        painterResource(R.drawable.ic_swipe),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(Spacing.l),
                    )
                }
            }
            Spacer(Modifier.width(Spacing.l))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (description != null) {
                    Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    stringResource(R.string.home_folder_details, formatItemCount(entry.itemCount), formatSize(entry.totalBytes)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Spacing.s))
                val sorted = if (entry.itemCount == 0) 1f else 1f - entry.undecidedCount.toFloat() / entry.itemCount
                LinearProgressIndicator(
                    progress = { sorted.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    strokeCap = StrokeCap.Round,
                )
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    if (entry.undecidedCount == 0) {
                        stringResource(R.string.deck_all_sorted)
                    } else {
                        pluralStringResource(
                            R.plurals.deck_undecided,
                            entry.undecidedCount,
                            NumberFormat.getIntegerInstance().format(entry.undecidedCount),
                        )
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
