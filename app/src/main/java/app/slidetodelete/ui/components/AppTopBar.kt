package app.slidetodelete.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import app.slidetodelete.ui.theme.Spacing
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import app.slidetodelete.R

/**
 * The one top app bar of the app.
 *
 * - [large] true: the same bar with a bigger title (top-level screens). Pass a `TopAppBarDefaults.pinnedScrollBehavior()`
 *   and connect its nested scroll to the screen, so the bar is tinted once content scrolls under it.
 * - [large] false: a small bar; with [onBack] it shows the back arrow (every pushed screen).
 *
 * The title is one line with an ellipsis. A small bar can carry a one-line [subtitle] (e.g. progress); the bar then
 * grows with the font size so neither line is clipped.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    large: Boolean = false,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val nav: @Composable () -> Unit = navigationIcon ?: {
        if (onBack != null) BackButton(onBack)
    }
    val colors = TopAppBarDefaults.topAppBarColors(
        containerColor = MaterialTheme.colorScheme.surface,
        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    )
    if (large) {
        val titleStyle = MaterialTheme.typography.headlineSmall
        TopAppBar(
            title = {
                Text(title, style = titleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            },
            modifier = modifier,
            navigationIcon = nav,
            actions = actions,
            expandedHeight = twoLineBarHeight(titleStyle, titleStyle, 0),
            colors = colors,
            scrollBehavior = scrollBehavior,
        )
    } else if (subtitle != null) {
        val titleStyle = MaterialTheme.typography.titleLarge
        val subtitleStyle = MaterialTheme.typography.bodyMedium
        // At large font sizes one line cannot hold a progress subtitle, so it may wrap to a second line.
        val subtitleLines = if (LocalDensity.current.fontScale > LARGE_FONT_SCALE) 2 else 1
        TopAppBar(
            title = {
                Text(title, style = titleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            },
            subtitle = { Text(subtitle, style = subtitleStyle, maxLines = subtitleLines, overflow = TextOverflow.Ellipsis) },
            modifier = modifier,
            navigationIcon = nav,
            actions = actions,
            expandedHeight = twoLineBarHeight(titleStyle, subtitleStyle, subtitleLines),
            colors = colors,
            scrollBehavior = scrollBehavior,
        )
    } else {
        TopAppBar(
            title = {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            },
            modifier = modifier,
            navigationIcon = nav,
            actions = actions,
            colors = colors,
            scrollBehavior = scrollBehavior,
        )
    }
}

/** At least the standard bar height, more when a title line plus a subtitle line need it (large font sizes). */
@Composable
private fun twoLineBarHeight(titleStyle: TextStyle, subtitleStyle: TextStyle, subtitleLines: Int): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val lines = remember(titleStyle, subtitleStyle, density, subtitleLines) {
        measurer.measure("Ag", titleStyle, maxLines = 1).size.height +
            measurer.measure("Ag", subtitleStyle, maxLines = 1).size.height * subtitleLines
    }
    return maxOf(TopAppBarDefaults.TopAppBarExpandedHeight, with(density) { lines.toDp() } + Spacing.l)
}

/** Above this font scale a top bar subtitle may use two lines. */
private const val LARGE_FONT_SCALE = 1.3f

@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
    }
}

/** An icon action of a top bar with a content description (and so a long-press tooltip label for TalkBack). */
@Composable
fun TopBarAction(icon: Int, label: String, onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(icon), contentDescription = label)
    }
}
