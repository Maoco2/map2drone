package com.map2drone.flight.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.ui.theme.LocalMap2DroneColors
import com.map2drone.flight.ui.theme.Map2DroneColors

/**
 * Fase 14B — semantic status tones. Maps 1:1 to the semantic color tokens so a
 * single status never carries two meanings.
 */
enum class StatusTone {
    SUCCESS,
    WARNING,
    CRITICAL,
    INFO,
    CONNECTED,
    DISCONNECTED,
    ACTIVE_MISSION,
    NEUTRAL,
}

/** Pure mapping from a tone to its semantic color (testable on the JVM). */
fun statusColor(tone: StatusTone, colors: Map2DroneColors): Color = when (tone) {
    StatusTone.SUCCESS -> colors.success
    StatusTone.WARNING -> colors.warning
    StatusTone.CRITICAL -> colors.critical
    StatusTone.INFO -> colors.info
    StatusTone.CONNECTED -> colors.connected
    StatusTone.DISCONNECTED -> colors.disconnected
    StatusTone.ACTIVE_MISSION -> colors.activeMission
    StatusTone.NEUTRAL -> colors.disconnected
}

/** Status chip: colored dot + bold label on a tinted pill. */
@Composable
fun StatusChip(
    label: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    showDot: Boolean = true,
) {
    val colors = LocalMap2DroneColors.current
    val color = statusColor(tone, colors)
    val shape = RoundedCornerShape(8.dp)
    androidx.compose.material3.Surface(
        modifier = modifier,
        shape = shape,
        color = color.copy(alpha = 0.16f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showDot) {
                Box(
                    Modifier
                        .size(8.dp)
                        .background(color, RoundedCornerShape(4.dp)),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                label,
                color = color,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** Compact status dot (no label) for dense rows. */
@Composable
fun StatusDot(tone: StatusTone, modifier: Modifier = Modifier) {
    val color = statusColor(tone, LocalMap2DroneColors.current)
    Box(
        modifier
            .size(10.dp)
            .background(color, RoundedCornerShape(5.dp)),
    )
}
