package app.slidetodelete.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Fallback palette for devices without dynamic colour (Android 11). Seed: indigo #3B5BDB.
internal val LightColors = lightColorScheme(
    primary = Color(0xFF3B5BDB),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDDE1FF),
    onPrimaryContainer = Color(0xFF001257),
    secondary = Color(0xFF5A5D72),
    secondaryContainer = Color(0xFFDFE1F9),
    tertiary = Color(0xFF76546E),
    tertiaryContainer = Color(0xFFFFD7F2),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFB8C3FF),
    onPrimary = Color(0xFF00218B),
    primaryContainer = Color(0xFF1C3FC2),
    onPrimaryContainer = Color(0xFFDDE1FF),
    secondary = Color(0xFFC3C5DD),
    secondaryContainer = Color(0xFF424659),
    tertiary = Color(0xFFE5BAD8),
    tertiaryContainer = Color(0xFF5D3C55),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
)

// Swipe decision colours, used on top of photos so they stay the same in light and dark themes.
internal val SwipeDeleteColor = Color(0xFFE53935)
internal val SwipeKeepColor = Color(0xFF43A047)
internal val SwipeLaterColor = Color(0xFF42A5F5)
