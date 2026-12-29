package app.slidetodelete.feature.home

import app.slidetodelete.ui.components.BackButton
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.feature.settings.SwipeActionsViewModel
import app.slidetodelete.feature.settings.SwipePad
import app.slidetodelete.data.swipe.SwipeDirection
import app.slidetodelete.feature.swipe.SwipeHintRows
import app.slidetodelete.feature.swipe.color
import app.slidetodelete.feature.swipe.buttonLabel
import app.slidetodelete.ui.theme.SlideToDeleteTheme
import app.slidetodelete.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** [icon] is null for the two pages that draw something of their own. */
private data class IntroPage(@param:StringRes val title: Int, @param:StringRes val body: Int, @param:DrawableRes val icon: Int? = null)

/** Where the user can set the directions. */
private val CHOICE_PAGE = IntroPage(R.string.intro_choose_title, R.string.intro_choose_body)

private val PAGES = listOf(
    IntroPage(R.string.intro_swipe_title, R.string.intro_swipe_body),
    CHOICE_PAGE,
    IntroPage(R.string.intro_staging_title, R.string.intro_staging_body, R.drawable.ic_check_circle),
    IntroPage(R.string.intro_trash_title, R.string.intro_trash_body, R.drawable.ic_delete),
    IntroPage(R.string.intro_private_title, R.string.intro_private_body, R.drawable.ic_info),
)

/**
 * The first-run introduction: gestures (with an animated demo card), choosing what each direction does, staging, the trash safety net and on-device
 * processing. Skippable at any page; [onDone] runs on skip and on the last page. [actions] are the directions as stored;
 * the second page changes them with [onAssign] and [onReset].
 */
@Composable
fun IntroPager(
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    doneLabel: Int = R.string.intro_continue,
    actions: SwipeActionMap = SwipeActionMap.DEFAULT,
    onAssign: (SwipeDirection, SwipeAction?) -> Unit = { _, _ -> },
    onReset: () -> Unit = {},
    startAtEnd: Boolean = false,
) {
    val pager = rememberPagerState(initialPage = if (startAtEnd) PAGES.lastIndex else 0) { PAGES.size }
    val scope = rememberCoroutineScope()
    val previous: () -> Unit = { scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) } }
    BackHandler(enabled = pager.currentPage > 0, onBack = previous)
    val last = pager.currentPage == PAGES.lastIndex
    Column(modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (pager.currentPage > 0) BackButton(previous)
            Spacer(Modifier.weight(1f))
            if (!last) TextButton(onClick = onDone) { Text(stringResource(R.string.intro_skip)) }
        }
        HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { index ->
            val page = PAGES[index]
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.xl, vertical = Spacing.l),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (page === CHOICE_PAGE) {
                    SwipePad(actions, onAssign, Modifier.widthIn(max = 420.dp))
                } else if (page.icon == null) {
                    SwipeDemoCard(actions, animate = pager.currentPage == index)
                    Spacer(Modifier.height(16.dp))
                    SwipeHintRows(actions)
                } else {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(96.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painterResource(page.icon),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(48.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(Spacing.xl))
                Text(
                    stringResource(page.title),
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(Spacing.m))
                Text(
                    stringResource(page.body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (page === CHOICE_PAGE) {
                    // Keeps its place, so nothing moves after the first choice.
                    TextButton(onClick = onReset, enabled = !actions.isDefault) { Text(stringResource(R.string.intro_choose_reset)) }
                }
            }
        }
        val position = stringResource(R.string.intro_page_position, pager.currentPage + 1, PAGES.size)
        Row(
            Modifier.fillMaxWidth().padding(16.dp).semantics { contentDescription = position },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(PAGES.size) { i ->
                    Box(
                        Modifier
                            .size(if (i == pager.currentPage) 10.dp else 8.dp)
                            .clip(CircleShape)
                            .background(
                                if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                    )
                }
            }
            Button(onClick = { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }) {
                Text(
                    stringResource(
                        when {
                            last -> doneLabel
                            PAGES[pager.currentPage] === CHOICE_PAGE -> R.string.intro_choose_done
                            else -> R.string.intro_next
                        },
                    ),
                )
            }
        }
    }
}

/** [IntroPager] with the directions as configured in Settings. */
@Composable
fun IntroRoute(onDone: () -> Unit, doneLabel: Int = R.string.intro_continue, startAtEnd: Boolean = false, viewModel: SwipeActionsViewModel = hiltViewModel()) {
    val actions by viewModel.actions.collectAsStateWithLifecycle()
    IntroPager(onDone = onDone, doneLabel = doneLabel, actions = actions, onAssign = viewModel::assign, onReset = viewModel::resetDirections, startAtEnd = startAtEnd)
}

/** A small card that demonstrates the configured gestures in a loop, one direction after the other. */
@Composable
private fun SwipeDemoCard(actions: SwipeActionMap, animate: Boolean) {
    val x = remember { Animatable(0f) }
    val y = remember { Animatable(0f) }
    var label by remember { mutableStateOf<Pair<Int, Color>?>(null) }
    val travel = with(LocalDensity.current) { 90.dp.toPx() }
    LaunchedEffect(animate, actions) {
        if (!animate) {
            x.snapTo(0f)
            y.snapTo(0f)
            label = null
            return@LaunchedEffect
        }
        val steps = actions.assigned.map { (direction, action) ->
            val (dx, dy) = when (direction) {
                SwipeDirection.LEFT -> -travel to 0f
                SwipeDirection.RIGHT -> travel to 0f
                SwipeDirection.UP -> 0f to -travel * 0.7f
                SwipeDirection.DOWN -> 0f to travel * 0.7f
            }
            Triple(dx, dy, action.buttonLabel to action.color)
        }
        if (steps.isEmpty()) return@LaunchedEffect
        while (true) {
            for ((dx, dy, l) in steps) {
                delay(500)
                label = l
                launch { x.animateTo(dx, tween(550, easing = FastOutSlowInEasing)) }
                y.animateTo(dy, tween(550, easing = FastOutSlowInEasing))
                delay(450)
                label = null
                launch { x.animateTo(0f, tween(350)) }
                y.animateTo(0f, tween(350))
            }
        }
    }
    // Sized by its content, not fixed: the card grows when the label is bigger (large font sizes) and the stage
    // leaves room for the card to travel.
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 170.dp)
            .padding(vertical = Spacing.s),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 4.dp,
            modifier = Modifier
                .widthIn(min = 120.dp, max = 220.dp)
                .heightIn(min = 150.dp)
                .preferredFrameRate(FrameRateCategory.High)
                .graphicsLayer {
                    translationX = x.value
                    translationY = y.value
                    rotationZ = x.value / travel * 12f
                },
        ) {
            Box(Modifier.padding(Spacing.s), contentAlignment = Alignment.Center) {
                val current = label
                if (current != null) {
                    Surface(shape = MaterialTheme.shapes.small, color = current.second) {
                        Text(
                            stringResource(current.first),
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                } else {
                    Box(Modifier.width(64.dp).height(48.dp).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.outlineVariant))
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun IntroPreview() {
    SlideToDeleteTheme { IntroPager(onDone = {}) }
}
