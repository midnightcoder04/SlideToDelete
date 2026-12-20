package app.slidetodelete.feature.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.core.net.toUri
import app.slidetodelete.R
import app.slidetodelete.feature.settings.PolicyMarkdown.Block
import app.slidetodelete.feature.settings.PolicyMarkdown.Inline
import app.slidetodelete.feature.settings.PolicyMarkdown.SpanKind
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** The published copy of the policy, also the address the policy itself names for updates. */
const val PRIVACY_POLICY_URL = "https://github.com/midnightcoder04/SlideToDelete/blob/main/docs/play/privacy-policy.md"

/** Asset copied from docs/play/privacy-policy.md at build time (see the copy task in app/build.gradle.kts). */
private const val PRIVACY_POLICY_ASSET = "privacy-policy.md"

private sealed interface PolicyState {
    data object Loading : PolicyState
    data class Loaded(val blocks: List<Block>) : PolicyState
    data object Failed : PolicyState
}

/** The full privacy policy, read from the bundled asset off the main thread and rendered from its markdown. */
@Composable
fun PrivacyPolicyRoute(onBack: () -> Unit) {
    val context = LocalContext.current
    val assets = context.assets
    val state by produceState<PolicyState>(PolicyState.Loading) {
        value = withContext(Dispatchers.IO) {
            try {
                val text = assets.open(PRIVACY_POLICY_ASSET).bufferedReader().use { it.readText() }
                PolicyState.Loaded(PolicyMarkdown.parse(text))
            } catch (_: IOException) {
                PolicyState.Failed
            }
        }
    }
    val openUrl: (String) -> Unit = remember(context) { { url -> openInBrowser(context, url) } }
    Scaffold(
        contentWindowInsets = AppInsets.content,
        topBar = { AppTopBar(stringResource(R.string.privacy_policy_title), onBack = onBack) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = listPadding(padding),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            when (val current = state) {
                PolicyState.Loading -> Unit
                PolicyState.Failed -> item(key = "failed") {
                    Text(
                        stringResource(R.string.privacy_policy_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                is PolicyState.Loaded -> itemsIndexed(current.blocks, contentType = { _, block -> block::class }) { _, block ->
                    PolicyBlock(block, openUrl)
                }
            }
            if (state != PolicyState.Loading) {
                item(key = "online") {
                    TextButton(onClick = { openUrl(PRIVACY_POLICY_URL) }, modifier = Modifier.padding(top = Spacing.s)) {
                        Text(stringResource(R.string.privacy_policy_open_online))
                    }
                }
            }
        }
    }
}

@Composable
private fun PolicyBlock(block: Block, openUrl: (String) -> Unit) {
    val typography = MaterialTheme.typography
    when (block) {
        is Block.Heading -> {
            val style = when (block.level) {
                1 -> typography.headlineSmall
                2 -> typography.titleLarge
                else -> typography.titleMedium
            }
            // Section headings get extra room above them; the title sits at the top of the list.
            val spaced = if (block.level == 1) Modifier else Modifier.padding(top = Spacing.m)
            Text(block.text.toAnnotated(openUrl), style = style, modifier = spaced.semantics { heading() })
        }
        is Block.Paragraph -> SelectionContainer { Text(block.text.toAnnotated(openUrl), style = typography.bodyMedium) }
        is Block.Bullet -> Row(Modifier.fillMaxWidth().padding(start = Spacing.s)) {
            Text(BULLET, style = typography.bodyMedium, modifier = Modifier.padding(end = Spacing.s))
            SelectionContainer(Modifier.weight(1f)) { Text(block.text.toAnnotated(openUrl), style = typography.bodyMedium) }
        }
        // One card per row, cells stacked (first cell as the title), so a wide table never clips on a narrow
        // screen or at large font sizes. The header row ("Permission | Why") adds nothing in this layout.
        is Block.Table -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            block.rows.forEach { row ->
                AppCard(contentPadding = PaddingValues(Spacing.l)) {
                    row.forEachIndexed { index, cell ->
                        if (index == 0) {
                            Text(cell.toAnnotated(openUrl), style = typography.titleSmall)
                        } else {
                            Text(
                                cell.toAnnotated(openUrl),
                                style = typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = Spacing.xs),
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val BULLET = "•"

@Composable
private fun Inline.toAnnotated(openUrl: (String) -> Unit): AnnotatedString {
    val linkStyles = TextLinkStyles(
        SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline),
    )
    return remember(this, linkStyles) {
        AnnotatedString.Builder(text).apply {
            spans.forEach { span ->
                when (span.kind) {
                    SpanKind.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), span.start, span.end)
                    SpanKind.CODE -> addStyle(SpanStyle(fontFamily = FontFamily.Monospace), span.start, span.end)
                    SpanKind.LINK -> {
                        val url = span.url ?: return@forEach
                        addLink(
                            LinkAnnotation.Url(url, linkStyles) { openUrl(url) },
                            span.start,
                            span.end,
                        )
                    }
                }
            }
        }.toAnnotatedString()
    }
}

/** Opens [url] in the user's browser. No permission is needed; without a browser nothing happens. */
private fun openInBrowser(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (_: ActivityNotFoundException) {
        // No app can open web links; the policy text on this screen is complete without it.
    }
}
