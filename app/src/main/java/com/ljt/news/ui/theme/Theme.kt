package com.ljt.news.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * Warm paper, ink, and vermilion accent palette — light and dark.
 * Exposed as internal vals so ReaderScreen theme overrides stay consistent with the app shell.
 */
internal val NewsLightColors = lightColorScheme(
    primary = Color(0xFFB33A2B),           // vermilion accent
    onPrimary = Color(0xFFFFFBF7),
    primaryContainer = Color(0xFFF6DDD7),
    onPrimaryContainer = Color(0xFF4A140D),
    secondary = Color(0xFF5D544A),         // warm slate ink
    onSecondary = Color(0xFFFFFBF7),
    secondaryContainer = Color(0xFFECE5DA),
    onSecondaryContainer = Color(0xFF2B2620),
    tertiary = Color(0xFF8C4A27),
    onTertiary = Color(0xFFFFFBF7),
    tertiaryContainer = Color(0xFFF3E2CE),
    onTertiaryContainer = Color(0xFF3A1E0B),
    background = Color(0xFFF8F4EC),        // warm paper
    onBackground = Color(0xFF1F1C18),      // deep ink
    surface = Color(0xFFFCF9F3),           // bright paper card / bar
    onSurface = Color(0xFF1F1C18),
    surfaceVariant = Color(0xFFEFE9DE),    // warm paper recess
    onSurfaceVariant = Color(0xFF5C554B),  // muted ink
    surfaceContainerLowest = Color(0xFFFFFDF9),
    surfaceContainerLow = Color(0xFFF7F2E9),
    surfaceContainer = Color(0xFFF2ECE1),
    surfaceContainerHigh = Color(0xFFECE5D8),
    surfaceContainerHighest = Color(0xFFE5DDD0),
    outline = Color(0xFF8A8276),
    outlineVariant = Color(0xFFDCD4C7),
    error = Color(0xFFB3261E),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

internal val NewsSepiaColors = lightColorScheme(
    primary = Color(0xFFA33626),
    onPrimary = Color(0xFFFFFBF4),
    primaryContainer = Color(0xFFEDD5C6),
    onPrimaryContainer = Color(0xFF43160E),
    secondary = Color(0xFF5E5445),
    onSecondary = Color(0xFFFFFBF4),
    secondaryContainer = Color(0xFFE5DAC4),
    onSecondaryContainer = Color(0xFF2B241A),
    tertiary = Color(0xFF7D4B28),
    onTertiary = Color(0xFFFFFBF4),
    tertiaryContainer = Color(0xFFEBDBC3),
    onTertiaryContainer = Color(0xFF341E0E),
    background = Color(0xFFF3EBD8),        // eye-care warm parchment
    onBackground = Color(0xFF2A241B),
    surface = Color(0xFFF7F0E0),
    onSurface = Color(0xFF2A241B),
    surfaceVariant = Color(0xFFE7DEC9),
    onSurfaceVariant = Color(0xFF5E5445),
    surfaceContainerLowest = Color(0xFFFAF4E6),
    surfaceContainerLow = Color(0xFFF2EAD7),
    surfaceContainer = Color(0xFFECE3CF),
    surfaceContainerHigh = Color(0xFFE5DBC6),
    surfaceContainerHighest = Color(0xFFDFD4BD),
    outline = Color(0xFF867A68),
    outlineVariant = Color(0xFFD2C7B2),
    error = Color(0xFFB3261E),
    errorContainer = Color(0xFFF6D9D5),
    onErrorContainer = Color(0xFF410E0B),
)

internal val NewsDarkColors = darkColorScheme(
    primary = Color(0xFFE07668),           // muted vermilion for dark paper
    onPrimary = Color(0xFF3C0E08),
    primaryContainer = Color(0xFF5A2018),
    onPrimaryContainer = Color(0xFFFADAD4),
    secondary = Color(0xFFC5BCAE),
    onSecondary = Color(0xFF2E2923),
    secondaryContainer = Color(0xFF3A342D),
    onSecondaryContainer = Color(0xFFE6DED2),
    tertiary = Color(0xFFD8A47F),
    onTertiary = Color(0xFF3B210E),
    tertiaryContainer = Color(0xFF4B3220),
    onTertiaryContainer = Color(0xFFF5DFCE),
    background = Color(0xFF161412),        // warm charcoal ink
    onBackground = Color(0xFFEBE4D8),      // parchment text
    surface = Color(0xFF1D1A17),
    onSurface = Color(0xFFEBE4D8),
    surfaceVariant = Color(0xFF2B2621),
    onSurfaceVariant = Color(0xFFB5ACA0),
    surfaceContainerLowest = Color(0xFF12100E),
    surfaceContainerLow = Color(0xFF1D1A17),
    surfaceContainer = Color(0xFF23201C),
    surfaceContainerHigh = Color(0xFF2C2722),
    surfaceContainerHighest = Color(0xFF35302A),
    outline = Color(0xFF7D7469),
    outlineVariant = Color(0xFF3D3730),
    error = Color(0xFFF2B8B5),
    errorContainer = Color(0xFF601410),
    onErrorContainer = Color(0xFFF9DEDC),
)

@Composable
fun NewsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> NewsDarkColors
        else -> NewsLightColors
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}
