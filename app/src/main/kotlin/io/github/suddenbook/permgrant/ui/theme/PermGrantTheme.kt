package io.github.suddenbook.permgrant.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/** Applies the Material 3 theme with Android 13+ dynamic color support and tonal fallback schemes. */
@Composable
fun PermGrantTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && darkTheme -> dynamicDarkColorScheme(context)
        dynamicColor && !darkTheme -> dynamicLightColorScheme(context)
        darkTheme -> PermGrantColorSchemes.Dark
        else -> PermGrantColorSchemes.Light
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = PermGrantTypography,
        content = content,
    )
}
