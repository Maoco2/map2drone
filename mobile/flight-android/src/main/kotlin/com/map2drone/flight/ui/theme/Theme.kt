package com.map2drone.flight.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Dark-first palette for outdoor flight readability. Safety uses traffic-light
// colors: green nominal, amber warning, red critical/abort.
private val DarkColors = darkColorScheme(
    primary = Color(0xFF2ECC71),
    onPrimary = Color(0xFF06230F),
    secondary = Color(0xFF3B82F6),
    onSecondary = Color.White,
    tertiary = Color(0xFFF39C12),
    background = Color(0xFF0E1114),
    surface = Color(0xFF151A1F),
    onBackground = Color(0xFFE6EDF3),
    onSurface = Color(0xFFE6EDF3),
    error = Color(0xFFE74C3C),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1E8449),
    secondary = Color(0xFF2F6FED),
    tertiary = Color(0xFFD68910),
    background = Color(0xFFF2F5F7),
    surface = Color.White,
    error = Color(0xFFC0392B),
)

@Composable
fun Map2DroneFlightTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(colorScheme = colors, content = content)
}