package com.map2drone.flight.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14B.1 — mission type badge (Área / Corredor / Lineal). The raw `.m2d`
 * mission type is mapped to a friendly label by the caller (14B.2).
 */
@Composable
fun MissionTypeChip(
    label: String,
    modifier: Modifier = Modifier,
    tone: StatusTone = StatusTone.INFO,
) {
    val colors = LocalMap2DroneColors.current
    val color = statusColor(tone, colors)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f)),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = color,
        )
    }
}
