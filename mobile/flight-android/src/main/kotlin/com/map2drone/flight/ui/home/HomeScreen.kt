package com.map2drone.flight.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.live.AircraftLiveState
import com.map2drone.flight.ui.components.FlightActionButton
import com.map2drone.flight.ui.components.Map2DroneCard
import com.map2drone.flight.ui.components.Map2DroneLogo
import com.map2drone.flight.ui.components.MissionCard
import com.map2drone.flight.ui.components.MissionCardModel
import com.map2drone.flight.ui.components.SecondaryButton
import com.map2drone.flight.ui.components.SectionHeader
import com.map2drone.flight.ui.components.SystemMetric
import com.map2drone.flight.ui.components.SystemStatusCard
import com.map2drone.flight.ui.components.toSystemMetrics
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14E — operator home dashboard. System status derives from the same
 * SDK-agnostic [AircraftLiveState] source as Fly; missing data renders "—" and
 * never invents values.
 */
data class HomeState(
    val aircraftName: String? = null,
    val connected: Boolean? = null,
    val metrics: List<SystemMetric> = emptyList(),
    val mission: MissionCardModel? = null,
)

/** Fase 14E — combines the selected mission and live state into the home state. */
fun combineHomeState(mission: MissionCardModel?, live: AircraftLiveState): HomeState = HomeState(
    aircraftName = live.aircraftName,
    connected = live.connected,
    metrics = live.toSystemMetrics(),
    mission = mission,
)

@Composable
fun HomeScreen(
    state: HomeState = HomeState(),
    onFly: () -> Unit,
    onMissions: () -> Unit,
) {
    val colors = LocalMap2DroneColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.spacingLg),
    ) {
        Spacer(Modifier.height(Dimens.spacingLg))
        HomeHeader(state)

        Spacer(Modifier.height(Dimens.spacingLg))

        SectionHeader("Estado del sistema")
        SystemStatusCard(
            aircraftName = state.aircraftName,
            connected = state.connected,
            metrics = state.metrics,
        )

        Spacer(Modifier.height(Dimens.spacingLg))

        SectionHeader("Misión lista")
        val mission = state.mission
        if (mission == null) {
            EmptyMissionCard(onMissions)
        } else {
            MissionCard(model = mission, onClick = onMissions)
        }

        Spacer(Modifier.height(Dimens.spacingXl))

        if (state.mission != null) {
            FlightActionButton(
                text = "Volar",
                onClick = onFly,
                modifier = Modifier.fillMaxWidth().height(60.dp),
            )
        } else {
            SecondaryButton(
                text = "Volar",
                onClick = {},
                enabled = false,
                modifier = Modifier.fillMaxWidth().height(60.dp),
            )
        }
        Spacer(Modifier.height(Dimens.spacingLg))
    }
}

@Composable
private fun HomeHeader(state: HomeState) {
    val colors = LocalMap2DroneColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Map2DroneLogo(size = 30.dp)
        Spacer(Modifier.padding(start = 8.dp))
        Text(
            "map2drone",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
        )
        Spacer(Modifier.weight(1f))
        IconButton(onClick = {}) {
            Icon(
                Icons.Filled.Notifications,
                contentDescription = "Notificaciones",
                tint = colors.textSecondary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun EmptyMissionCard(onMissions: () -> Unit) {
    val colors = LocalMap2DroneColors.current
    Map2DroneCard {
        Text(
            "No hay misión preparada",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Importa o selecciona una misión .m2d para volar.",
            fontSize = 12.sp,
            color = colors.textSecondary,
        )
        Spacer(Modifier.height(Dimens.spacingMd))
        SecondaryButton("Seleccionar misión", onMissions)
    }
}
