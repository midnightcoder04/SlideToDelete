package app.slidetodelete.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.slidetodelete.ui.theme.Spacing

/**
 * Insets for every Scaffold's content: system bars plus display cutouts (landscape), so nothing sits under a
 * camera hole or the side navigation bar. Use as `Scaffold(contentWindowInsets = AppInsets.content)`.
 */
object AppInsets {
    val content: WindowInsets
        @Composable get() = WindowInsets.safeDrawing
}

/**
 * Content padding of a list inside a Scaffold: all four sides of the Scaffold's [scaffold] padding (start and
 * end matter in landscape) plus the screen margin and a little air at the top and bottom.
 */
@Composable
@ReadOnlyComposable
fun listPadding(
    scaffold: PaddingValues,
    horizontal: Dp = Spacing.screen,
    top: Dp = Spacing.s,
    bottom: Dp = Spacing.listBottom,
): PaddingValues {
    val dir = LocalLayoutDirection.current
    return PaddingValues(
        start = scaffold.calculateStartPadding(dir) + horizontal,
        end = scaffold.calculateEndPadding(dir) + horizontal,
        top = scaffold.calculateTopPadding() + top,
        bottom = scaffold.calculateBottomPadding() + bottom,
    )
}

/** [listPadding] without margins: for edge-to-edge grids. */
@Composable
@ReadOnlyComposable
fun edgePadding(scaffold: PaddingValues, bottom: Dp = 0.dp): PaddingValues = listPadding(scaffold, 0.dp, 0.dp, bottom)
