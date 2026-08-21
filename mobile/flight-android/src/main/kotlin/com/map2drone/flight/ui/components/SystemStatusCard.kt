package com.map2drone.flight.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/** One compact system metric shown inside [SystemStatusCard]. */
data class SystemMetric(
    val label: String,
    val value: String,
    val tone: StatusTone = StatusTone.NEUTRAL,
)

/**
 * Fase 14B.1 — system status card: aircraft name + connection state, then four
 * compact metric tiles (GNSS / RC / Battery / Status). Values are placeholders
 * until real runtime data is wired.
 */
@Composable
fun SystemStatusCard(
    aircraftName: String?,
    connected: Boolean?,
    metrics: List<SystemMetric>,
    modifier: Modifier = Modifier,
) {
    Map2DroneCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    aircraftName ?: "—",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = LocalMap2DroneColors.current.textPrimary,
                )
                Text(
                    "Aeronave",
                    fontSize = 11.sp,
                    color = LocalMap2DroneColors.current.textSecondary,
                )
            }
            StatusChip(
                label = connectedLabel(connected) ?: "—",
                tone = when (connected) {
                    true -> StatusTone.CONNECTED
                    false -> StatusTone.DISCONNECTED
                    null -> StatusTone.NEUTRAL
                },
            )
        }
        Spacer(Modifier.height(Dimens.spacingMd))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.spacingSm),
        ) {
            metrics.forEach { metric ->
                Column(
                    modifier = Modifier.weight(1f).padding(vertical = Dimens.spacingXs),
                    horizontalAlignment = Alignment.Start,
                ) {
                    Text(
                        metric.label.uppercase(),
                        fontSize = 10.sp,
                        color = LocalMap2DroneColors.current.textSecondary,
                    )
                    Text(
                        metric.value,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = statusColor(metric.tone, LocalMap2DroneColors.current),
                    )
                }
            }
        }
    }
}
