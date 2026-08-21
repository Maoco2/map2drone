package com.map2drone.flight.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.ui.fly.FlyStatus
import com.map2drone.flight.ui.fly.statusLabel
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14D — compact mission progress card (overlay on the map): name, status,
 * progress %, waypoint current/total, distance, ETA and photos. Uses real
 * mission data; progress stays 0 in the PREPARED state (never simulated).
 */
@Composable
fun MissionProgressCard(
    missionName: String,
    status: FlyStatus,
    progressPercent: Double,
    waypointTotal: Int,
    currentWaypoint: Int?,
    distanceMeters: Double?,
    etaSeconds: Double?,
    photosCaptured: Int,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMap2DroneColors.current
    Map2DroneCard(modifier = modifier, elevated = true) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(missionName, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                Text(
                    "WP ${currentWaypoint?.let { it + 1 } ?: "—"} / $waypointTotal · ${distanceMeters?.let(::formatDistance) ?: "—"}",
                    fontSize = 11.sp,
                    color = colors.textSecondary,
                )
            }
            StatusChip(
                label = statusLabel(status),
                tone = when (status) {
                    FlyStatus.RUNNING -> StatusTone.SUCCESS
                    FlyStatus.PAUSED -> StatusTone.WARNING
                    FlyStatus.ABORTED -> StatusTone.CRITICAL
                    FlyStatus.COMPLETED -> StatusTone.INFO
                    else -> StatusTone.NEUTRAL
                },
                showDot = false,
            )
        }

        androidx.compose.foundation.layout.Spacer(Modifier.height(Dimens.spacingSm))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "$photosCaptured fotos",
                fontSize = 11.sp,
                color = colors.textSecondary,
            )
            etaSeconds?.let {
                Text(
                    "ETA ${formatDuration(it)}",
                    fontSize = 11.sp,
                    color = colors.textSecondary,
                )
            }
        }

        androidx.compose.foundation.layout.Spacer(Modifier.height(Dimens.spacingSm))

        // Progress bar (0 % until a real mission engine drives it).
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .background(colors.border, RoundedCornerShape(3.dp)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth((progressPercent / 100.0).toFloat().coerceIn(0f, 1f))
                    .height(6.dp)
                    .background(colors.brightGreen, RoundedCornerShape(3.dp)),
            )
        }
    }
}
