package app.slidetodelete.feature.swipe

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.data.move.AlbumTarget
import app.slidetodelete.data.swipe.SwipeActionMap

/**
 * One row per direction that does something, as configured in Settings. Shared by the introduction and the swipe
 * screen's first-time hint.
 */
@Composable
fun SwipeHintRows(actions: SwipeActionMap, modifier: Modifier = Modifier, album: AlbumTarget? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.assigned.forEach { (direction, action) ->
            HintRow(
                rotation = direction.arrowRotation,
                color = action.color,
                text = stringResource(R.string.swipe_hint_row, stringResource(direction.label), actionHint(action, album)),
            )
        }
    }
}

@Composable
private fun HintRow(rotation: Float, color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = CircleShape, color = color, modifier = Modifier.size(32.dp)) {
            Box(contentAlignment = Alignment.Center) {
                // ic_arrow_upward rotated: -90 points left, 90 points right.
                Icon(
                    painterResource(R.drawable.ic_arrow_upward),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp).rotate(rotation),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false))
    }
}

/** First-time coach mark over the card stack. Dismissed once, for good. */
@Composable
fun SwipeGestureHint(actions: SwipeActionMap, onDismiss: () -> Unit, modifier: Modifier = Modifier, album: AlbumTarget? = null) {
    Card(
        modifier = modifier.fillMaxWidth().padding(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
    ) {
        // Scrolls at large font sizes or in landscape, where it may be taller than the card area.
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(stringResource(R.string.swipe_hint_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            SwipeHintRows(actions, album = album)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.swipe_hint_note) + " " + stringResource(R.string.swipe_hint_settings),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.swipe_hint_got_it)) }
        }
    }
}
