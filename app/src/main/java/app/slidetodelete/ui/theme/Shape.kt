package app.slidetodelete.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * The single corner-radius scale of the app. Use the theme roles, not ad-hoc radii:
 * extraSmall 8 (thumbnails in rows, badges), small 12 (chips, small tiles), medium 16 (media tiles, buttons
 * groups), large 24 (cards), extraLarge 32 (hero surfaces, sheets, the swipe card).
 */
internal val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Spacing tokens (dp). Layout gaps use these instead of literals. */
object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp

    /** Horizontal padding of screen content. */
    val screen = 16.dp

    /** Gap between cards in a list. */
    val cardGap = 12.dp

    /** Inner padding of a card. */
    val card = 20.dp

    /** Extra space under the last list item so it clears a bottom bar or pill. */
    val listBottom = 24.dp
}
