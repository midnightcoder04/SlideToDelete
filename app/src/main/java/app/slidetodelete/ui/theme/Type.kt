package app.slidetodelete.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * App type scale. Sizes are the Material 3 defaults (all in sp, so they follow the device font size); headlines
 * and titles are heavier and slightly tighter so numbers and screen titles read with confidence.
 */
internal val AppTypography: Typography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.02).em),
        displayMedium = base.displayMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.02).em),
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em),
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Tabular figures so counting-up numbers do not jitter sideways. */
private const val TABULAR = "tnum"

/** Big size figure of a hero ("12.4 GB"). */
val Typography.numberHero: TextStyle
    get() = displaySmall.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = TABULAR)

/** Size figure inside a card or stat tile. */
val Typography.numberLarge: TextStyle
    get() = headlineSmall.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = TABULAR)

/** Size figure in a row or a chip. */
val Typography.numberMedium: TextStyle
    get() = titleMedium.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = TABULAR)
