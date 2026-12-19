package app.slidetodelete.feature.swipe

import android.app.PendingIntent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.slidetodelete.R
import app.slidetodelete.data.db.PendingCounts
import app.slidetodelete.data.move.AlbumMoveEngine
import app.slidetodelete.data.move.AlbumMoveRequest
import app.slidetodelete.data.protect.FavoriteRequester
import app.slidetodelete.data.protect.FavoriteTarget
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.theme.Spacing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.NumberFormat

/** What one apply run did. */
data class ApplySummary(
    val favorited: Int = 0,
    val favoritesDeclined: Int = 0,
    val moved: Int = 0,
    val notMoved: Int = 0,
) {
    val hasProblems: Boolean get() = favoritesDeclined > 0 || notMoved > 0
    val isEmpty: Boolean get() = favorited + favoritesDeclined + moved + notMoved == 0

    operator fun plus(o: ApplySummary) =
        ApplySummary(favorited + o.favorited, favoritesDeclined + o.favoritesDeclined, moved + o.moved, notMoved + o.notMoved)
}

/**
 * Applies the queued favourites and album moves at a natural point (leaving the swipe screen, or "Apply now" on
 * Review): first one favourite request for all queued favourites, then one write request for all queued moves. A
 * caller shows [request] with `MediaRequestEffect` and reports the result to [onResult]. Lives in a ViewModel's scope.
 *
 * Every step re-reads MediaStore, so a cancelled dialog or a process death in between loses nothing: what was not
 * applied is either still queued (process death) or settled as declined.
 */
class PendingActionsApplier(
    private val scope: CoroutineScope,
    private val favorites: FavoriteRequester,
    private val moves: AlbumMoveEngine,
) {
    private sealed interface Step {
        data class Favorites(val batch: List<FavoriteTarget>) : Step
        data class Moves(val batch: List<AlbumMoveRequest>) : Step
    }

    private val _request = MutableStateFlow<PendingIntent?>(null)
    val request: StateFlow<PendingIntent?> = _request.asStateFlow()

    private val _working = MutableStateFlow(false)
    val working: StateFlow<Boolean> = _working.asStateFlow()

    private val steps = ArrayDeque<Step>()
    private var current: Step? = null
    private var summary = ApplySummary()
    private var movedAny = false
    private var onDone: (ApplySummary) -> Unit = {}

    /** Runs the whole queue; [done] gets the summary (empty when nothing was queued). Ignored while already running. */
    fun start(done: (ApplySummary) -> Unit) {
        if (_working.value) return
        _working.value = true
        onDone = done
        summary = ApplySummary()
        movedAny = false
        steps.clear()
        scope.launch {
            val favoritePlan = runCatching { favorites.prepare() }.getOrNull()
            favoritePlan?.let { plan ->
                summary += ApplySummary(favorited = plan.alreadyFavorite.size)
                plan.batches.forEach { steps.addLast(Step.Favorites(it)) }
            }
            val movePlan = runCatching { moves.prepare() }.getOrNull()
            movePlan?.let { plan ->
                summary += ApplySummary(moved = plan.alreadyThere.size, notMoved = plan.refused.size)
                movedAny = plan.alreadyThere.isNotEmpty()
                plan.batches.forEach { steps.addLast(Step.Moves(it)) }
            }
            next()
        }
    }

    fun onLaunched() {
        _request.value = null
    }

    fun onResult(granted: Boolean) {
        scope.launch {
            when (val step = current) {
                null -> {
                    // The process was recreated while a dialog was open: the queue is still in the database.
                    finish()
                    return@launch
                }
                is Step.Favorites -> settleFavorites(step.batch)
                is Step.Moves -> applyMoves(step.batch, granted)
            }
            current = null
            next()
        }
    }

    private suspend fun next() {
        val step = steps.removeFirstOrNull()
        if (step == null) {
            finish()
            return
        }
        current = step
        val request = try {
            when (step) {
                is Step.Favorites -> favorites.requestFor(step.batch)
                is Step.Moves -> moves.requestFor(step.batch)
            }
        } catch (_: RuntimeException) {
            null // SecurityException or a URI MediaStore no longer knows: settled below as not applied.
        }
        if (request != null) {
            _request.value = request
        } else {
            when (step) {
                is Step.Favorites -> settleFavorites(step.batch)
                is Step.Moves -> applyMoves(step.batch, granted = false)
            }
            current = null
            next()
        }
    }

    private suspend fun settleFavorites(batch: List<FavoriteTarget>) {
        val outcome = runCatching { favorites.settle(batch) }.getOrNull() ?: return
        summary += ApplySummary(favorited = outcome.applied.size, favoritesDeclined = outcome.declined.size)
    }

    private suspend fun applyMoves(batch: List<AlbumMoveRequest>, granted: Boolean) {
        val outcome = runCatching { moves.apply(batch, granted) }.getOrNull() ?: return
        if (outcome.moved.isNotEmpty()) movedAny = true
        summary += ApplySummary(moved = outcome.moved.size, notMoved = outcome.notMoved.size)
    }

    private fun finish() {
        steps.clear()
        current = null
        if (movedAny) moves.finish()
        _working.value = false
        onDone(summary)
    }
}

/** Lines describing [summary]: what was done, and what was not (with what happens to it). */
@Composable
fun applySummaryText(summary: ApplySummary): String {
    val format = NumberFormat.getIntegerInstance()
    return listOfNotNull(
        summary.favorited.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.swipe_apply_fav_done, it, format.format(it)) },
        summary.moved.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.swipe_apply_moved, it, format.format(it)) },
        summary.favoritesDeclined.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.swipe_apply_fav_declined, it, format.format(it)) },
        summary.notMoved.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.swipe_apply_not_moved, it, format.format(it)) },
    ).joinToString("\n")
}

/** Review's card for favourites and album moves still waiting for their system request. */
@Composable
fun PendingActionsCard(counts: PendingCounts, working: Boolean, onApply: () -> Unit, modifier: Modifier = Modifier) {
    val format = NumberFormat.getIntegerInstance()
    AppCard(modifier) {
        Text(
            stringResource(R.string.review_pending_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Column(Modifier.padding(vertical = Spacing.xs)) {
            if (counts.favorites > 0) {
                Text(pluralStringResource(R.plurals.review_pending_favorites, counts.favorites, format.format(counts.favorites)), style = MaterialTheme.typography.bodyMedium)
            }
            if (counts.moves > 0) {
                Text(pluralStringResource(R.plurals.review_pending_moves, counts.moves, format.format(counts.moves)), style = MaterialTheme.typography.bodyMedium)
            }
        }
        FilledTonalButton(onClick = onApply, enabled = !working, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.review_pending_apply))
        }
    }
}
