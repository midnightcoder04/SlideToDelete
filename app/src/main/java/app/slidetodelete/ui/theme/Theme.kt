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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext

/** The fixed accent hues (see [LightAccents] and [DarkAccents]). They stay the same with or without dynamic colour. */
enum class AccentTone { INDIGO, TEAL, AMBER, VIOLET, ROSE, GREEN, SLATE }

/**
 * One accent in the current theme: [color] for chart fills, figures and legend dots; [container] a soft tint of it
 * over the theme's surface container (badges, tinted cards); [onContainer] for text and icons on [container].
 */
@Immutable
data class Accent(val color: Color, val container: Color, val onContainer: Color, val fill: Color = color)

/**
 * Kinds of stored content and their accent. The one mapping used wherever storage is charted or labelled by kind
 * (Home ring, Storage map, Stats, Audio, Smart cleanup), so photos are the same colour on every screen.
 */
enum class StorageCategory(val tone: AccentTone) {
    PHOTOS(AccentTone.INDIGO),
    VIDEOS(AccentTone.TEAL),
    AUDIO(AccentTone.AMBER),
    DOCUMENTS(AccentTone.GREEN),
    ARCHIVES(AccentTone.VIOLET),
    APPS(AccentTone.ROSE),
    OTHER(AccentTone.SLATE),
}

/** The Home storage ring and its legend: one colour per share, [free] being the ring's track. */
@Immutable
data class StorageColors(val photos: Color, val videos: Color, val audio: Color, val other: Color, val free: Color)

/**
 * Colours with a meaning, on top of the Material roles. [destructive] is the one colour of anything that removes
 * data (buttons, selection of items that will be deleted, warnings); [keep] and [later] mark the other decisions.
 * The swipe card and badges drawn over photos use the fixed [SwipeDeleteColor] family instead, which reads on
 * any image. The accents ([accent], [category], [storage]) are fixed hues; only their containers blend into the
 * current (possibly dynamic) surface.
 */
@Immutable
data class AppColors(
    val destructive: Color,
    val onDestructive: Color,
    val destructiveContainer: Color,
    val onDestructiveContainer: Color,
    val keep: Color,
    val later: Color,
    val isDark: Boolean,
    val storage: StorageColors,
    /** The faintly indigo-tinted container of the Home storage card. */
    val heroContainer: Color,
    private val accents: List<Accent>,
) {
    fun accent(tone: AccentTone): Accent = accents[tone.ordinal]

    fun category(category: StorageCategory): Accent = accent(category.tone)

    /** The brand accent (indigo). */
    val brand: Accent get() = accent(AccentTone.INDIGO)

    /** The solid indigo brand card (same as the share card), whatever the system palette. */
    val brandCard: Color get() = brandContainer(isDark).first
    val onBrandCard: Color get() = brandContainer(isDark).second
}

/** [color] laid over [surface] at [alpha]: an opaque tint, so contrast can be measured against it. */
internal fun tint(color: Color, surface: Color, alpha: Float): Color = color.copy(alpha = alpha).compositeOver(surface)

/** The accent family for one tone on a light or dark scheme whose surface container is [surfaceContainer]. */
internal fun accentFor(tone: AccentTone, dark: Boolean, surfaceContainer: Color): Accent {
    val spec = (if (dark) DarkAccents else LightAccents).getValue(tone)
    val alpha = if (dark) ACCENT_CONTAINER_ALPHA_DARK else ACCENT_CONTAINER_ALPHA_LIGHT
    return Accent(spec.color, tint(spec.color, surfaceContainer, alpha), spec.onContainer, spec.fill)
}

/** The fixed brand container colours (the fallback scheme's primary-container family), whatever the theme. */
internal fun brandContainer(dark: Boolean): Pair<Color, Color> =
    if (dark) DarkColors.primaryContainer to DarkColors.onPrimaryContainer else LightColors.primaryContainer to LightColors.onPrimaryContainer

/** The fixed brand primary for the light or dark theme. */
internal fun brandPrimary(dark: Boolean): Color = if (dark) DarkColors.primary else LightColors.primary

internal fun appColorsFor(scheme: ColorScheme): AppColors {
    val dark = scheme.surface.luminance() < 0.5f
    val accents = AccentTone.entries.map { accentFor(it, dark, scheme.surfaceContainer) }
    fun cat(c: StorageCategory) = accents[c.tone.ordinal].fill
    return AppColors(
        destructive = scheme.error,
        onDestructive = scheme.onError,
        destructiveContainer = scheme.errorContainer,
        onDestructiveContainer = scheme.onErrorContainer,
        keep = SwipeKeepColor,
        later = SwipeLaterColor,
        isDark = dark,
        storage = StorageColors(
            photos = cat(StorageCategory.PHOTOS),
            videos = cat(StorageCategory.VIDEOS),
            audio = cat(StorageCategory.AUDIO),
            other = cat(StorageCategory.OTHER),
            free = scheme.outlineVariant,
        ),
        heroContainer = tint(
            accents[AccentTone.INDIGO.ordinal].color,
            scheme.surfaceContainerLow,
            if (dark) HERO_TINT_ALPHA_DARK else HERO_TINT_ALPHA_LIGHT,
        ),
        accents = accents,
    )
}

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
