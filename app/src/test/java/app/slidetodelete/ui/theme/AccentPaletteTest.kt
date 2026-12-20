package app.slidetodelete.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fixed accents must read on the fallback surfaces and on neutral grey dynamic surfaces (a monochrome system
 * palette), in light and dark: accents as chart fills and figures, the on-container shade as text and icons on the
 * tinted container.
 */
class AccentPaletteTest {

    private val lightSurfaces = listOf(
        LightColors.surface, LightColors.surfaceContainerLowest, LightColors.surfaceContainerLow,
        LightColors.surfaceContainer, LightColors.surfaceContainerHigh, LightColors.surfaceContainerHighest,
        grey(0xFFFFFFFF), grey(0xFFF5F5F5), grey(0xFFEEEEEE), grey(0xFFE8E8E8),
    )

    private val darkSurfaces = listOf(
        DarkColors.surface, DarkColors.surfaceContainerLowest, DarkColors.surfaceContainerLow,
        DarkColors.surfaceContainer, DarkColors.surfaceContainerHigh, DarkColors.surfaceContainerHighest,
        grey(0xFF121212), grey(0xFF1A1A1A), grey(0xFF1E1E1E), grey(0xFF2A2A2A),
    )

    private fun grey(argb: Long) = Color(argb)

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    private fun check(dark: Boolean, surfaces: List<Color>) {
        AccentTone.entries.forEach { tone ->
            surfaces.forEach { surface ->
                val accent = accentFor(tone, dark, surface)
                val where = "$tone dark=$dark on $surface"
                // Chart fills need 3:1; the accent is also used for figures, so hold it to text contrast.
                assertTrue("accent $where: ${contrast(accent.color, surface)}", contrast(accent.color, surface) >= 4.5f)
                assertTrue("onContainer $where: ${contrast(accent.onContainer, accent.container)}", contrast(accent.onContainer, accent.container) >= 4.5f)
                // Large figures in the accent on its own tinted container (offer card): large-text contrast.
                assertTrue("accent on container $where: ${contrast(accent.color, accent.container)}", contrast(accent.color, accent.container) >= 3f)
            }
        }
    }

    @Test fun lightAccentsReadOnLightSurfaces() = check(dark = false, lightSurfaces)

    @Test fun darkAccentsReadOnDarkSurfaces() = check(dark = true, darkSurfaces)

    @Test fun heroFigureReadsOnTheTintedStorageCard() {
        // The storage card tints surfaceContainerLow: the fallback one and the range of grey dynamic ones.
        val lightCards = listOf(LightColors.surfaceContainerLow, grey(0xFFFFFFFF), grey(0xFFF5F5F5), grey(0xFFEEEEEE))
        val darkCards = listOf(DarkColors.surfaceContainerLow) + darkSurfaces
        listOf(false to lightCards, true to darkCards).forEach { (dark, surfaces) ->
            val indigo = (if (dark) DarkAccents else LightAccents).getValue(AccentTone.INDIGO).color
            val alpha = if (dark) HERO_TINT_ALPHA_DARK else HERO_TINT_ALPHA_LIGHT
            surfaces.forEach { surface ->
                val hero = tint(indigo, surface, alpha)
                assertTrue("hero dark=$dark on $surface", contrast(indigo, hero) >= 4.5f)
            }
        }
    }

    @Test fun everyToneHasALightAndADarkVariant() {
        assertEquals(AccentTone.entries.toSet(), LightAccents.keys)
        assertEquals(AccentTone.entries.toSet(), DarkAccents.keys)
    }

    @Test fun storageCategoriesHaveDistinctColours() {
        assertEquals(StorageCategory.entries.size, StorageCategory.entries.map { it.tone }.toSet().size)
    }

    @Test fun appColorsFollowTheSchemeBrightness() {
        val light = appColorsFor(LightColors)
        val dark = appColorsFor(DarkColors)
        assertTrue(!light.isDark && dark.isDark)
        assertEquals(LightAccents.getValue(AccentTone.INDIGO).color, light.storage.photos)
        assertEquals(DarkAccents.getValue(AccentTone.TEAL).color, dark.storage.videos)
        assertEquals(light.category(StorageCategory.AUDIO).color, light.storage.audio)
    }
}
