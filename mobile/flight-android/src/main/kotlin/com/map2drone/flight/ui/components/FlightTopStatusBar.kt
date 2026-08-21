package com.map2drone.flight.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14D/14E — compact top status bar (GNSS / RC / Battery / Altitude / Speed).
 * Each metric shows a semantic dot + value; missing data renders "—" (never
 * invented). Sources come from [com.map2drone.flight.live.AircraftLiveState].
 */
@Composable
fun FlightTopStatusBar(
    gnss: String?,
    rcConnected: Boolean?,
    batteryPercent: Double?,
    altitudeMeters: Double?,
    groundSpeedMps: Double?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = Dimens.spacingLg, vertical = Dimens.spacingSm),
        horizontalArrangement = Arrangement.spacedBy(Dimens.spacingSm),
    ) {
        StatusMetric("GNSS", gnss ?: "—", if (gnss != null) StatusTone.SUCCESS else StatusTone.NEUTRAL, Modifier.weight(1f))
        StatusMetric("RC", rcLabel(rcConnected) ?: "—", rcTone(rcConnected), Modifier.weight(1f))
        StatusMetric("BAT", batteryPercent?.let { "${it.toInt()}%" } ?: "—", batteryTone(batteryPercent), Modifier.weight(1f))
        StatusMetric("ALT", formatAltitudeOrDash(altitudeMeters), StatusTone.NEUTRAL, Modifier.weight(1f))
        StatusMetric("VEL", formatSpeedOrDash(groundSpeedMps), StatusTone.NEUTRAL, Modifier.weight(1f))
    }
}

@Composable
private fun StatusMetric(
    label: String,
    value: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
) {
    val color = statusColor(tone, LocalMap2DroneColors.current)
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(tone)
            Spacer(Modifier.width(4.dp))
            Text(
                label,
                fontSize = 9.sp,
                color = LocalMap2DroneColors.current.textSecondary,
            )
        }
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = color)
    }
}
