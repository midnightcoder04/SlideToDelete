package app.slidetodelete.feature.swipe

import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeDirection

/** One step of the first-run swipe tutorial. */
sealed interface TutorialStep {
    /**
     * Try a swipe: one horizontal direction, or every assigned vertical direction together. Swiping any of [moves]
     * finishes the step (the card springs back; nothing is recorded).
     */
    data class Swipe(val moves: List<Pair<SwipeDirection, SwipeAction>>) : TutorialStep {
        val directions: Set<SwipeDirection> get() = moves.mapTo(HashSet()) { it.first }
    }

    /** Only when no direction does anything: just the closing message, which is otherwise part of the last swipe step. */
    data object Finish : TutorialStep
}

/** Pure part of the tutorial: its steps for the configured directions, advancing, and when it shows. */
object SwipeTutorial {

    /**
     * Left, then right (each only if it does something), then the assigned vertical directions as one step. Directions
     * set to "Nothing" are left out, so there are one to three steps. The last one also says that nothing is removed
     * until Review and that Undo brings the last card back.
     */
    fun steps(actions: SwipeActionMap): List<TutorialStep> = buildList {
        listOf(SwipeDirection.LEFT, SwipeDirection.RIGHT).forEach { direction ->
            actions.actionFor(direction)?.let { add(TutorialStep.Swipe(listOf(direction to it))) }
        }
        val vertical = listOf(SwipeDirection.UP, SwipeDirection.DOWN).mapNotNull { d -> actions.actionFor(d)?.let { d to it } }
        if (vertical.isNotEmpty()) add(TutorialStep.Swipe(vertical))
        if (isEmpty()) add(TutorialStep.Finish)
    }

    /**
     * The step index after a practice swipe towards [swiped] on step [index]: the next one if it was asked for. The last
     * step stays, so its message can be read; only its button closes the tutorial.
     */
    fun afterSwipe(steps: List<TutorialStep>, index: Int, swiped: SwipeDirection): Int {
        return if (asksFor(steps, index, swiped)) (index + 1).coerceAtMost(steps.lastIndex) else index
    }

    /** Whether step [index] asks for a swipe towards [swiped]. */
    fun asksFor(steps: List<TutorialStep>, index: Int, swiped: SwipeDirection): Boolean =
        swiped in (steps.getOrNull(index) as? TutorialStep.Swipe)?.directions.orEmpty()

    /**
     * Whether the tutorial is drawn. [seen] is the stored "tutorial seen" flag (null until preferences are read, so it
     * never flashes for someone who has seen it); [closedHere] is set as soon as it is finished or skipped on this
     * screen, before the flag is written; it needs a real card to practise on.
     */
    fun visible(seen: Boolean?, closedHere: Boolean, hasCard: Boolean): Boolean = seen == false && !closedHere && hasCard
}
