package com.map2drone.flight.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
 * Fase 14B.1 — telemetry/metric tile: a labelled value with a unit and optional
 * semantic tone, used across Home and (in 14B.2+) the Fly overlays.
 */
@Composable
fun TelemetryMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    tone: StatusTone = StatusTone.NEUTRAL,
) {
    val valueColor = statusColor(tone, LocalMap2DroneColors.current)
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                label.uppercase(),
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(Dimens.spacingXs))
            Text(value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = valueColor)
            if (unit != null) {
                Text(unit, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
            }
        }
    }
}
