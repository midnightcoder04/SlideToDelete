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

    /** Nothing is removed until Review; Undo brings the last card back. */
    data object Finish : TutorialStep
}

/** Pure part of the tutorial: its steps for the configured directions, advancing, and when it shows. */
object SwipeTutorial {

    /**
     * Left, then right (each only if it does something), then the assigned vertical directions as one step, then
     * [TutorialStep.Finish]. Directions set to "Nothing" are left out, so there are one to four steps.
     */
    fun steps(actions: SwipeActionMap): List<TutorialStep> = buildList {
        listOf(SwipeDirection.LEFT, SwipeDirection.RIGHT).forEach { direction ->
            actions.actionFor(direction)?.let { add(TutorialStep.Swipe(listOf(direction to it))) }
        }
        val vertical = listOf(SwipeDirection.UP, SwipeDirection.DOWN).mapNotNull { d -> actions.actionFor(d)?.let { d to it } }
        if (vertical.isNotEmpty()) add(TutorialStep.Swipe(vertical))
        add(TutorialStep.Finish)
    }

    /** The step index after a practice swipe towards [swiped] on step [index]: the next one if it was asked for. */
    fun afterSwipe(steps: List<TutorialStep>, index: Int, swiped: SwipeDirection): Int {
        val step = steps.getOrNull(index) as? TutorialStep.Swipe ?: return index
        return if (swiped in step.directions) index + 1 else index
    }

    /**
     * Whether the tutorial is drawn. [seen] is the stored "tutorial seen" flag (null until preferences are read, so it
     * never flashes for someone who has seen it); [closedHere] is set as soon as it is finished or skipped on this
     * screen, before the flag is written; it needs a real card to practise on.
     */
    fun visible(seen: Boolean?, closedHere: Boolean, hasCard: Boolean): Boolean = seen == false && !closedHere && hasCard
}
