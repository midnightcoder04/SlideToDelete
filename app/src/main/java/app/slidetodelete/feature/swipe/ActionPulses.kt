package app.slidetodelete.feature.swipe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.ui.components.Bounce
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter

/**
 * Tells the buttons over the card that their action has just run, by a tap or by a swipe, so the matching icon can
 * react. Events, not state: sending one recomposes nothing.
 */
@Stable
class ActionPulses {
    private val events = MutableSharedFlow<Any>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    fun fire(action: SwipeAction) {
        events.tryEmit(action)
    }

    fun fireUndo() {
        events.tryEmit(UNDO)
    }

    /** Each time [action] runs; null stands for Undo. */
    fun of(action: SwipeAction?): Flow<Any> = events.filter { it == (action ?: UNDO) }

    private companion object {
        val UNDO = Any()
    }
}

/** A [Bounce] that pops each time [action] (null: Undo) runs. */
@Composable
fun rememberPulseBounce(pulses: ActionPulses, action: SwipeAction?): Bounce {
    val bounce = remember { Bounce() }
    LaunchedEffect(pulses, action) { pulses.of(action).collectLatest { bounce.pop() } }
    return bounce
}
