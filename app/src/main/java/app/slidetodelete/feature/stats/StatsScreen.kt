package app.slidetodelete.feature.stats

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.stats.FreedSource
import app.slidetodelete.data.stats.WeekBucket
import app.slidetodelete.feature.share.ShareIntentEffect
import app.slidetodelete.feature.share.shareCardPalette
import app.slidetodelete.feature.tools.Tool
import app.slidetodelete.ui.components.AnimatedSizeText
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.ContentPhase
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.PhaseContent
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.StatCard
import app.slidetodelete.ui.components.TopBarAction
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.theme.AccentTone
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.StorageCategory
import app.slidetodelete.ui.theme.appColors
import app.slidetodelete.ui.theme.numberHero
import app.slidetodelete.util.ByteFormat
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun StatsRoute(onBack: () -> Unit, viewModel: StatsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ShareIntentEffect(viewModel.shareIntents)
    val palette = shareCardPalette()
    StatsScreen(
        state,
        onBack,
        onShare = { viewModel.share(palette) },
        onSetGoal = viewModel::setGoal,
        onClearGoal = viewModel::clearGoal,
        onGoalCelebrated = viewModel::onGoalCelebrated,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    state: StatsUiState,
    onBack: () -> Unit,
    onShare: () -> Unit = {},
    onSetGoal: (Long) -> Unit = {},
    onClearGoal: () -> Unit = {},
    onGoalCelebrated: () -> Unit = {},
) {
    var goalDialog by rememberSaveable { mutableStateOf(false) }
    if (goalDialog) {
        GoalDialog(
            current = state.goal?.goal?.targetBytes,
            onDismiss = { goalDialog = false },
            onSet = {
                goalDialog = false
                onSetGoal(it)
            },
        )
    }
    Scaffold(
        contentWindowInsets = AppInsets.content,
        topBar = {
            AppTopBar(
                stringResource(R.string.stats_title),
                onBack = onBack,
                actions = {
                    // Nothing to brag about yet: no card.
                    if (state.share != null) TopBarAction(R.drawable.ic_share, stringResource(R.string.share_card_action), onShare)
                },
            )
        },
    ) { padding ->
        PhaseContent(
            phase = if (state.loaded) ContentPhase.CONTENT else ContentPhase.LOADING,
            modifier = Modifier.fillMaxSize(),
            loading = { LoadingState(Modifier.padding(padding)) },
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = listPadding(padding),
                verticalArrangement = Arrangement.spacedBy(Spacing.cardGap),
            ) {
                item(key = "hero") {
                    AppCard(Modifier.animateItem(), containerColor = MaterialTheme.appColors.brandCard) {
                        Text(
                            stringResource(R.string.stats_lifetime),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.appColors.onBrandCard,
                        )
                        AnimatedSizeText(
                            state.totals.bytesFreed,
                            style = MaterialTheme.typography.numberHero,
                            color = MaterialTheme.appColors.onBrandCard,
                        )
                    }
                }
                item(key = "goal") {
                    Box(Modifier.animateItem()) {
                        val goal = state.goal
                        if (goal == null) {
                            SetGoalCard(onSetGoal = { goalDialog = true })
                        } else {
                            GoalCard(goal, onNewGoal = { goalDialog = true }, onClear = onClearGoal, onCelebrated = onGoalCelebrated)
                        }
                    }
                }
                item(key = "tiles") {
                    StatTiles(
                        listOf(
                            stringResource(R.string.stats_items_removed) to formatItemCount(state.totals.itemsRemoved.toIntClamped()),
                            stringResource(R.string.stats_swipes) to NumberFormat.getIntegerInstance().format(state.totals.swipes),
                            stringResource(R.string.stats_kept) to formatItemCount(state.keptCount),
                        ),
                        Modifier.animateItem(),
                    )
                }
                item(key = "note") {
                    Text(
                        stringResource(R.string.stats_counts_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.animateItem().padding(horizontal = Spacing.xs),
                    )
                }
                item(key = "weekly") {
                    Column(Modifier.animateItem()) {
                        SectionHeader(stringResource(R.string.stats_weekly_title), Modifier.padding(horizontal = Spacing.xs))
                        AppCard { WeeklyChart(state.weeks) }
                    }
                }
                item(key = "sources") {
                    Column(Modifier.animateItem()) {
                        SectionHeader(stringResource(R.string.stats_by_source_title), Modifier.padding(horizontal = Spacing.xs))
                        AppCard {
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                                val rows = state.breakdown.bySource.entries.sortedByDescending { it.value }
                                val max = (rows.map { it.value } + state.breakdown.unattributedBytes).maxOrNull()?.coerceAtLeast(1L) ?: 1L
                                if (rows.isEmpty() && state.breakdown.unattributedBytes == 0L) {
                                    Text(stringResource(R.string.stats_nothing_yet), style = MaterialTheme.typography.bodyMedium)
                                }
                                rows.forEach { (source, bytes) -> SourceRow(stringResource(source.label()), bytes, max, source.tone()) }
                                if (state.breakdown.unattributedBytes > 0) {
                                    SourceRow(stringResource(R.string.stats_source_before), state.breakdown.unattributedBytes, max, AccentTone.SLATE)
                                }
                                val since = state.trackingSinceMillis
                                Text(
                                    if (since != null) {
                                        stringResource(R.string.stats_tracking_since, formatDate(since))
                                    } else {
                                        stringResource(R.string.stats_tracking_none)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Headline figures as tiles: three in a row when they fit, fewer per row on narrow screens or with large text
 * (the width per tile is judged in font-scaled dp).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatTiles(tiles: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val fontScale = LocalDensity.current.fontScale
        val perRow = ((maxWidth.value / fontScale) / MIN_TILE_DP).toInt().coerceIn(1, tiles.size)
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
            maxItemsInEachRow = perRow,
        ) {
            tiles.forEach { (label, value) ->
                StatCard(label = label, value = value, modifier = Modifier.weight(1f))
            }
        }
    }
}

private const val MIN_TILE_DP = 110f

@Composable
private fun SourceRow(label: String, bytes: Long, max: Long, tone: AccentTone) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(Spacing.s))
            Text(formatSize(bytes), style = MaterialTheme.typography.bodyMedium)
        }
        val shown by animateFloatAsState(ByteFormat.fraction(bytes, max), tween(700), label = "source")
        LinearProgressIndicator(
            progress = { shown },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(8.dp),
            color = MaterialTheme.appColors.accent(tone).fill,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            strokeCap = StrokeCap.Round,
            drawStopIndicator = {},
        )
    }
}

/** Bars per week, oldest left; drawn with Canvas. The whole chart is one accessible description. */
@Composable
private fun WeeklyChart(weeks: List<WeekBucket>) {
    if (weeks.isEmpty()) return
    val max = weeks.maxOf { it.bytes }
    val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
    val total = weeks.sumOf { it.bytes }
    val description = pluralStringResource(
        R.plurals.stats_weekly_description,
        weeks.size,
        weeks.size,
        formatSize(total),
        formatSize(max),
    )
    val bar = MaterialTheme.appColors.brand.fill
    val empty = MaterialTheme.colorScheme.surfaceVariant
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(120.dp)
            .semantics { contentDescription = description },
    ) {
        val gap = 6.dp.toPx()
        val w = (size.width - gap * (weeks.size - 1)) / weeks.size
        val minBar = 2.dp.toPx()
        weeks.forEachIndexed { i, week ->
            val h = if (max == 0L || week.bytes == 0L) minBar else (size.height * week.bytes / max.toFloat()).coerceAtLeast(minBar)
            drawRoundRect(
                color = if (week.bytes == 0L) empty else bar,
                topLeft = Offset(i * (w + gap), size.height - h),
                size = Size(w, h),
                cornerRadius = CornerRadius(6.dp.toPx()),
            )
        }
    }
    Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth()) {
        Text(weeks.first().start.format(formatter), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(Spacing.s))
        Text(stringResource(R.string.stats_this_week), style = MaterialTheme.typography.labelSmall)
    }
    if (max > 0) {
        Text(
            stringResource(R.string.stats_weekly_max, formatSize(max)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Text(
            stringResource(R.string.stats_weekly_empty),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The accent of each source: the tool's own colour where a tool frees the space, else the brand or slate. */
private fun FreedSource.tone(): AccentTone = when (this) {
    FreedSource.SWIPE -> AccentTone.INDIGO
    FreedSource.BROWSER -> AccentTone.SLATE
    FreedSource.SMART_CLEANUP -> Tool.SMART.tone
    FreedSource.STORAGE_MAP -> Tool.STORAGE_MAP.tone
    FreedSource.COMPRESSION, FreedSource.AUTO_SHRINK -> Tool.COMPRESS.tone
    FreedSource.FILES -> StorageCategory.DOCUMENTS.tone
    FreedSource.AUDIO -> Tool.AUDIO.tone
    FreedSource.MOVED -> Tool.MOVES.tone
}

private fun FreedSource.label(): Int = when (this) {
    FreedSource.SWIPE -> R.string.stats_source_swipe
    FreedSource.BROWSER -> R.string.stats_source_browser
    FreedSource.SMART_CLEANUP -> R.string.stats_source_smart
    FreedSource.STORAGE_MAP -> R.string.stats_source_map
    FreedSource.COMPRESSION -> R.string.stats_source_compression
    FreedSource.FILES -> R.string.stats_source_files
    FreedSource.AUDIO -> R.string.stats_source_audio
    FreedSource.AUTO_SHRINK -> R.string.stats_source_auto_shrink
    FreedSource.MOVED -> R.string.stats_source_moved
}

private fun formatDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

private fun Long.toIntClamped(): Int = coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
