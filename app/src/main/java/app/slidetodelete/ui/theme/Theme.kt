package app.slidetodelete.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * Colours with a meaning, on top of the Material roles. [destructive] is the one colour of anything that removes
 * data (buttons, selection of items that will be deleted, warnings); [keep] and [later] mark the other decisions.
 * The swipe card and badges drawn over photos use the fixed [SwipeDeleteColor] family instead, which reads on
 * any image.
 */
@Immutable
data class AppColors(
    val destructive: Color,
    val onDestructive: Color,
    val destructiveContainer: Color,
    val onDestructiveContainer: Color,
    val keep: Color,
    val later: Color,
)

private fun appColorsFor(scheme: ColorScheme) = AppColors(
    destructive = scheme.error,
    onDestructive = scheme.onError,
    destructiveContainer = scheme.errorContainer,
    onDestructiveContainer = scheme.onErrorContainer,
    keep = SwipeKeepColor,
    later = SwipeLaterColor,
)

private val LocalAppColors = staticCompositionLocalOf { appColorsFor(LightColors) }

/** Access as `MaterialTheme.appColors`. */
val MaterialTheme.appColors: AppColors
    @Composable
    @ReadOnlyComposable
    get() = LocalAppColors.current

/** Material 3 theme with dynamic colour on Android 12+ and a full static fallback palette otherwise. */
@Composable
fun SlideToDeleteTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }
    val appColors = remember(colorScheme) { appColorsFor(colorScheme) }
    CompositionLocalProvider(LocalAppColors provides appColors) {
        MaterialTheme(colorScheme = colorScheme, typography = AppTypography, shapes = AppShapes, content = content)
    }
}
