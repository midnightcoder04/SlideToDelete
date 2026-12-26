package app.slidetodelete.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.slidetodelete.ui.theme.Spacing
import kotlinx.coroutines.launch

/**
 * Centred empty or finished state: a tonal icon, a title, an explanation, [extra] and up to three actions. Scrolls when it
 * does not fit (large fonts, landscape).
 */
@Composable
fun EmptyState(
    title: String,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    body: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    tertiaryLabel: String? = null,
    onTertiary: (() -> Unit)? = null,
    extra: (@Composable () -> Unit)? = null,
) {
    Box(modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 480.dp)
                .padding(horizontal = Spacing.xl, vertical = Spacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            if (icon != null) {
                IconBadge(
                    painterResource(icon),
                    size = 72.dp,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Spacer(Modifier.height(Spacing.xs))
            }
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            if (body != null) {
                Text(
                    body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            extra?.invoke()
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(Spacing.xs))
                Button(onClick = onAction, modifier = Modifier.fillMaxWidth()) { Text(actionLabel, textAlign = TextAlign.Center) }
            }
            if (secondaryLabel != null && onSecondary != null) {
                OutlinedButton(onClick = onSecondary, modifier = Modifier.fillMaxWidth()) { Text(secondaryLabel, textAlign = TextAlign.Center) }
            }
            if (tertiaryLabel != null && onTertiary != null) {
                OutlinedButton(onClick = onTertiary, modifier = Modifier.fillMaxWidth()) { Text(tertiaryLabel, textAlign = TextAlign.Center) }
            }
        }
    }
}

/** Centred spinner with an optional line of text, announced politely to TalkBack. */
@Composable
fun LoadingState(modifier: Modifier = Modifier, text: String? = null) {
    Box(modifier.fillMaxSize().padding(Spacing.xl), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
            CircularProgressIndicator(Modifier.size(40.dp))
            if (text != null) {
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

/** What a screen body shows. Screens map their own state onto this to get the shared cross-fade. */
enum class ContentPhase { LOADING, EMPTY, CONTENT }

/**
 * Cross-fades between loading, empty and content. Only the phase is animated (not every data change), so the
 * content keeps its scroll position and is not re-created when its data updates.
 */
@Composable
fun PhaseContent(
    phase: ContentPhase,
    modifier: Modifier = Modifier,
    loading: @Composable () -> Unit = { LoadingState() },
    empty: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    AnimatedContent(
        targetState = phase,
        modifier = modifier,
        transitionSpec = { fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(120)) },
        label = "phase",
    ) { p ->
        when (p) {
            ContentPhase.LOADING -> loading()
            ContentPhase.EMPTY -> empty()
            ContentPhase.CONTENT -> content()
        }
    }
}

/**
 * Shows [message] once in [snackbar] and reports it shown (the pattern every screen with one-shot messages uses).
 * [actionLabel]/[onAction] add an action button.
 */
@Composable
fun MessageSnackbarEffect(
    message: String?,
    snackbar: SnackbarHostState,
    onShown: () -> Unit,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    val shown by rememberUpdatedState(onShown)
    val action by rememberUpdatedState(onAction)
    val scope = rememberCoroutineScope()
    LaunchedEffect(message) {
        if (message != null) {
            snackbar.currentSnackbarData?.dismiss()
            // Shown from its own scope: consuming the message sets it to null, which restarts this effect and would
            // take the snackbar down with it. A newer message replaces one still on screen.
            scope.launch {
                val result = snackbar.showSnackbar(
                    message,
                    actionLabel = actionLabel,
                    duration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short,
                )
                if (result == SnackbarResult.ActionPerformed) action()
            }
            shown()
        }
    }
}

/** A column that fills the width and centres its content; used for short status messages inside lists. */
@Composable
fun CenteredMessage(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}
