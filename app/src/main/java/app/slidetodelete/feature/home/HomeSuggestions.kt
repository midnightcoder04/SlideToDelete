package app.slidetodelete.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import app.slidetodelete.R
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.data.suggestions.Suggestion
import app.slidetodelete.data.suggestions.SuggestionKind
import app.slidetodelete.data.suggestions.SuggestionPrompt
import app.slidetodelete.data.suggestions.SuggestionRanker
import app.slidetodelete.data.suggestions.SuggestionStrip
import app.slidetodelete.feature.smart.labelRes
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.components.formatSize
import java.text.NumberFormat

/** Where each quick win leads: the existing result screen with the same items. */
fun SuggestionKind.route(): AppRoute = when (this) {
    SuggestionKind.DUPLICATES -> AppRoute.SmartResult(SmartCard.DUPLICATES.key)
    SuggestionKind.OLD_SCREENSHOTS -> AppRoute.SmartResult(SmartCard.SCREENSHOTS.key)
    SuggestionKind.LARGE_VIDEOS -> AppRoute.SmartResult(SmartCard.LARGE_VIDEOS.key)
    SuggestionKind.CHAT_MEDIA -> AppRoute.SmartResult(SmartCard.CHAT_MEDIA.key)
    SuggestionKind.UNUSED_APPS -> AppRoute.UnusedApps
}

@Composable
fun SuggestionsStrip(strip: SuggestionStrip, onNavigate: (AppRoute) -> Unit, onDismissPrompt: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.suggestions_title), style = MaterialTheme.typography.titleMedium)
        if (strip.items.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(end = 8.dp)) {
                items(strip.items, key = { it.kind.name }) { s ->
                    ElevatedCard(onClick = { onNavigate(s.kind.route()) }, modifier = Modifier.widthIn(min = 150.dp, max = 220.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(suggestionTitle(s), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                formatSize(s.bytes),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
        if (strip.prompt == SuggestionPrompt.USAGE_ACCESS) {
            OutlinedCard(onClick = { onNavigate(AppRoute.UnusedApps) }, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.suggestions_prompt_usage),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                    )
                    IconButton(onClick = onDismissPrompt) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.suggestions_prompt_dismiss))
                    }
                }
            }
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
    }
}
