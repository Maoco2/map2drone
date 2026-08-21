package com.map2drone.flight.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.library.MissionDetail
import com.map2drone.flight.library.MissionIntegrity
import com.map2drone.flight.map.MapState
import com.map2drone.flight.ui.components.FlightActionButton
import com.map2drone.flight.ui.components.InfoRow
import com.map2drone.flight.ui.components.Map2DroneCard
import com.map2drone.flight.ui.components.Map2DroneTopBar
import com.map2drone.flight.ui.components.MissionTypeChip
import com.map2drone.flight.ui.components.SecondaryButton
import com.map2drone.flight.ui.components.StatusChip
import com.map2drone.flight.ui.components.StatusTone
import com.map2drone.flight.ui.components.formatAltitude
import com.map2drone.flight.ui.components.formatDistance
import com.map2drone.flight.ui.components.formatDuration
import com.map2drone.flight.ui.components.formatGsd
import com.map2drone.flight.ui.components.formatHeading
import com.map2drone.flight.ui.components.formatSpeed
import com.map2drone.flight.ui.components.missionTypeLabel
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14B.2 — mission detail following the approved reference: route preview on
 * top, name/type/status, then tabs Resumen | Waypoints | Parámetros, and a
 * "Volar" CTA (which only navigates to Preflight; no real execution).
 */
@Composable
fun MissionDetailScreen(
    detail: MissionDetail?,
    onBack: () -> Unit,
    onPreflight: () -> Unit,
    onRemove: () -> Unit,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val colors = LocalMap2DroneColors.current
    if (detail == null) {
        Column(Modifier.fillMaxSize().padding(horizontal = Dimens.spacingLg)) {
            Map2DroneTopBar(title = "Detalle de misión", onBack = onBack)
            Spacer(Modifier.height(Dimens.spacingLg))
            Text(
                "Misión no encontrada o no se puede leer",
                fontSize = 14.sp,
                color = colors.critical,
            )
        }
        return
    }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    val entry = detail.entry
    val coordinates = detail.waypoints.map { it.toCoordinate() }
    val preview = MapState.of(
        waypoints = coordinates,
        home = coordinates.firstOrNull(),
        position = null,
        currentWaypointIndex = null,
        nextWaypointIndex = null,
        headingDeg = null,
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.spacingLg),
    ) {
        Map2DroneTopBar(title = "Detalle de misión", onBack = onBack)

        MissionMap(
            map = preview,
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .clip(RoundedCornerShape(16.dp)),
        )

        Spacer(Modifier.height(Dimens.spacingMd))

        Text(entry.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)

        Spacer(Modifier.height(Dimens.spacingSm))
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.spacingSm)) {
            MissionTypeChip(missionTypeLabel(entry.missionType))
            StatusChip(
                label = entry.integrity.name,
                tone = integrityTone(entry.integrity),
                showDot = false,
            )
        }

        Spacer(Modifier.height(Dimens.spacingMd))

        TabRow(
            selectedTabIndex = tab,
            containerColor = colors.surface,
            contentColor = colors.brightGreen,
        ) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Resumen") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Waypoints") })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Parámetros") })
        }

        Spacer(Modifier.height(Dimens.spacingMd))

        when (tab) {
            0 -> SummaryTab(detail)
            1 -> WaypointsTab(detail)
            2 -> ParametersTab(detail)
        }

        Spacer(Modifier.height(Dimens.spacingLg))

        if (selected) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                StatusChip(
                    label = "Misión activa",
                    tone = StatusTone.ACTIVE_MISSION,
                    showDot = true,
                )
            }
            Spacer(Modifier.height(Dimens.spacingSm))
        } else {
            SecondaryButton(
                text = "Seleccionar misión",
                onClick = onSelect,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Dimens.spacingSm))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.spacingSm)) {
            SecondaryButton(
                text = "Eliminar",
                onClick = onRemove,
                modifier = Modifier.weight(1f),
            )
            FlightActionButton(
                text = "Volar",
                onClick = onPreflight,
                enabled = entry.integrity == MissionIntegrity.VALID,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(Dimens.spacingLg))
    }
}

@Composable
private fun SummaryTab(detail: MissionDetail) {
    Map2DroneCard {
        detailRow("Distancia", detail.distanceMeters?.let(::formatDistance))
        detailRow("Duración", detail.durationSeconds?.let(::formatDuration))
        detailRow("Waypoints", detail.waypoints.size.takeIf { it > 0 }?.let { "$it" })
        detailRow("Altitud", detail.altitudeMeters?.let(::formatAltitude))
        detailRow("GSD", detail.gsdCm?.let(::formatGsd))
        detailRow("Cámara", detail.cameraName)
        detailRow("Dron", detail.droneName)
        detailRow("Captura", captureModeLabel(detail.captureMode))
    }
}

@Composable
private fun WaypointsTab(detail: MissionDetail) {
    val colors = LocalMap2DroneColors.current
    if (detail.waypoints.isEmpty()) {
        Text(
            "Sin waypoints",
            fontSize = 13.sp,
            color = colors.textSecondary,
            modifier = Modifier.padding(vertical = Dimens.spacingLg),
        )
        return
    }
    Map2DroneCard {
        detail.waypoints.forEachIndexed { i, wp ->
            val speed = wp.speedMps.takeIf { it > 0.0 } ?: detail.speedMps
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = Dimens.spacingXs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "WP ${i + 1}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                )
                Text(
                    buildList {
                        add(formatAltitude(wp.altitudeMslMeters))
                        if (speed != null) add(formatSpeed(speed))
                        add(formatHeading(wp.headingDeg))
                        if (wp.isPhotoTrigger) add("Foto")
                    }.joinToString(" · "),
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun ParametersTab(detail: MissionDetail) {
    Map2DroneCard {
        detailRow("Altitud", detail.altitudeMeters?.let(::formatAltitude))
        detailRow("Velocidad", detail.speedMps?.let(::formatSpeed))
        detailRow("Captura", captureModeLabel(detail.captureMode))
        detailRow("Intervalo", detail.captureIntervalSeconds?.let { "$it s" })
        detailRow("Espaciado", detail.captureSpacingMeters?.let { "${it} m" })
        detailRow("Radio de giro", detail.turnRadiusMeters?.let { "${it} m" })
        detailRow("Dron", detail.droneName)
        detailRow("Cámara", detail.cameraName)
    }
}

@Composable
private fun detailRow(label: String, value: String?) {
    if (value != null) {
        InfoRow(label, value)
    }
}

private fun captureModeLabel(mode: String): String? = when (mode) {
    "TIME" -> "Tiempo"
    "DISTANCE" -> "Distancia"
    "NONE", "—", "" -> null
    else -> mode
}

private fun integrityTone(integrity: MissionIntegrity): StatusTone = when (integrity) {
    MissionIntegrity.VALID -> StatusTone.SUCCESS
    MissionIntegrity.UNSUPPORTED_VERSION -> StatusTone.WARNING
    else -> StatusTone.CRITICAL
}
