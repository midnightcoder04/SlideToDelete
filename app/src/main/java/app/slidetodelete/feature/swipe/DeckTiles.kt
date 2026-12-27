package app.slidetodelete.feature.swipe

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.data.browse.browsable
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.ui.components.art.ArtImage
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors
import coil3.compose.AsyncImage
import java.text.NumberFormat

/** What can be done with a deck on the Swipe tab: [open] on a tap, the others from the menu shown when it is held. */
class DeckActions(
    val isPinned: (DeckId) -> Boolean,
    val open: (DeckId) -> Unit,
    val pin: (DeckId, Boolean) -> Unit,
    val browse: (DeckId) -> Unit,
    val startOver: (DeckId) -> Unit,
)

/** A deck's card: a tap opens the deck, holding it shows its menu. */
@Composable
internal fun DeckCard(entry: DeckEntry, actions: DeckActions, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    Surface(modifier.clip(MaterialTheme.shapes.large), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Box(
            Modifier.combinedClickable(
                onLongClickLabel = stringResource(R.string.deck_menu),
                onLongClick = { menuOpen = true },
                onClick = { actions.open(entry.id) },
            ),
        ) {
            content()
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                val item = @Composable { text: Int, icon: Int, onClick: () -> Unit ->
                    DropdownMenuItem(
                        text = { Text(stringResource(text)) },
                        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onClick()
                        },
                    )
                }
                val pinned = actions.isPinned(entry.id)
                item(if (pinned) R.string.deck_unpin else R.string.deck_pin, R.drawable.ic_bookmark) { actions.pin(entry.id, !pinned) }
                if (entry.id.browsable) item(R.string.deck_view_in_browse, R.drawable.ic_browse) { actions.browse(entry.id) }
                item(R.string.deck_start_over, R.drawable.ic_undo) { actions.startOver(entry.id) }
            }
        }
    }
}

/** Decks side by side, all as tall as the tallest; a short last row keeps the tiles the same width. */
@Composable
internal fun DeckTileRow(decks: List<DeckEntry>, columns: Int, actions: DeckActions, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        decks.forEach { DeckTile(it, actions, Modifier.weight(1f).fillMaxHeight()) }
        repeat(columns - decks.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** A deck as a tile: its drawing (or cover photo) on top, then its name, size and progress. */
@Composable
private fun DeckTile(entry: DeckEntry, actions: DeckActions, modifier: Modifier = Modifier) {
    DeckCard(entry, actions, modifier) {
        Column(Modifier.fillMaxSize()) {
            val art = entry.id.art()
            Box(
                Modifier.fillMaxWidth().height(ART_HEIGHT).background(MaterialTheme.appColors.accent(art.tone).container),
                contentAlignment = Alignment.Center,
            ) {
                if (entry.coverUri != null) {
                    AsyncImage(
                        model = MediaThumbnail(entry.coverUri),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    ArtImage(art, Modifier.size(80.dp))
                }
            }
            Column(Modifier.fillMaxSize().padding(horizontal = Spacing.l, vertical = Spacing.m)) {
                Text(deckTitle(entry.id, entry.label), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                DeckFacts(entry, showDescription = entry.id !is DeckId.Category)
                // The progress of every tile in a row sits on the same line, whatever the length of its name.
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.height(Spacing.s))
                DeckProgress(entry)
            }
        }
    }
}

/** A folder: its cover photo beside its name, size and progress. */
@Composable
internal fun DeckRow(entry: DeckEntry, actions: DeckActions, modifier: Modifier = Modifier) {
    DeckCard(entry, actions, modifier.fillMaxWidth()) {
        Row(Modifier.padding(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.size(64.dp)) {
                if (entry.coverUri != null) {
                    AsyncImage(
                        model = MediaThumbnail(entry.coverUri),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    ArtImage(entry.id.art(), Modifier.padding(Spacing.s))
                }
            }
            Spacer(Modifier.width(Spacing.l))
            Column(Modifier.weight(1f)) {
                Text(deckTitle(entry.id, entry.label), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                DeckFacts(entry, showDescription = true)
                Spacer(Modifier.height(Spacing.s))
                DeckProgress(entry)
            }
        }
    }
}

@Composable
private fun DeckFacts(entry: DeckEntry, showDescription: Boolean) {
    val style = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val description = if (showDescription) entry.description ?: deckDescription(entry.id) else null
    if (description != null) Text(description, style = style, color = color)
    Text(stringResource(R.string.home_folder_details, formatItemCount(entry.itemCount), formatSize(entry.totalBytes)), style = style, color = color)
}

/** How much is left; a bar only once the deck was started, because an empty one looks like a full line; a tick at the end. */
@Composable
internal fun DeckProgress(entry: DeckEntry, color: Color = MaterialTheme.colorScheme.primary) {
    val format = NumberFormat.getIntegerInstance()
    val style = MaterialTheme.typography.labelMedium
    when {
        entry.finished -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(Spacing.xs))
            Text(stringResource(R.string.deck_all_sorted), style = style, color = color)
        }
        entry.sortedCount == 0 -> Text(
            pluralStringResource(R.plurals.deck_undecided, entry.undecidedCount, format.format(entry.undecidedCount)),
            style = style,
            color = color,
        )
        else -> Column {
            Text(
                stringResource(R.string.deck_sorted_of, format.format(entry.sortedCount), format.format(entry.itemCount)),
                style = style,
                color = color,
            )
            Spacer(Modifier.height(Spacing.xs))
            LinearProgressIndicator(
                progress = { entry.sortedCount.toFloat() / entry.itemCount },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = color,
                trackColor = color.copy(alpha = TRACK_ALPHA),
                strokeCap = StrokeCap.Round,
                gapSize = (-8).dp,
                drawStopIndicator = {},
            )
        }
    }
}

private val ART_HEIGHT = 104.dp
private const val TRACK_ALPHA = 0.2f
