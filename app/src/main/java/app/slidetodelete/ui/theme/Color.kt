package app.slidetodelete.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Fallback palette for devices without dynamic colour (Android 11) or with it turned off. A full Material 3
// tonal scheme from the brand seed (indigo #3B5BDB): every role is set, including the surface containers, so no
// role falls back to the baseline purple. Neutral surfaces carry a faint blue tint.
internal val LightColors = lightColorScheme(
    primary = Color(0xFF3A57D5),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDDE1FF),
    onPrimaryContainer = Color(0xFF001258),
    inversePrimary = Color(0xFFB9C3FF),
    secondary = Color(0xFF585E72),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDDE1F9),
    onSecondaryContainer = Color(0xFF151B2C),
    tertiary = Color(0xFF006A62),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF9FF2E6),
    onTertiaryContainer = Color(0xFF00201D),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFAF8FF),
    onBackground = Color(0xFF1A1B21),
    surface = Color(0xFFFAF8FF),
    onSurface = Color(0xFF1A1B21),
    surfaceVariant = Color(0xFFE2E1EC),
    onSurfaceVariant = Color(0xFF45464F),
    surfaceTint = Color(0xFF3A57D5),
    inverseSurface = Color(0xFF2F3036),
    inverseOnSurface = Color(0xFFF1F0F7),
    outline = Color(0xFF767680),
    outlineVariant = Color(0xFFC6C5D0),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFAF8FF),
    surfaceDim = Color(0xFFDAD9E0),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F3FA),
    surfaceContainer = Color(0xFFEEEDF4),
    surfaceContainerHigh = Color(0xFFE8E7EF),
    surfaceContainerHighest = Color(0xFFE3E1E9),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFB9C3FF),
    onPrimary = Color(0xFF00218B),
    primaryContainer = Color(0xFF1D3EBC),
    onPrimaryContainer = Color(0xFFDDE1FF),
    inversePrimary = Color(0xFF3A57D5),
    secondary = Color(0xFFC1C5DD),
    onSecondary = Color(0xFF2A3042),
    secondaryContainer = Color(0xFF414659),
    onSecondaryContainer = Color(0xFFDDE1F9),
    tertiary = Color(0xFF83D5CA),
    onTertiary = Color(0xFF003733),
    tertiaryContainer = Color(0xFF00504A),
    onTertiaryContainer = Color(0xFF9FF2E6),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF121318),
    onBackground = Color(0xFFE3E1E9),
    surface = Color(0xFF121318),
    onSurface = Color(0xFFE3E1E9),
    surfaceVariant = Color(0xFF45464F),
    onSurfaceVariant = Color(0xFFC6C5D0),
    surfaceTint = Color(0xFFB9C3FF),
    inverseSurface = Color(0xFFE3E1E9),
    inverseOnSurface = Color(0xFF2F3036),
    outline = Color(0xFF90909A),
    outlineVariant = Color(0xFF45464F),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF38393F),
    surfaceDim = Color(0xFF121318),
    surfaceContainerLowest = Color(0xFF0D0E13),
    surfaceContainerLow = Color(0xFF1A1B21),
    surfaceContainer = Color(0xFF1E1F25),
    surfaceContainerHigh = Color(0xFF292A2F),
    surfaceContainerHighest = Color(0xFF34343A),
)

// Swipe decision colours, used on top of photos so they stay the same in light and dark themes and with any
// dynamic palette. Everywhere else the destructive colour is the theme's error role (see AppColors).
internal val SwipeDeleteColor = Color(0xFFE53935)
internal val SwipeKeepColor = Color(0xFF2E9D4F)
internal val SwipeLaterColor = Color(0xFF3D8BEB)

// The configurable swipe actions beyond delete, keep and later. Dark enough for white icons and labels on top.
internal val SwipeShareColor = Color(0xFF546E7A)
internal val SwipeFavoriteColor = Color(0xFFC2185B)
internal val SwipeAlbumColor = Color(0xFF6A4FB3)
internal val SwipeShrinkColor = Color(0xFF00796B)

/** A direction that does nothing for the current card (e.g. favourites on an audio file). */
internal val SwipeBlockedColor = Color(0xFF616161)

// Text and icons drawn straight on photos (the swipe card's info line, chips and buttons) are light on a dark scrim,
// the same in light and dark themes: a photo can be any colour, so the theme's surfaces say nothing about contrast.
val OnPhoto = Color.White
val PhotoScrim = Color.Black

/** Strength of the scrim at the bottom of the gradient under the swipe card's info line and buttons. */
const val PHOTO_SCRIM_ALPHA = 0.72f

/** Darkening over the blurred enlargement that fills the swipe card around a photo that does not fill it. */
const val PHOTO_BACKDROP_DIM_ALPHA = 0.45f

// Fixed accent hues for storage categories, tools and charts. They do not follow the dynamic palette, so a
// monochrome system palette never turns the charts grey. Light variants are for light surfaces, dark variants for
// dark surfaces; each pairs the accent (chart fills, figures, at least 4.5:1 on neutral surfaces) with a deep or pale
// shade of the same hue for text and icons on the tinted container (at least 4.5:1). AccentPaletteTest checks both
// against the fallback surfaces and against neutral grey dynamic surfaces.
// [fill] is the shade for large filled shapes (ring segments, bars, treemap tiles), which do not need text
// contrast: in light themes a brighter shade than [color] keeps charts from looking heavy (amber stays amber).
internal class AccentSpec(val color: Color, val onContainer: Color, val fill: Color = color)

internal val LightAccents: Map<AccentTone, AccentSpec> = mapOf(
    AccentTone.INDIGO to AccentSpec(Color(0xFF3A57D5), Color(0xFF10246E), Color(0xFF4C6EF5)),
    AccentTone.TEAL to AccentSpec(Color(0xFF006B5F), Color(0xFF00332D), Color(0xFF14A899)),
    AccentTone.AMBER to AccentSpec(Color(0xFF925000), Color(0xFF482500), Color(0xFFF08C00)),
    AccentTone.VIOLET to AccentSpec(Color(0xFF7440BA), Color(0xFF2E0E5C), Color(0xFF9066E8)),
    AccentTone.ROSE to AccentSpec(Color(0xFFB01E56), Color(0xFF4D0021), Color(0xFFE64980)),
    AccentTone.GREEN to AccentSpec(Color(0xFF28702C), Color(0xFF0D3311), Color(0xFF40A54A)),
    AccentTone.SLATE to AccentSpec(Color(0xFF4A626E), Color(0xFF1F2E36), Color(0xFF8496A2)),
)

internal val DarkAccents: Map<AccentTone, AccentSpec> = mapOf(
    AccentTone.INDIGO to AccentSpec(Color(0xFF9AA9FF), Color(0xFFDDE1FF)),
    AccentTone.TEAL to AccentSpec(Color(0xFF4DC1B3), Color(0xFFB4F1E9)),
    AccentTone.AMBER to AccentSpec(Color(0xFFFFB74D), Color(0xFFFFE0B2)),
    AccentTone.VIOLET to AccentSpec(Color(0xFFC9A2FF), Color(0xFFEBDCFF)),
    AccentTone.ROSE to AccentSpec(Color(0xFFFF8AB0), Color(0xFFFFD9E3)),
    AccentTone.GREEN to AccentSpec(Color(0xFF7FCB83), Color(0xFFC8EBC9)),
    AccentTone.SLATE to AccentSpec(Color(0xFFA3B6C0), Color(0xFFDCE6EB)),
)

/** How strongly an accent tints its container (blended into the theme's surfaceContainer). */
internal const val ACCENT_CONTAINER_ALPHA_LIGHT = 0.14f
internal const val ACCENT_CONTAINER_ALPHA_DARK = 0.22f

/** The fainter indigo tint of the Home storage card (blended into surfaceContainerLow). */
internal const val HERO_TINT_ALPHA_LIGHT = 0.07f
internal const val HERO_TINT_ALPHA_DARK = 0.10f

/** The extra confetti colour of the goal-reached burst, next to the theme's own colours. */
val ConfettiGold = Color(0xFFFFB300)

/** Backdrop of the audio swipe card (there is no picture to show), the same in light and dark themes. */
val AudioCardGradient = listOf(Color(0xFF2B2140), Color(0xFF101014))
