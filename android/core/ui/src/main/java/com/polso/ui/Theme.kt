package com.polso.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** Calm neutrals: near-black ink on a soft off-white (and the reverse at night). Colour is kept for meaning. */
val LightColors = lightColorScheme(
    primary = Color(0xFF0F1412), onPrimary = Color.White, primaryContainer = Color(0xFFE6EAE8), onPrimaryContainer = Color(0xFF0F1412),
    secondary = Color(0xFF5F6B66), onSecondary = Color.White, secondaryContainer = Color(0xFFE6EAE8), onSecondaryContainer = Color(0xFF0F1412),
    tertiary = Color(0xFF6553D6), onTertiary = Color.White, tertiaryContainer = Color(0xFFE9E5FF), onTertiaryContainer = Color(0xFF1A1452),
    background = Color(0xFFF6F7F6), onBackground = Color(0xFF0F1412), surface = Color(0xFFF6F7F6), onSurface = Color(0xFF0F1412),
    surfaceVariant = Color(0xFFE6EAE8), onSurfaceVariant = Color(0xFF5B6762), outline = Color(0xFF9AA39F), outlineVariant = Color(0xFFE3E6E4),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAFBFA), surfaceContainer = Color(0xFFF0F2F1),
    surfaceContainerHigh = Color(0xFFEAEDEB), surfaceContainerHighest = Color(0xFFE2E6E4),
)

val DarkColors = darkColorScheme(
    primary = Color(0xFFF1F4F2), onPrimary = Color(0xFF0F1412), primaryContainer = Color(0xFF2A302D), onPrimaryContainer = Color(0xFFF1F4F2),
    secondary = Color(0xFFA9B3AE), onSecondary = Color(0xFF0F1412), secondaryContainer = Color(0xFF2A302D), onSecondaryContainer = Color(0xFFF1F4F2),
    tertiary = Color(0xFFB4A8FF), onTertiary = Color(0xFF1A1452), tertiaryContainer = Color(0xFF332C6B), onTertiaryContainer = Color(0xFFE9E5FF),
    background = Color(0xFF0E1110), onBackground = Color(0xFFECEFED), surface = Color(0xFF0E1110), onSurface = Color(0xFFECEFED),
    surfaceVariant = Color(0xFF2A302D), onSurfaceVariant = Color(0xFFA3ACA8), outline = Color(0xFF6B7470), outlineVariant = Color(0xFF262B29),
    surfaceContainerLowest = Color(0xFF0A0C0B), surfaceContainerLow = Color(0xFF141817), surfaceContainer = Color(0xFF1A1E1D),
    surfaceContainerHigh = Color(0xFF232826), surfaceContainerHighest = Color(0xFF2C3230),
)

/**
 * Material 3 Expressive: springy motion and Polso's shape scale for every Material component.
 * Colours come from the wallpaper (Material You), like Pixel's own apps. Green, red and the coach's note colours stay fixed
 * everywhere, because they carry meaning. Polso's own calm neutrals ([LightColors], [DarkColors]) are kept for screenshots that
 * should not depend on a wallpaper.
 */
@Composable
fun PolsoTheme(dark: Boolean, wallpaper: Boolean = true, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme = when {
        wallpaper -> if (dark) androidx.compose.material3.dynamicDarkColorScheme(ctx) else androidx.compose.material3.dynamicLightColorScheme(ctx)
        else -> if (dark) DarkColors else LightColors
    }
    androidx.compose.material3.MaterialExpressiveTheme(
        colorScheme = scheme, typography = PolsoType, shapes = PolsoShapes,
        motionScheme = androidx.compose.material3.MotionScheme.expressive(), content = content,
    )
}
