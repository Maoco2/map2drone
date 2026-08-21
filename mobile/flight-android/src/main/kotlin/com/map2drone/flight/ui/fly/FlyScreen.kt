package com.map2drone.flight.ui.fly

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.library.MissionSummary
import com.map2drone.flight.map.MapCamera
import com.map2drone.flight.map.MapProjection
import com.map2drone.flight.map.MapState
import com.map2drone.flight.map.fitProjection
import com.map2drone.flight.ui.MissionMap
import com.map2drone.flight.ui.components.CameraStatusCard
import com.map2drone.flight.ui.components.FlightControlBar
import com.map2drone.flight.ui.components.FlightTelemetryBar
import com.map2drone.flight.ui.components.FlightTopStatusBar
import com.map2drone.flight.ui.components.Map2DroneLogo
import com.map2drone.flight.ui.components.MapControlsOverlay
import com.map2drone.flight.ui.components.MissionProgressCard
import com.map2drone.flight.ui.components.SecondaryButton
import com.map2drone.flight.ui.responsive.WindowClass
import com.map2drone.flight.ui.responsive.windowClass
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14D/14E — Fly operation screen. Map dominant; responsive: COMPACT shows a
 * single column with overlays, MEDIUM/EXPANDED shows MAP | operational panel.
 * Same models/components feed both layouts. No real execution.
 */
@Composable
fun FlyScreen(
    state: FlyState,
    onMissions: () -> Unit,
) {
    BoxWithConstraints {
        val wc = windowClass(maxWidth.value)
        if (state.mission == null) {
            FlyNoMission(onMissions)
        } else {
            val mission = state.mission
            val mapState = MapState.of(
                waypoints = mission.waypoints,
                home = mission.waypoints.firstOrNull(),
                position = state.aircraftPosition,
                currentWaypointIndex = null,
                nextWaypointIndex = null,
                headingDeg = state.headingDeg,
            )
            var camera by remember { mutableStateOf(MapCamera()) }

            if (wc == WindowClass.COMPACT) {
                CompactFlyLayout(state, mission, mapState, camera, { camera = it })
            } else {
                WideFlyLayout(state, mission, mapState, camera, { camera = it })
            }
        }
    }
}

@Composable
private fun CompactFlyLayout(
    state: FlyState,
    mission: MissionSummary,
    mapState: MapState,
    camera: MapCamera,
    onCameraChange: (MapCamera) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        FlightTopStatusBar(state.gnss, state.rcConnected, state.batteryPercent, state.altitudeMeters, state.groundSpeedMps)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            MissionMap(mapState, camera, Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)))
            CameraStatusCard(
                detected = state.cameraDetected,
                mode = state.cameraMode,
                shooting = state.cameraShooting,
                intervalSeconds = mission.captureIntervalSeconds,
                storagePercent = state.storagePercent,
                gimbalPitchDeg = state.gimbalPitchDeg,
                modifier = Modifier.align(Alignment.TopEnd).padding(Dimens.spacingSm).width(190.dp),
            )
            MapControls(
                mapState = mapState,
                camera = camera,
                onCameraChange = onCameraChange,
                modifier = Modifier.align(Alignment.CenterEnd).padding(Dimens.spacingSm),
            )
            MissionProgressCard(
                missionName = mission.entry.name,
                status = flyStatus(mission),
                progressPercent = 0.0,
                waypointTotal = mission.waypoints.size,
                currentWaypoint = null,
                distanceMeters = mission.distanceMeters,
                etaSeconds = mission.durationSeconds,
                photosCaptured = 0,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(Dimens.spacingSm),
            )
        }
        FlightTelemetryBar(state.groundSpeedMps, state.altitudeMeters, state.headingDeg, mission.gsdCm)
        FlightControlBar(status = flyStatus(mission))
    }
}

@Composable
private fun WideFlyLayout(
    state: FlyState,
    mission: MissionSummary,
    mapState: MapState,
    camera: MapCamera,
    onCameraChange: (MapCamera) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        FlightTopStatusBar(state.gnss, state.rcConnected, state.batteryPercent, state.altitudeMeters, state.groundSpeedMps)
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.weight(1f).fillMaxSize()) {
                MissionMap(mapState, camera, Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)))
                MapControls(
                    mapState = mapState,
                    camera = camera,
                    onCameraChange = onCameraChange,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(Dimens.spacingSm),
                )
            }
            Column(
                modifier = Modifier
                    .width(320.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(Dimens.spacingMd),
            ) {
                MissionProgressCard(
                    missionName = mission.entry.name,
                    status = flyStatus(mission),
                    progressPercent = 0.0,
                    waypointTotal = mission.waypoints.size,
                    currentWaypoint = null,
                    distanceMeters = mission.distanceMeters,
                    etaSeconds = mission.durationSeconds,
                    photosCaptured = 0,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Dimens.spacingMd))
                CameraStatusCard(
                    detected = state.cameraDetected,
                    mode = state.cameraMode,
                    shooting = state.cameraShooting,
                    intervalSeconds = mission.captureIntervalSeconds,
                    storagePercent = state.storagePercent,
                    gimbalPitchDeg = state.gimbalPitchDeg,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Dimens.spacingMd))
                FlightTelemetryBar(state.groundSpeedMps, state.altitudeMeters, state.headingDeg, mission.gsdCm)
                Spacer(Modifier.height(Dimens.spacingMd))
                FlightControlBar(status = flyStatus(mission))
            }
        }
    }
}

@Composable
private fun MapControls(
    mapState: MapState,
    camera: MapCamera,
    onCameraChange: (MapCamera) -> Unit,
    modifier: Modifier = Modifier,
) {
    val projection: MapProjection = mapState.fitProjection()
    MapControlsOverlay(
        onZoomIn = { onCameraChange(camera.zoomIn()) },
        onZoomOut = { onCameraChange(camera.zoomOut()) },
        onFit = { onCameraChange(camera.fit()) },
        onCenterHome = {
            mapState.home?.let { home ->
                val (nx, ny) = projection.project(home)
                onCameraChange(camera.centerOn(nx.toFloat(), ny.toFloat()))
            }
        },
        onNorth = {},
        modifier = modifier,
    )
}

@Composable
private fun FlyNoMission(onMissions: () -> Unit) {
    val colors = LocalMap2DroneColors.current
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = Dimens.spacingLg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(Dimens.spacingXxl))
        Map2DroneLogo(size = 88.dp)
        Spacer(Modifier.height(Dimens.spacingLg))
        Text(
            "Selecciona una misión",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
        )
        Spacer(Modifier.height(Dimens.spacingSm))
        Text(
            "Elige una misión y completa la verificación previa antes de volar.",
            fontSize = 13.sp,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = Dimens.spacingXl),
        )
        Spacer(Modifier.height(Dimens.spacingLg))
        SecondaryButton("Ver misiones", onMissions)
    }
}
