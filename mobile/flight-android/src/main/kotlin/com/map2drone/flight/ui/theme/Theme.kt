package com.map2drone.flight.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

// Dark-first palette per the approved 14B.1 reference: near-black navy background,
// dark-blue surfaces, bright green primary, cyan secondary, subtle borders.
private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF24D66B),
    onPrimary = Color(0xFF06121D),
    secondary = Color(0xFF1597EA),
    onSecondary = Color.White,
    tertiary = Color(0xFFF5A623),
    background = Color(0xFF06121D),
    surface = Color(0xFF0B1B29),
    surfaceVariant = Color(0xFF102433),
    onBackground = Color(0xFFF4F7FA),
    onSurface = Color(0xFFF4F7FA),
    onSurfaceVariant = Color(0xFF9BAAB7),
    error = Color(0xFFE74C3C),
    outline = Color(0xFF183448),
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF16A34A),
    secondary = Color(0xFF0F7FCC),
    tertiary = Color(0xFFD68910),
    background = Color(0xFFF2F5F7),
    surface = Color.White,
    surfaceVariant = Color(0xFFEDF1F4),
    onSurfaceVariant = Color(0xFF5D6B79),
    error = Color(0xFFC0392B),
)

/**
 * Fase 14B.1 — Dark is the primary field theme (default). The semantic palette
 * ([LocalMap2DroneColors]), typography and shapes are provided alongside the
 * Material color scheme.
 */
@Composable
fun Map2DroneFlightTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semantic = if (darkTheme) DarkMap2DroneColors else LightMap2DroneColors
    CompositionLocalProvider(
        LocalMap2DroneColors provides semantic,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Map2DroneTypography,
            shapes = Map2DroneShapes,
            content = content,
        )
    }
}
