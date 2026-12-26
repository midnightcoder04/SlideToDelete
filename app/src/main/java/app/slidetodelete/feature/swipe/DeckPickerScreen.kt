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
import java.text.NumberFormat

@Composable
fun DeckPickerRoute(
    onOpenDeck: (DeckId) -> Unit,
    viewModel: DeckPickerViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lastDeck by viewModel.lastDeck.collectAsStateWithLifecycle()
    DeckPickerScreen(state, onOpenDeck, lastDeck)
}

/** The Swipe tab: pick what to swipe through. Staged items are reached through the app-wide Review pill. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckPickerScreen(
    state: DeckPickerUiState,
    onOpenDeck: (DeckId) -> Unit,
    lastDeck: DeckEntry? = null,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val listState = rememberLazyListState()
    ScrollToTopEffect(scrollBehavior) { listState.glideToTop() }
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = AppInsets.content,
        topBar = { AppTopBar(stringResource(R.string.deck_picker_title), large = true, scrollBehavior = scrollBehavior) },
    ) { padding ->
        PhaseContent(
            phase = if (state.loading) ContentPhase.LOADING else ContentPhase.CONTENT,
            modifier = Modifier.fillMaxSize(),
            loading = { LoadingState(Modifier.padding(padding)) },
        ) {
            LazyColumn(
                state = listState,
                contentPadding = listPadding(padding),
                verticalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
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
                item(key = "builtins-header") { SectionHeader(stringResource(R.string.deck_section_quick)) }
                items(state.builtIns, key = { it.id.key }) { entry ->
                    DeckRow(entry, deckTitle(entry.id), deckDescription(entry.id), onClick = { onOpenDeck(entry.id) }, Modifier.animateItem())
                }
                if (state.categories.isNotEmpty()) {
                    item(key = "categories-header") { SectionHeader(stringResource(R.string.deck_section_categories)) }
                    items(state.categories, key = { it.id.key }) { entry ->
                        DeckRow(entry, deckTitle(entry.id), deckDescription(entry.id), onClick = { onOpenDeck(entry.id) }, Modifier.animateItem())
                    }
                }
                if (state.saved.isNotEmpty()) {
                    item(key = "saved-header") { SectionHeader(stringResource(R.string.deck_section_saved)) }
                    items(state.saved, key = { it.id.key }) { entry ->
                        DeckRow(entry, deckTitle(entry.id, entry.label), entry.description, onClick = { onOpenDeck(entry.id) }, Modifier.animateItem())
                    }
                }
                if (state.folders.isNotEmpty()) {
                    item(key = "folders-header") { SectionHeader(stringResource(R.string.deck_section_folders)) }
                    items(state.folders, key = { it.id.key }) { entry ->
                        DeckRow(entry, deckTitle(entry.id, entry.label), null, onClick = { onOpenDeck(entry.id) }, Modifier.animateItem())
                    }
                }
                if (state.months.isNotEmpty()) {
                    item(key = "months-header") { SectionHeader(stringResource(R.string.deck_section_months)) }
                    items(state.months, key = { it.id.key }) { entry ->
                        DeckRow(entry, deckTitle(entry.id), null, onClick = { onOpenDeck(entry.id) }, Modifier.animateItem())
                    }
                }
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
