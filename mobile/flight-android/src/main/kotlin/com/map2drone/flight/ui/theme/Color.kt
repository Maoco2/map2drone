package com.map2drone.flight.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Fase 14B.1 — semantic color tokens for the Map2Drone field UI, following the
 * approved visual reference: near-black navy background, dark-blue surfaces,
 * bright green primary/positive, cyan secondary, subtle borders, clean text.
 * Screen composables read these tokens; never hard-code hex values.
 */
data class Map2DroneColors(
    // Surfaces.
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val border: Color,
    // Text.
    val textPrimary: Color,
    val textSecondary: Color,
    // Brand.
    val primary: Color,
    val brightGreen: Color,
    val secondary: Color,
    // Status semantics.
    val success: Color,
    val warning: Color,
    val critical: Color,
    val info: Color,
    val connected: Color,
    val disconnected: Color,
    val activeMission: Color,
    val onActiveMission: Color,
    val telemetry: Color,
    // Mission map tokens.
    val mapRoutePending: Color,
    val mapRouteDone: Color,
    val mapWaypoint: Color,
    val mapWaypointCurrent: Color,
    val mapWaypointNext: Color,
    val mapAircraft: Color,
    val mapHome: Color,
    val mapGrid: Color,
    val mapBackground: Color,
)

/** Dark palette (primary field theme) per the approved reference. */
val DarkMap2DroneColors = Map2DroneColors(
    background = Color(0xFF06121D),
    surface = Color(0xFF0B1B29),
    surfaceElevated = Color(0xFF102433),
    border = Color(0xFF183448),
    textPrimary = Color(0xFFF4F7FA),
    textSecondary = Color(0xFF9BAAB7),
    primary = Color(0xFF24D66B),
    brightGreen = Color(0xFF65E32E),
    secondary = Color(0xFF1597EA),
    success = Color(0xFF24D66B),
    warning = Color(0xFFF5A623),
    critical = Color(0xFFE74C3C),
    info = Color(0xFF1597EA),
    connected = Color(0xFF24D66B),
    disconnected = Color(0xFF9BAAB7),
    activeMission = Color(0xFF24D66B),
    onActiveMission = Color(0xFF06121D),
    telemetry = Color(0xFFF4F7FA),
    mapRoutePending = Color(0xFF3E5566),
    mapRouteDone = Color(0xFF24D66B),
    mapWaypoint = Color(0xFFD6DEE6),
    mapWaypointCurrent = Color(0xFF1597EA),
    mapWaypointNext = Color(0xFF65E32E),
    mapAircraft = Color(0xFFF5A623),
    mapHome = Color(0xFFF4F7FA),
    mapGrid = Color(0xFF102433),
    mapBackground = Color(0xFF06121D),
)

/** Light palette (optional, not the field default). */
val LightMap2DroneColors = Map2DroneColors(
    background = Color(0xFFF2F5F7),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFEDF1F4),
    border = Color(0xFFD5DBE0),
    textPrimary = Color(0xFF1B2631),
    textSecondary = Color(0xFF5D6B79),
    primary = Color(0xFF16A34A),
    brightGreen = Color(0xFF4ADE80),
    secondary = Color(0xFF0F7FCC),
    success = Color(0xFF16A34A),
    warning = Color(0xFFD68910),
    critical = Color(0xFFC0392B),
    info = Color(0xFF0F7FCC),
    connected = Color(0xFF16A34A),
    disconnected = Color(0xFF8B98A5),
    activeMission = Color(0xFF16A34A),
    onActiveMission = Color.White,
    telemetry = Color(0xFF1B2631),
    mapRoutePending = Color(0xFF98A2AD),
    mapRouteDone = Color(0xFF16A34A),
    mapWaypoint = Color(0xFF6B7784),
    mapWaypointCurrent = Color(0xFF0F7FCC),
    mapWaypointNext = Color(0xFF4ADE80),
    mapAircraft = Color(0xFFD68910),
    mapHome = Color(0xFF17202A),
    mapGrid = Color(0xFFE5EAED),
    mapBackground = Color(0xFFF2F5F7),
)

/** Composition local so any composable can read the semantic palette. */
val LocalMap2DroneColors = staticCompositionLocalOf { DarkMap2DroneColors }
