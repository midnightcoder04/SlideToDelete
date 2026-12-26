package app.slidetodelete.feature.tools

import app.slidetodelete.navigation.glideToTop
import app.slidetodelete.navigation.ScrollToTopEffect
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.components.IconBadge
import app.slidetodelete.ui.components.NavigationRow
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.theme.SlideToDeleteTheme
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors

@Composable
fun ToolsRoute(onNavigate: (AppRoute) -> Unit) {
    ToolsScreen(tools = Tool.entries, links = ToolLink.entries, onNavigate = onNavigate)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsScreen(tools: List<Tool>, links: List<ToolLink>, onNavigate: (AppRoute) -> Unit) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val gridState = rememberLazyGridState()
    ScrollToTopEffect(scrollBehavior) { gridState.glideToTop() }
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = AppInsets.content,
        topBar = { AppTopBar(stringResource(R.string.nav_tools), large = true, scrollBehavior = scrollBehavior) },
    ) { padding ->
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = 160.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = listPadding(padding),
            horizontalArrangement = Arrangement.spacedBy(Spacing.cardGap),
            verticalArrangement = Arrangement.spacedBy(Spacing.cardGap),
        ) {
            item(key = "intro", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    stringResource(R.string.tools_intro),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(tools, key = { it.name }) { tool ->
                ToolTile(tool, onClick = { onNavigate(tool.route) }, modifier = Modifier.animateItem())
            }
            item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                SectionHeader(stringResource(R.string.tools_more))
            }
            items(links, key = { it.name }, span = { GridItemSpan(maxLineSpan) }) { link ->
                NavigationRow(
                    title = stringResource(link.title),
                    body = stringResource(link.body),
                    icon = link.icon,
                    onClick = { onNavigate(link.route) },
                )
            }
        }
    }
}

@Composable
private fun ToolTile(tool: Tool, onClick: () -> Unit, modifier: Modifier = Modifier) {
    // Neutral tile, coloured badge: one fixed accent per tool, the same with or without dynamic colour.
    val accent = MaterialTheme.appColors.accent(tool.tone)
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 168.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(Spacing.l)) {
            IconBadge(painterResource(tool.icon), size = 48.dp, containerColor = accent.container, contentColor = accent.onContainer)
            Spacer(Modifier.height(Spacing.l))
            Text(stringResource(tool.title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(Spacing.xs))
            Text(
                stringResource(tool.body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun ToolsPreview() {
    SlideToDeleteTheme(dynamicColor = false) {
        ToolsScreen(Tool.entries, ToolLink.entries, onNavigate = {})
    }
}
