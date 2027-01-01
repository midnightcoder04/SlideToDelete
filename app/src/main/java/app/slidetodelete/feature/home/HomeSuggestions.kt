package app.slidetodelete.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import app.slidetodelete.data.delete.TrashSpace
import app.slidetodelete.data.smart.SimilarSummary
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.data.suggestions.Suggestion
import app.slidetodelete.data.suggestions.SuggestionKind
import app.slidetodelete.data.suggestions.SuggestionPrompt
import app.slidetodelete.data.suggestions.SuggestionRanker
import app.slidetodelete.feature.smart.labelRes
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.components.AccessPrompt
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.art.ArtTile
import app.slidetodelete.ui.components.art.DeckArt
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.numberMedium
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

fun SuggestionKind.art(): DeckArt = when (this) {
    SuggestionKind.DUPLICATES -> DeckArt.DUPLICATES
    SuggestionKind.OLD_SCREENSHOTS -> DeckArt.SCREENSHOTS
    SuggestionKind.LARGE_VIDEOS -> DeckArt.VIDEOS
    SuggestionKind.CHAT_MEDIA -> DeckArt.CHAT
    SuggestionKind.UNUSED_APPS -> DeckArt.UNUSED_APPS
    SuggestionKind.DUPLICATE_FILES -> DeckArt.DUPLICATE_FILES
}

/** A line of "Free up space" on Home. */
sealed interface FreeUpRow {
    data class Similar(val summary: SimilarSummary) : FreeUpRow
    data class Win(val suggestion: Suggestion) : FreeUpRow

    /** Deleted already, but still taking space. */
    data class Trash(val bytes: Long) : FreeUpRow

    companion object {
        /**
         * Similar photos, the other quick wins and a trash worth emptying as one list, the biggest saving first. Similar
         * photos that were not looked for yet have no size, so that row comes last.
         */
        fun list(similar: SimilarSummary?, suggestions: List<Suggestion>, trashBytes: Long): List<FreeUpRow> {
            val found = similar?.takeIf { it.count > 0 }
            val sized = suggestions.map { it.bytes to Win(it) } + listOfNotNull(
                found?.let { it.bytes to Similar(it) },
                trashBytes.takeIf { it >= TrashSpace.WORTH_EMPTYING_BYTES }?.let { it to Trash(it) },
            )
            return sized.sortedByDescending { it.first }.map { it.second } +
                listOfNotNull(similar?.takeIf { it.count == 0 && it.worthShowing }?.let(::Similar))
        }
    }
}

/** What clearing each kind of clutter frees, biggest first, and the one access that would find more. */
@Composable
fun FreeUpSpace(
    rows: List<FreeUpRow>,
    prompt: SuggestionPrompt?,
    onNavigate: (AppRoute) -> Unit,
    onDismissPrompt: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        if (rows.isNotEmpty()) {
            SectionHeader(stringResource(R.string.suggestions_title), supporting = stringResource(R.string.suggestions_subtitle))
            AppCard(contentPadding = PaddingValues(vertical = Spacing.s)) {
                rows.forEach { row ->
                    when (row) {
                        is FreeUpRow.Similar -> {
                            val similar = row.summary
                            FreeUpLine(
                                art = DeckArt.SIMILAR,
                                title = if (similar.count > 0) {
                                    pluralStringResource(R.plurals.home_similar_found, similar.count, NumberFormat.getIntegerInstance().format(similar.count))
                                } else {
                                    stringResource(R.string.home_similar_look)
                                },
                                bytes = similar.bytes.takeIf { similar.count > 0 },
                                onClick = { onNavigate(AppRoute.SmartResult(SmartCard.SIMILAR.key, startAnalysis = !similar.complete)) },
                            )
                        }
                        is FreeUpRow.Win -> FreeUpLine(
                            art = row.suggestion.kind.art(),
                            title = suggestionTitle(row.suggestion),
                            bytes = row.suggestion.bytes,
                            onClick = { onNavigate(row.suggestion.kind.route()) },
                        )
                        is FreeUpRow.Trash -> FreeUpLine(
                            art = DeckArt.TRASH,
                            title = stringResource(R.string.home_trash_space),
                            bytes = row.bytes,
                            onClick = { onNavigate(AppRoute.Trash()) },
                            // Opens the trash with its question; nothing goes in one tap.
                            actionLabel = stringResource(R.string.home_trash_empty),
                            onAction = { onNavigate(AppRoute.Trash(askToEmpty = true)) },
                        )
                    }
                }
            }
        }
        if (prompt == SuggestionPrompt.USAGE_ACCESS) {
            AccessPrompt(
                title = stringResource(R.string.feature_apps_title),
                body = stringResource(R.string.suggestions_prompt_usage),
                actionLabel = stringResource(R.string.suggestions_prompt_open),
                onAction = { onNavigate(AppRoute.UnusedApps) },
                art = DeckArt.UNUSED_APPS,
                dismissLabel = stringResource(R.string.suggestions_prompt_dismiss_short),
                onDismiss = onDismissPrompt,
            )
        }
    }
}

/** [bytes] is null when there is nothing to show a size for yet. A button ([actionLabel]) takes the place of the arrow. */
@Composable
private fun FreeUpLine(
    art: DeckArt,
    title: String,
    bytes: Long?,
    onClick: () -> Unit,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = Spacing.l, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtTile(art, size = 52.dp)
        Spacer(Modifier.width(Spacing.l))
        Column(Modifier.weight(1f)) {
            if (bytes != null) Text(formatSize(bytes), style = MaterialTheme.typography.numberMedium)
            Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (actionLabel != null) {
            TextButton(onClick = onAction) { Text(actionLabel) }
        } else {
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
