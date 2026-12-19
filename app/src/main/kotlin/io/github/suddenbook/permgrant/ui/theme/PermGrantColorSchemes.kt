package io.github.suddenbook.permgrant.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Defines fallback Google Material 3 tonal color schemes used when dynamic color is disabled.
 */
object PermGrantColorSchemes {
    /** Material 3 light color scheme built around deep teal primary and neutral slate surfaces. */
    val Light: ColorScheme = lightColorScheme(
        primary = Color(0xFF006A60),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFF9EF2E4),
        onPrimaryContainer = Color(0xFF00201C),
        secondary = Color(0xFF4A635F),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFCCE8E2),
        onSecondaryContainer = Color(0xFF05201C),
        tertiary = Color(0xFF456179),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFCBE5FF),
        onTertiaryContainer = Color(0xFF001D32),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        background = Color(0xFFF5FBF8),
        onBackground = Color(0xFF171D1C),
        surface = Color(0xFFF5FBF8),
        onSurface = Color(0xFF171D1C),
        surfaceVariant = Color(0xFFDAE5E1),
        onSurfaceVariant = Color(0xFF3F4946),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFEFF5F2),
        surfaceContainer = Color(0xFFE9EFEC),
        surfaceContainerHigh = Color(0xFFE3EAE7),
        surfaceContainerHighest = Color(0xFFDDE4E1),
        outline = Color(0xFF6F7976),
        outlineVariant = Color(0xFFBEC9C5),
    )

    /** Material 3 dark color scheme built around luminous teal primary and deep slate surfaces. */
    val Dark: ColorScheme = darkColorScheme(
        primary = Color(0xFF82D5C8),
        onPrimary = Color(0xFF003731),
        primaryContainer = Color(0xFF005048),
        onPrimaryContainer = Color(0xFF9EF2E4),
        secondary = Color(0xFFB1CCC6),
        onSecondary = Color(0xFF1C3531),
        secondaryContainer = Color(0xFF334B47),
        onSecondaryContainer = Color(0xFFCCE8E2),
        tertiary = Color(0xFFADC9E5),
        onTertiary = Color(0xFF143349),
        tertiaryContainer = Color(0xFF2D4960),
        onTertiaryContainer = Color(0xFFCBE5FF),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        background = Color(0xFF0E1514),
        onBackground = Color(0xFFDDE4E1),
        surface = Color(0xFF0E1514),
        onSurface = Color(0xFFDDE4E1),
        surfaceVariant = Color(0xFF3F4946),
        onSurfaceVariant = Color(0xFFBEC9C5),
        surfaceContainerLowest = Color(0xFF090F0E),
        surfaceContainerLow = Color(0xFF171D1C),
        surfaceContainer = Color(0xFF1B2120),
        surfaceContainerHigh = Color(0xFF252B2A),
        surfaceContainerHighest = Color(0xFF303635),
        outline = Color(0xFF899390),
        outlineVariant = Color(0xFF3F4946),
    )
}
