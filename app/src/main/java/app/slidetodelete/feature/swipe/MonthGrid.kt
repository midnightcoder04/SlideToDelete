package app.slidetodelete.feature.swipe

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.ui.theme.OnPhoto
import app.slidetodelete.ui.theme.PhotoScrim
import app.slidetodelete.ui.theme.Spacing
import coil3.compose.AsyncImage
import java.text.NumberFormat

/** How many month tiles fit side by side: fewer at large text sizes, never fewer than two. */
internal fun monthColumns(availableDp: Float, fontScale: Float): Int =
    (availableDp / (MIN_TILE_DP * fontScale.coerceAtLeast(1f))).toInt().coerceIn(2, 8)

/** One row of the month checklist; empty places keep the tiles of a short last row the same size. */
@Composable
internal fun MonthRow(months: List<DeckEntry>, columns: Int, underYear: Boolean, onOpen: (DeckId) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        months.forEach { MonthTile(it, underYear, onClick = { onOpen(it.id) }, Modifier.weight(1f)) }
        repeat(columns - months.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** A month as a photo with its name, what is left, and a progress ring; a tick and a softer photo once it is finished. */
@Composable
private fun MonthTile(entry: DeckEntry, underYear: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val fullName = deckTitle(entry.id)
    val name = (entry.id as? DeckId.Month)?.takeIf { underYear }?.let { formatMonthName(it.month) } ?: fullName
    val left = if (entry.finished) {
        stringResource(R.string.deck_all_sorted)
    } else {
        pluralStringResource(R.plurals.deck_undecided, entry.undecidedCount, NumberFormat.getIntegerInstance().format(entry.undecidedCount))
    }
    val spoken = stringResource(R.string.deck_month_description, fullName, left)
    Card(onClick = onClick, modifier = modifier.semantics { contentDescription = spoken }, shape = MaterialTheme.shapes.large) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(PhotoScrim).clearAndSetSemantics {}) {
            if (entry.coverUri != null) {
                AsyncImage(
                    model = MediaThumbnail(entry.coverUri),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(if (entry.finished) FINISHED_ALPHA else 1f),
                )
            }
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(
                        // Dark enough behind the name too, so it stays readable on a white photo.
                        Brush.verticalGradient(0f to Color.Transparent, 0.35f to PhotoScrim.copy(alpha = 0.6f), 1f to PhotoScrim.copy(alpha = 0.8f)),
                    )
                    .padding(start = Spacing.s, end = Spacing.s, top = Spacing.xl, bottom = Spacing.s),
            ) {
                Text(name, style = MaterialTheme.typography.titleSmall, color = OnPhoto, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(left, style = MaterialTheme.typography.labelSmall, color = OnPhoto, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(Spacing.s)
                    .size(28.dp)
                    .background(if (entry.finished) MaterialTheme.colorScheme.primary else PhotoScrim.copy(alpha = 0.5f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (entry.finished) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    CircularProgressIndicator(
                        progress = { 1f - entry.undecidedCount.toFloat() / entry.itemCount.coerceAtLeast(1) },
                        modifier = Modifier.size(20.dp),
                        color = OnPhoto,
                        trackColor = OnPhoto.copy(alpha = 0.3f),
                        strokeWidth = 3.dp,
                        gapSize = 0.dp,
                    )
                }
            }
        }
    }
}

private const val MIN_TILE_DP = 104f
private const val FINISHED_ALPHA = 0.45f
