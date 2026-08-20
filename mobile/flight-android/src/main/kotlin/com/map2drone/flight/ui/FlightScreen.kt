package com.map2drone.flight.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.FlightUiState
import com.map2drone.flight.map.MapState
import com.map2drone.flight.session.DisplayPhase
import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.rtk.RtkStatus
import com.map2drone.m2d.safety.SafetyState

/** Callbacks for the flight controls. All route through the FlightController. */
data class FlightCallbacks(
    val onStart: () -> Unit = {},
    val onPause: () -> Unit = {},
    val onResume: () -> Unit = {},
    val onAbort: () -> Unit = {},
    val onRth: () -> Unit = {},
)

@Composable
fun FlightScreen(
    state: FlightUiState,
    onOpenMission: () -> Unit,
    onBack: () -> Unit = {},
    onDismissError: () -> Unit = {},
    callbacks: FlightCallbacks = FlightCallbacks(),
) {
    val session = state.session
    var showSummary by remember { mutableStateOf(false) }
    LaunchedEffect(state.session.summary) {
        if (state.session.summary != null) showSummary = true
    }
    val map = MapState.of(
        waypoints = state.waypoints,
        home = state.home,
        position = session.aircraftPosition,
        currentWaypointIndex = session.currentWaypointIndex,
        nextWaypointIndex = session.nextWaypointIndex,
        headingDeg = session.headingDeg,
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
    ) {
        Header(state = state, onOpenMission = onOpenMission, onBack = onBack)
        Spacer(Modifier.height(8.dp))
        StatusChips(state = state)
        Spacer(Modifier.height(8.dp))

        if (!state.missionLoaded) {
            EmptyMissionBox(onOpenMission = onOpenMission)
        } else {
            MissionMap(
                map = map,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .background(Color(0xFF0E1114), RoundedCornerShape(12.dp)),
            )
            Spacer(Modifier.height(8.dp))
            SafetyBanner(state = state)
            Spacer(Modifier.height(8.dp))
            TelemetryGrid(state = state)
            Spacer(Modifier.height(8.dp))
            MissionStatusRow(state = state)
            Spacer(Modifier.height(10.dp))
            ControlsRow(state = state, callbacks = callbacks)
        }
    }

    state.error?.let { ErrorDialog(message = it, onDismiss = onDismissError) }

    if (showSummary) {
        SummaryDialog(
            state = state,
            onDismiss = { showSummary = false },
        )
    }
}

// ── Header ────────────────────────────────────────────────────────────────

@Composable
private fun Header(state: FlightUiState, onOpenMission: () -> Unit, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text("Back") }
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    "MAP2DRONE FLIGHT",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    if (state.missionLoaded) {
                        "${state.missionName} · v${state.missionVersion} · ${state.waypointCount} wp"
                    } else {
                        "No mission loaded"
                    },
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                    fontSize = 12.sp,
                )
            }
        }
        OutlinedButton(onClick = onOpenMission) {
            Text("Open .m2d")
        }
    }
}

// ── Status chips ──────────────────────────────────────────────────────────

@Composable
private fun StatusChips(state: FlightUiState) {
    val telemetry = state.session.telemetry
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("Aircraft", state.aircraftType?.name ?: "—")
        Chip(
            "GPS",
            gpsColor(telemetry?.gpsStatus),
            telemetry?.gpsStatus?.name ?: "NONE",
        )
        Chip(
            "RTK",
            rtkColor(telemetry?.rtk?.status),
            telemetry?.rtk?.status?.name ?: "NONE",
        )
        Chip(
            "BATTERY",
            batteryColor(telemetry?.batteryPercent),
            telemetry?.let { "${it.batteryPercent.toInt()}%" } ?: "—",
        )
    }
}

@Composable
private fun Chip(label: String, color: Color, value: String) {
    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(8.dp)
                    .height(8.dp)
                    .background(color, RoundedCornerShape(4.dp)),
            )
            Spacer(Modifier.width(6.dp))
            Text("$label: $value", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun Chip(label: String, value: String) {
    Chip(label, Color(0xFF7F8C99), value)
}

private fun gpsColor(status: GpsStatus?): Color = when (status) {
    GpsStatus.RTK_FIXED, GpsStatus.FIXED -> Color(0xFF2ECC71)
    GpsStatus.SEARCH -> Color(0xFFF39C12)
    GpsStatus.NONE, null -> Color(0xFFE74C3C)
}

private fun rtkColor(status: RtkStatus?): Color = when (status) {
    RtkStatus.RTK_FIXED -> Color(0xFF2ECC71)
    RtkStatus.FLOAT -> Color(0xFFF39C12)
    RtkStatus.SINGLE, RtkStatus.NONE, null -> Color(0xFFE74C3C)
}

private fun batteryColor(percent: Double?): Color = when {
    percent == null -> Color(0xFF7F8C99)
    percent > 20.0 -> Color(0xFF2ECC71)
    percent > 10.0 -> Color(0xFFF39C12)
    else -> Color(0xFFE74C3C)
}

// ── Empty state ───────────────────────────────────────────────────────────

@Composable
private fun EmptyMissionBox(onOpenMission: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(320.dp)
            .background(Color(0xFF0E1114), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Open a mission to start flying", color = Color(0xFF8B98A5), fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            Button(onClick = onOpenMission) { Text("Select .m2d") }
        }
    }
}

// ── Safety banner ──────────────────────────────────────────────────────────

@Composable
private fun SafetyBanner(state: FlightUiState) {
    val s = state.session
    if (s.safetyState == SafetyState.NOMINAL) return
    val color = when (s.safetyState) {
        SafetyState.WARNING -> Color(0xFFF39C12)
        SafetyState.CRITICAL -> Color(0xFFE67E22)
        SafetyState.ABORT -> Color(0xFFE74C3C)
        SafetyState.NOMINAL -> Color(0xFF2ECC71)
    }
    Surface(color = color, shape = RoundedCornerShape(10.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(
                s.safetyState.name,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            )
            s.safetyMessages.take(3).forEach { message ->
                Text(message, color = Color.White.copy(alpha = 0.95f), fontSize = 12.sp)
            }
            if (s.safetyMessages.isEmpty()) {
                Text(s.safetyAction.name, color = Color.White.copy(alpha = 0.95f), fontSize = 12.sp)
            }
        }
    }
}

// ── Telemetry grid ─────────────────────────────────────────────────────────

@Composable
private fun TelemetryGrid(state: FlightUiState) {
    val session = state.session
    val t = session.telemetry
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MetricCell("ALT", t?.let { "${it.altitudeMslMeters.toInt()} m" } ?: "—", Modifier.weight(1f))
        MetricCell("SPEED", t?.let { "${it.groundSpeedMps.toStringAs(1)} m/s" } ?: "—", Modifier.weight(1f))
        MetricCell("DIST", "${session.distanceRemainingMeters.toInt()} m", Modifier.weight(1f))
        MetricCell("ETA", session.etaSeconds?.let { formatEta(it) } ?: "—", Modifier.weight(1f))
    }
}

@Composable
private fun MetricCell(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            Text(value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

// ── Mission status row ─────────────────────────────────────────────────────

@Composable
private fun MissionStatusRow(state: FlightUiState) {
    val session = state.session
    val wpLabel = session.currentWaypointIndex?.let { it + 1 } ?: 0
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "WP ${wpLabel} / ${state.waypointCount}",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "PHOTO ${session.photosCaptured}",
                fontSize = 13.sp,
                color = if (session.photosCaptured > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
            Text(
                "MISSION: ${session.phase.name}",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = phaseColor(session.displayPhase),
            )
        }
    }
    // Progress bar.
    Box(
        Modifier
            .fillMaxWidth()
            .height(6.dp)
            .background(Color(0xFF22303B), RoundedCornerShape(3.dp)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(session.progressPercent.toFloat() / 100f)
                .height(6.dp)
                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(3.dp)),
        )
    }
}

@Composable
private fun phaseColor(phase: DisplayPhase): Color = when (phase) {
    DisplayPhase.RUNNING -> Color(0xFF2ECC71)
    DisplayPhase.PAUSED -> Color(0xFFF39C12)
    DisplayPhase.COMPLETE -> Color(0xFF3B82F6)
    DisplayPhase.ABORTED -> Color(0xFFE74C3C)
    else -> MaterialTheme.colorScheme.onSurface
}

// ── Controls ───────────────────────────────────────────────────────────────

@Composable
private fun ControlsRow(state: FlightUiState, callbacks: FlightCallbacks) {
    val session = state.session
    val loaded = state.missionLoaded && !session.ended
    val running = session.running
    val paused = session.displayPhase == DisplayPhase.PAUSED
    val canStart = state.canStart && loaded && !running && !paused &&
        session.phase != com.map2drone.m2d.mission.MissionPhase.COMPLETE &&
        session.phase != com.map2drone.m2d.mission.MissionPhase.ABORTED
    val canStop = running || paused

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ControlButton("START", canStart, MaterialTheme.colorScheme.primary, callbacks.onStart, Modifier.weight(1f))
        ControlButton("PAUSE", running, Color(0xFFF39C12), callbacks.onPause, Modifier.weight(1f))
        ControlButton("RESUME", paused, Color(0xFF2ECC71), callbacks.onResume, Modifier.weight(1f))
        ControlButton("ABORT", canStop, Color(0xFFE74C3C), callbacks.onAbort, Modifier.weight(1f))
        ControlButton("RTH", canStop, Color(0xFF3B82F6), callbacks.onRth, Modifier.weight(1f))
    }
}

@Composable
private fun ControlButton(
    label: String,
    enabled: Boolean,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
        shape = RoundedCornerShape(10.dp),
    ) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

// ── Dialogs ────────────────────────────────────────────────────────────────

@Composable
private fun ErrorDialog(message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cannot load mission") },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}

@Composable
private fun SummaryDialog(state: FlightUiState, onDismiss: () -> Unit) {
    val summary = state.session.summary ?: return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (summary.completed) "Mission completed" else "Mission aborted")
        },
        text = {
            Column {
                Text("Duration: ${formatEta(summary.durationMs / 1000.0)}")
                Text("Distance flown: ${summary.distanceFlownMeters.toInt()} m")
                Text("Photos captured: ${summary.photosCaptured}")
                Text("Final battery: ${summary.finalBatteryPercent.toInt()}%")
                if (summary.safetyEvents.isNotEmpty()) {
                    Text("Safety events:", fontWeight = FontWeight.Bold)
                    summary.safetyEvents.take(3).forEach { Text(it, fontSize = 12.sp) }
                }
                summary.logSaved?.let {
                    Text("Log saved: $it", fontWeight = FontWeight.Bold)
                }
                summary.reason?.let { Text("Reason: $it") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}

// ── Format helpers ─────────────────────────────────────────────────────────

private fun formatEta(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val m = total / 60
    val s = total % 60
    return "%02d:%02d".format(m, s)
}