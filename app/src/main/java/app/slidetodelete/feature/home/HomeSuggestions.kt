package app.slidetodelete.feature.home

import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.data.suggestions.Suggestion
import app.slidetodelete.data.suggestions.SuggestionKind
import app.slidetodelete.data.suggestions.SuggestionPrompt
import app.slidetodelete.data.suggestions.SuggestionRanker
import app.slidetodelete.data.suggestions.SuggestionStrip
import app.slidetodelete.feature.smart.category
import app.slidetodelete.feature.smart.labelRes
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.components.AccessPrompt
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.StorageCategory
import app.slidetodelete.ui.theme.appColors
import app.slidetodelete.ui.theme.numberLarge
import java.text.NumberFormat

/** Where each quick win leads: the existing result screen with the same items. */
fun SuggestionKind.route(): AppRoute = when (this) {
    SuggestionKind.DUPLICATES -> AppRoute.SmartResult(SmartCard.DUPLICATES.key)
    SuggestionKind.OLD_SCREENSHOTS -> AppRoute.SmartResult(SmartCard.SCREENSHOTS.key)
    SuggestionKind.LARGE_VIDEOS -> AppRoute.SmartResult(SmartCard.LARGE_VIDEOS.key)
    SuggestionKind.CHAT_MEDIA -> AppRoute.SmartResult(SmartCard.CHAT_MEDIA.key)
    SuggestionKind.UNUSED_APPS -> AppRoute.UnusedApps
    SuggestionKind.DUPLICATE_FILES -> AppRoute.DuplicateFiles
}

/** What a quick win frees, for the colour of its figure (the cleanup's own category colour). */
fun SuggestionKind.category(): StorageCategory = when (this) {
    SuggestionKind.DUPLICATES -> SmartCard.DUPLICATES.category()
    SuggestionKind.OLD_SCREENSHOTS -> SmartCard.SCREENSHOTS.category()
    SuggestionKind.LARGE_VIDEOS -> SmartCard.LARGE_VIDEOS.category()
    SuggestionKind.CHAT_MEDIA -> SmartCard.CHAT_MEDIA.category()
    SuggestionKind.UNUSED_APPS -> StorageCategory.APPS
    SuggestionKind.DUPLICATE_FILES -> SmartCard.DUPLICATE_FILES.category()
}

@Composable
fun SuggestionsStrip(
    strip: SuggestionStrip,
    onNavigate: (AppRoute) -> Unit,
    onDismissPrompt: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SectionHeader(stringResource(R.string.suggestions_title), supporting = stringResource(R.string.suggestions_subtitle))
        if (strip.items.isNotEmpty()) {
            val listState = rememberLazyListState()
            // A carousel that snaps card by card. It bleeds to the screen edges (negative margin of the list's
            // own padding) so the next card peeks in as a hint that the row scrolls.
            LazyRow(
                state = listState,
                flingBehavior = rememberSnapFlingBehavior(listState, SnapPosition.Start),
                horizontalArrangement = Arrangement.spacedBy(Spacing.m),
                contentPadding = PaddingValues(horizontal = Spacing.screen),
                modifier = Modifier.layout { measurable, constraints ->
                    val bleed = Spacing.screen.roundToPx()
                    val placeable = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + 2 * bleed))
                    layout(constraints.maxWidth, placeable.height) { placeable.place(-bleed, 0) }
                },
            ) {
                items(strip.items, key = { it.kind.name }) { s ->
                    Card(
                        onClick = { onNavigate(s.kind.route()) },
                        modifier = Modifier.width(220.dp).animateItem(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    ) {
                        Column(Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            Text(
                                formatSize(s.bytes),
                                style = MaterialTheme.typography.numberLarge,
                                color = MaterialTheme.appColors.category(s.kind.category()).color,
                            )
                            Text(
                                suggestionTitle(s),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        if (strip.prompt == SuggestionPrompt.USAGE_ACCESS) {
            AccessPrompt(
                title = stringResource(R.string.feature_apps_title),
                body = stringResource(R.string.suggestions_prompt_usage),
                actionLabel = stringResource(R.string.suggestions_prompt_open),
                onAction = { onNavigate(AppRoute.UnusedApps) },
                icon = R.drawable.ic_apps,
                dismissLabel = stringResource(R.string.suggestions_prompt_dismiss_short),
                onDismiss = onDismissPrompt,
            )
        }
    }
}

@Composable
private fun suggestionTitle(s: Suggestion): String {
    val n = NumberFormat.getIntegerInstance().format(s.count)
    return when (s.kind) {
        SuggestionKind.DUPLICATES -> pluralStringResource(R.plurals.suggestion_duplicates, s.count, n)
        SuggestionKind.OLD_SCREENSHOTS -> pluralStringResource(R.plurals.suggestion_old_screenshots, s.count, n)
        SuggestionKind.LARGE_VIDEOS -> pluralStringResource(
            R.plurals.suggestion_large_videos,
            s.count,
            n,
            formatSize(SuggestionRanker.LARGE_VIDEO_BYTES),
        )
        SuggestionKind.CHAT_MEDIA -> if (s.apps.isEmpty()) {
            stringResource(R.string.suggestion_chat_generic)
        } else {
            stringResource(R.string.suggestion_chat, s.apps.map { stringResource(it.labelRes()) }.joinToString(", "))
        }
        SuggestionKind.UNUSED_APPS -> pluralStringResource(R.plurals.suggestion_unused_apps, s.count, n, SuggestionRanker.UNUSED_DAYS)
        SuggestionKind.DUPLICATE_FILES -> pluralStringResource(R.plurals.suggestion_duplicate_files, s.count, n)
    }
}
