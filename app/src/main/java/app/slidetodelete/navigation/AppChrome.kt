package app.slidetodelete.navigation

import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.toRoute
import app.slidetodelete.R
import app.slidetodelete.data.db.StagedTotal
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing

/**
 * Shared state of the navigation chrome. [hideRequests] lets a top-level screen hide the bar for a while (Browse
 * while selecting); [startPadding]/[bottomPadding] are the measured size of the bar or rail plus the pill, which
 * top-level screens are inset by.
 */
@Stable
class ChromeState {
    var hideRequests by mutableIntStateOf(0)
    var startPadding by mutableStateOf(0.dp)
    var bottomPadding by mutableStateOf(0.dp)

    val hidden: Boolean get() = hideRequests > 0

    private val _scrollToTop = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The tab that is already open was tapped again. */
    val scrollToTop: SharedFlow<Unit> = _scrollToTop

    fun requestScrollToTop() {
        _scrollToTop.tryEmit(Unit)
    }
}

val LocalChromeState = staticCompositionLocalOf { ChromeState() }

/**
 * Runs [scroll] when the open tab is tapped again, and expands the large title of [scrollBehavior]. For the root screen
 * of each tab.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScrollToTopEffect(scrollBehavior: TopAppBarScrollBehavior? = null, scroll: suspend () -> Unit) {
    val chrome = LocalChromeState.current
    val latest by rememberUpdatedState(scroll)
    LaunchedEffect(chrome, scrollBehavior) {
        // Latest: a finger on the list stops the scrolling, and a further tap starts it again.
        chrome.scrollToTop.collectLatest {
            latest()
            scrollBehavior?.state?.let {
                it.heightOffset = 0f
                it.contentOffset = 0f
            }
        }
    }
}

/** Scrolls smoothly to the top, skipping most of the way when it is long. */
suspend fun LazyListState.glideToTop() {
    if (firstVisibleItemIndex > GLIDE_ITEMS) scrollToItem(GLIDE_ITEMS)
    animateScrollToItem(0)
}

suspend fun LazyGridState.glideToTop() {
    if (firstVisibleItemIndex > GLIDE_ITEMS) scrollToItem(GLIDE_ITEMS)
    animateScrollToItem(0)
}

private const val GLIDE_ITEMS = 30

/** While [hidden] is true (and this is composed) the bottom bar or rail and the pill are hidden. */
@Composable
fun HideNavigationChrome(hidden: Boolean) {
    val chrome = LocalChromeState.current
    DisposableEffect(chrome, hidden) {
        if (hidden) chrome.hideRequests++
        onDispose { if (hidden) chrome.hideRequests-- }
    }
}

/** The tab whose root this entry is, or null for any pushed screen. */
fun NavBackStackEntry.topLevelTab(): TopLevelTab? {
    val d = destination
    return when {
        d.hasRoute<AppRoute.Home>() -> TopLevelTab.HOME
        d.hasRoute<AppRoute.Swipe>() -> TopLevelTab.SWIPE
        d.hasRoute<AppRoute.Tools>() -> TopLevelTab.TOOLS
        d.hasRoute<AppRoute.Browse>() -> TopLevelTab.of(toRoute<AppRoute.Browse>())
        else -> null
    }
}

/** True for the destinations of the four tabs, ignoring arguments (used to pick the tab-switch transition). */
fun NavDestination.isTabDestination(): Boolean =
    hasRoute<AppRoute.Home>() || hasRoute<AppRoute.Swipe>() || hasRoute<AppRoute.Browse>() || hasRoute<AppRoute.Tools>()

/**
 * Standard tab navigation: one copy of each tab, each tab's back stack saved when leaving it and restored when
 * coming back. Home is the root of the whole stack (onboarding is popped when it ends).
 */
fun NavController.navigateToTab(tab: TopLevelTab) {
    navigate(tab.route) {
        popUpTo<AppRoute.Home> { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Root layout: the nav host plus, on top-level screens, the bottom bar (portrait phones) or side rail (landscape
 * and wide windows) and the "Review N items" pill. The bar is drawn over the content and slides away on pushed
 * screens, so screens never re-layout while it animates; top-level screens are inset by its measured size
 * through [TopLevelContent].
 */
@Composable
fun AppNavigationFrame(
    navController: NavHostController,
    staged: StagedTotal,
    onReview: () -> Unit,
    content: @Composable () -> Unit,
) {
    val chrome = remember { ChromeState() }
    val entry by navController.currentBackStackEntryAsState()
    val current = entry?.topLevelTab()
    val visible = current != null && !chrome.hidden
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val select: (TopLevelTab) -> Unit = { tab ->
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        if (tab != current) navController.navigateToTab(tab) else chrome.requestScrollToTop()
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val layout = NavLayout.forWindow(maxWidth.value, maxHeight.value)
        CompositionLocalProvider(LocalChromeState provides chrome) { content() }

        val showPill = visible && staged.itemCount > 0
        if (layout == NavLayout.BAR) {
            LaunchedEffect(Unit) { chrome.startPadding = 0.dp }
            AnimatedVisibility(
                visible = visible,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(tween(250)) { it },
                exit = slideOutVertically(tween(200)) { it },
            ) {
                Column(
                    Modifier.onSizeChanged { if (visible) chrome.bottomPadding = with(density) { it.height.toDp() } },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PillSlot(showPill, staged, onReview)
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        TopLevelTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = tab == current,
                                onClick = { select(tab) },
                                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                                label = { Text(stringResource(tab.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                }
            }
        } else {
            AnimatedVisibility(
                visible = visible,
                modifier = Modifier.align(Alignment.CenterStart).fillMaxHeight(),
                enter = slideInHorizontally(tween(250)) { -it },
                exit = slideOutHorizontally(tween(200)) { -it },
            ) {
                NavigationRail(
                    modifier = Modifier.onSizeChanged { if (visible) chrome.startPadding = with(density) { it.width.toDp() } },
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
                ) {
                    Spacer(Modifier.weight(1f))
                    TopLevelTab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = tab == current,
                            onClick = { select(tab) },
                            icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                            label = { Text(stringResource(tab.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
            AnimatedVisibility(
                visible = visible,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = chrome.startPadding),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Box(
                    Modifier
                        .navigationBarsPadding()
                        .onSizeChanged { if (visible) chrome.bottomPadding = with(density) { it.height.toDp() } },
                ) {
                    PillSlot(showPill, staged, onReview)
                }
            }
        }
    }
}

@Composable
private fun PillSlot(show: Boolean, staged: StagedTotal, onReview: () -> Unit) {
    // Fade and scale only (no size animation) so the screens above re-layout once, not every frame.
    AnimatedVisibility(
        visible = show,
        enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.9f),
        exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.9f),
    ) {
        ReviewPill(staged, onReview, Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s))
    }
}

/** "Review 12 items · 1.2 GB": the way to the commit screen from every top-level screen. */
@Composable
fun ReviewPill(staged: StagedTotal, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.widthIn(max = 480.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shadowElevation = 4.dp,
    ) {
        Row(
            Modifier.padding(start = Spacing.l, end = Spacing.m, top = Spacing.m, bottom = Spacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_delete), contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(Spacing.m))
            Text(
                stringResource(R.string.nav_review_pill, formatItemCount(staged.itemCount), formatSize(staged.totalBytes)),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Start,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(Spacing.s))
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * Wraps a top-level screen so its content stops above the bar (or beside the rail) and the pill. The insets the
 * chrome covers are marked consumed, so the screen's own Scaffold does not pad for the navigation bar twice.
 */
@Composable
fun TopLevelContent(content: @Composable () -> Unit) {
    val chrome = LocalChromeState.current
    val padding = if (chrome.hidden) PaddingValues(0.dp) else PaddingValues(start = chrome.startPadding, bottom = chrome.bottomPadding)
    Box(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .consumeWindowInsets(padding),
    ) { content() }
}
