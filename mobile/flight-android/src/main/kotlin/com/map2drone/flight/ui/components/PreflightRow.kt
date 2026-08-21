package com.map2drone.flight.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/** Fase 14C — preflight check states. */
enum class PreflightState {
    READY,
    WARNING,
    BLOCKED,
    NOT_APPLICABLE,
}

internal fun PreflightState.toTone(): StatusTone = when (this) {
    PreflightState.READY -> StatusTone.SUCCESS
    PreflightState.WARNING -> StatusTone.WARNING
    PreflightState.BLOCKED -> StatusTone.CRITICAL
    PreflightState.NOT_APPLICABLE -> StatusTone.NEUTRAL
}

private fun PreflightState.icon(): ImageVector = when (this) {
    PreflightState.READY -> Icons.Filled.CheckCircle
    PreflightState.WARNING -> Icons.Filled.Warning
    PreflightState.BLOCKED -> Icons.Filled.Close
    PreflightState.NOT_APPLICABLE -> Icons.Filled.Info
}

/**
 * Fase 14C — preflight check row: icon + name + detail + colored state chip.
 * Warnings are amber (not red); N/A is neutral gray/blue. Icon + text, not just
 * color.
 */
@Composable
fun PreflightRow(
    name: String,
    detail: String?,
    state: PreflightState,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMap2DroneColors.current
    val tone = state.toTone()
    val color = statusColor(tone, colors)
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = Dimens.spacingSm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            state.icon(),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(Dimens.spacingSm))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
            if (detail != null) {
                Text(detail, fontSize = 11.sp, color = colors.textSecondary)
            }
        }
        StatusChip(
            label = stateLabel(state),
            tone = tone,
            showDot = false,
        )
    }
}

private fun stateLabel(state: PreflightState): String = when (state) {
    PreflightState.READY -> "READY"
    PreflightState.WARNING -> "WARNING"
    PreflightState.BLOCKED -> "BLOCKED"
    PreflightState.NOT_APPLICABLE -> "N/A"
}
