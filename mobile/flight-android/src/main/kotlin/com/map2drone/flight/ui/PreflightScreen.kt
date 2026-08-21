package com.map2drone.flight.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.preflight.PreflightResult
import com.map2drone.flight.preflight.PreflightUiState
import com.map2drone.flight.preflight.friendlyDetail
import com.map2drone.flight.preflight.friendlyTitle
import com.map2drone.flight.preflight.overallLabel
import com.map2drone.flight.preflight.overallState
import com.map2drone.flight.preflight.toPreflightState
import com.map2drone.flight.ui.components.FlightActionButton
import com.map2drone.flight.ui.components.LoadingState
import com.map2drone.flight.ui.components.Map2DroneTopBar
import com.map2drone.flight.ui.components.PreflightRow
import com.map2drone.flight.ui.components.PreflightState
import com.map2drone.flight.ui.components.SecondaryButton
import com.map2drone.flight.ui.components.StatusChip
import com.map2drone.flight.ui.components.statusColor
import com.map2drone.flight.ui.components.toTone
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14C — Preflight Check as an operator decision screen: mission name, a
 * visual checklist of rows (icon + name + detail + state) and a sticky footer
 * with the overall verdict and the "Continuar a vuelo" CTA (which only navigates
 * to Fly; no real execution — REAL_MISSION_EXECUTION_NOT_ENABLED stays active).
 */
@Composable
fun PreflightScreen(
    state: PreflightUiState,
    onBack: () -> Unit,
    onRun: () -> Unit,
    onStart: () -> Unit,
) {
    val colors = LocalMap2DroneColors.current
    Column(Modifier.fillMaxSize()) {
        Map2DroneTopBar(title = "Preflight Check", onBack = onBack)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.spacingLg),
        ) {
            Spacer(Modifier.height(Dimens.spacingSm))
            Text(
                state.missionName.ifEmpty { "—" },
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
            )

            val result = state.result
            when {
                state.running -> {
                    Spacer(Modifier.height(Dimens.spacingLg))
                    LoadingState("Ejecutando verificación…")
                }
                result == null -> {
                    Spacer(Modifier.height(Dimens.spacingMd))
                    Text(
                        "Ejecuta la verificación para evaluar la misión y la aeronave.",
                        fontSize = 13.sp,
                        color = colors.textSecondary,
                    )
                    Spacer(Modifier.height(Dimens.spacingMd))
                    SecondaryButton("Ejecutar verificación", onRun, Modifier.fillMaxWidth())
                }
                else -> {
                    val overall = result.overallState()
                    Spacer(Modifier.height(Dimens.spacingMd))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusChip(
                            label = overallChipLabel(overall),
                            tone = overall.toTone(),
                            showDot = false,
                        )
                    }
                    Spacer(Modifier.height(Dimens.spacingLg))
                    result.checks.forEach { check ->
                        PreflightRow(
                            name = check.friendlyTitle(),
                            detail = check.friendlyDetail(),
                            state = check.status.toPreflightState(),
                        )
                    }
                    Spacer(Modifier.height(Dimens.spacingMd))
                    SecondaryButton("Volver a verificar", onRun, Modifier.fillMaxWidth())
                }
            }

            state.error?.let {
                Spacer(Modifier.height(Dimens.spacingSm))
                Text(it, fontSize = 12.sp, color = colors.critical)
            }
            Spacer(Modifier.height(Dimens.spacingLg))
        }

        state.result?.let { PreflightFooter(it, onStart) }
    }
}

@Composable
private fun PreflightFooter(result: PreflightResult, onStart: () -> Unit) {
    val colors = LocalMap2DroneColors.current
    val overall = result.overallState()
    val color = statusColor(overall.toTone(), colors)
    Surface(
        color = colors.surface,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Column(Modifier.padding(Dimens.spacingLg)) {
            Text(
                overallLabel(overall),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = color,
            )
            Spacer(Modifier.height(Dimens.spacingMd))
            FlightActionButton(
                text = "Continuar a vuelo",
                onClick = onStart,
                enabled = result.canStart,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            )
        }
    }
}

private fun overallChipLabel(state: PreflightState): String = when (state) {
    PreflightState.READY -> "Listo"
    PreflightState.WARNING -> "Advertencias"
    PreflightState.BLOCKED -> "Bloqueado"
    PreflightState.NOT_APPLICABLE -> "N/A"
}
