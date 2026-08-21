package com.map2drone.flight.ui.components

import java.util.Locale
import kotlin.math.roundToInt

/** Fase 14B.2 — shared formatting for mission metrics (operator UI, no monospace). */

/** Friendly Spanish label for the raw `.m2d` mission type. */
internal fun missionTypeLabel(raw: String?): String = when (raw?.lowercase(Locale.ROOT)) {
    "grid", "area" -> "Área"
    "linear_corridor", "corridor" -> "Corredor"
    "linear" -> "Lineal"
    else -> raw ?: "Misión"
}

internal fun formatDistance(m: Double): String =
    if (m >= 1000.0) String.format(Locale.US, "%.2f km", m / 1000.0)
    else String.format(Locale.US, "%.0f m", m)

internal fun formatDuration(s: Double): String =
    if (s < 60.0) String.format(Locale.US, "%.0f s", s)
    else String.format(Locale.US, "%d min", (s / 60.0).roundToInt())

internal fun formatGsd(cm: Double): String = String.format(Locale.US, "%.1f cm/px", cm)

internal fun formatAltitude(m: Double): String = String.format(Locale.US, "%.0f m", m)

internal fun formatSpeed(mps: Double): String = String.format(Locale.US, "%.1f m/s", mps)

internal fun formatHeading(deg: Double): String = String.format(Locale.US, "%.0f°", deg)

/** Null-safe metric formatting: missing data renders "—" (never invented). */
internal fun formatSpeedOrDash(mps: Double?): String = mps?.let(::formatSpeed) ?: "—"

internal fun formatAltitudeOrDash(m: Double?): String = m?.let(::formatAltitude) ?: "—"

internal fun formatGsdOrDash(cm: Double?): String = cm?.let(::formatGsd) ?: "—"

internal fun formatHeadingOrDash(deg: Double?): String = deg?.let(::formatHeading) ?: "—"
