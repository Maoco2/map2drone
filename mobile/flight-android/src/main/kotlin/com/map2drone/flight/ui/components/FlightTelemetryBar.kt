package com.map2drone.flight.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14D — bottom telemetry strip: Velocidad | Altitud | Heading | GSD (and
 * optional distance to next waypoint). Only existing data; GSD comes from the
 * mission (not recomputed).
 */
@Composable
fun FlightTelemetryBar(
    groundSpeedMps: Double?,
    altitudeMeters: Double?,
    headingDeg: Double?,
    gsdCm: Double?,
    distanceToNextWp: Double? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMap2DroneColors.current
    Surface(color = colors.surface, modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = Dimens.spacingSm),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            TelemetryMetric("Velocidad", formatSpeedOrDash(groundSpeedMps))
            TelemetryMetric("Altitud", formatAltitudeOrDash(altitudeMeters))
            TelemetryMetric("Heading", formatHeadingOrDash(headingDeg))
            TelemetryMetric("GSD", formatGsdOrDash(gsdCm))
            if (distanceToNextWp != null) {
                TelemetryMetric("Al WP", formatDistance(distanceToNextWp))
            }
        }
    }
}

@Composable
private fun TelemetryMetric(label: String, value: String) {
    val colors = LocalMap2DroneColors.current
    androidx.compose.foundation.layout.Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        Text(label.uppercase(), fontSize = 9.sp, color = colors.textSecondary)
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
    }
}
