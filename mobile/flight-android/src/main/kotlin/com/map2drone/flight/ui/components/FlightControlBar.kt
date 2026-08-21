package com.map2drone.flight.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.map2drone.flight.ui.fly.FlyStatus
import com.map2drone.flight.ui.fly.canControl
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14D — flight control bar: Pausar (secondary) + Detener (critical). Both
 * are disabled under the REAL_MISSION_EXECUTION_NOT_ENABLED gate (no real
 * commands, no MissionEngine); they become actionable only when a real engine
 * drives a RUNNING/PAUSED state.
 */
@Composable
fun FlightControlBar(
    status: FlyStatus,
    onPause: () -> Unit = {},
    onStop: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = LocalMap2DroneColors.current
    Surface(color = colors.surface, modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(Dimens.spacingMd),
            horizontalArrangement = Arrangement.spacedBy(Dimens.spacingMd),
        ) {
            SecondaryButton(
                text = "Pausar",
                onClick = onPause,
                enabled = canControl(status),
                modifier = Modifier.weight(1f),
            )
            CriticalActionButton(
                text = "Detener",
                onClick = onStop,
                enabled = canControl(status),
                modifier = Modifier.weight(1f),
            )
        }
    }
}
