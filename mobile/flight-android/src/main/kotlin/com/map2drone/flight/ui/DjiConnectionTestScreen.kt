package com.map2drone.flight.ui

import androidx.compose.foundation.background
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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.dji.bridge.DjiStubCapability
import com.map2drone.dji.bridge.DjiStubCapabilityProbe
import com.map2drone.flight.platform.ConnectionTestUiState
import com.map2drone.flight.platform.VirtualStickCommandUiState
import com.map2drone.flight.platform.VirtualStickUiState
import com.map2drone.m2d.aircraft.AircraftCapabilities
import com.map2drone.m2d.gimbal.GimbalSnapshot
import com.map2drone.m2d.rtk.RtkSnapshot

/** DJI CONNECTION TEST screen: live SDK/registration/RC/aircraft/telemetry readouts. */
@Composable
fun DjiConnectionTestScreen(
    state: ConnectionTestUiState,
    busy: Boolean,
    logPath: String?,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onRefreshHome: () -> Unit,
    onProbeCapabilities: () -> Unit,
    onCheckVirtualStick: () -> Unit,
    onEnableVirtualStick: () -> Unit,
    onDisableVirtualStick: () -> Unit,
    onStartCommandTest: () -> Unit,
    onStartScript: () -> Unit,
    onStopCommandTest: () -> Unit,
    onSimulateHeartbeatLoss: () -> Unit,
    onEmergencyVirtualStick: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
    ) {
        TopBar(title = "DJI CONNECTION TEST", onBack = onBack)
        Spacer(Modifier.height(8.dp))
        if (state.isSimulator) {
            InfoCard(title = "Platform", rows = listOf("Simulator" to "No DJI SDK linked"))
        } else {
            Row(Modifier.padding(vertical = 4.dp)) {
                Button(onClick = onConnect, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text(if (busy) "Connecting…" else "Connect")
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = onDisconnect, modifier = Modifier.weight(1f)) {
                    Text("Disconnect")
                }
            }
            InfoCard(
                title = "SDK",
                rows = listOf(
                    "Registered" to status(state.sdkRegistered),
                    "Load state" to state.sdkLoadState.name,
                    "Phase" to state.phaseLabel,
                    "Message" to (state.phaseMessage ?: "—"),
                    "Generation" to (state.sdkGeneration ?: "—"),
                ),
            )
            state.sdkLoadError?.let { err ->
                InfoCard(
                    title = "SDK LOAD ERROR",
                    rows = listOf(
                        "Code" to err.code,
                        "Detail" to err.message,
                    ),
                )
            }
            InfoCard(
                title = "Connection",
                rows = listOf(
                    "State" to state.connectionLabel,
                    "RC" to status(state.rcConnected),
                    "Product" to (state.productName ?: "—"),
                    "Model" to (state.productModel ?: "—"),
                    "Firmware" to (state.firmwareVersion ?: "—"),
                ),
            )
            InfoCard(
                title = "GNSS",
                rows = listOf(
                    "Satellites" to (state.satelliteCount?.toString() ?: "—"),
                    "Status" to (state.telemetry?.gpsStatus?.name ?: "—"),
                ),
            )
            Row(Modifier.padding(vertical = 4.dp)) {
                InfoCard(
                    title = "Home point",
                    rows = homeRows(state),
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = onRefreshHome, modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                    Text("Refresh")
                }
            }
        }
        state.lastError?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                "Error: $it",
                color = Color(0xFFE74C3C),
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
        Spacer(Modifier.height(8.dp))
        InfoCard(title = "Telemetry", rows = telemetryRows(state))
        InfoCard(
            title = "Camera",
            rows = listOf(
                "Detected" to status(state.cameraDetected),
                "State" to (state.cameraState?.name ?: "—"),
            ),
        )
        InfoCard(title = "Gimbal", rows = gimbalRows(state.gimbal))
        InfoCard(title = "RTK", rows = rtkRows(state.rtk))
        InfoCard(title = "Capabilities", rows = capabilityRows(state.capabilities))
        if (!state.isSimulator) {
            CapabilityProbeCard(state.capabilityProbe)
            OutlinedButton(
                onClick = onProbeCapabilities,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Text("Probe read-only")
            }
            VirtualStickSection(
                vs = state.virtualStick,
                connected = state.connectionLabel == "CONNECTED",
                armed = state.telemetry?.isArmed == true,
                busy = busy,
                onCheck = onCheckVirtualStick,
                onEnable = onEnableVirtualStick,
                onDisable = onDisableVirtualStick,
            )
            VirtualStickCommandSection(
                vc = state.virtualStickCommand,
                vsEnabled = state.virtualStick.enabled == true,
                connected = state.connectionLabel == "CONNECTED",
                armed = state.telemetry?.isArmed == true,
                busy = busy,
                onStart = onStartCommandTest,
                onStartScript = onStartScript,
                onStop = onStopCommandTest,
                onSimulateHeartbeatLoss = onSimulateHeartbeatLoss,
                onEmergency = onEmergencyVirtualStick,
            )
        }
        logPath?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                "Diagnostic log saved:\n$it",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            )
        }
    }
}

@Composable
private fun InfoCard(
    title: String,
    rows: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(4.dp))
            rows.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        "$k: ",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        v,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

private fun status(flag: Boolean): String = if (flag) "YES" else "NO"

private fun homeRows(state: ConnectionTestUiState): List<Pair<String, String>> {
    val h = state.homePoint ?: return listOf("Position" to "—")
    return listOf(
        "Latitude" to "%.6f".format(h.latitude),
        "Longitude" to "%.6f".format(h.longitude),
    )
}

private fun telemetryRows(state: ConnectionTestUiState): List<Pair<String, String>> {
    val t = state.telemetry ?: return listOf("Position" to "no telemetry yet")
    return listOf(
        "Latitude" to "%.6f".format(t.latitude),
        "Longitude" to "%.6f".format(t.longitude),
        "Altitude (MSL)" to "%.1f m".format(t.altitudeMslMeters),
        "Heading" to "%.1f°".format(t.headingDeg),
        "Pitch" to (state.aircraftPitchDeg?.let { "%.1f°".format(it) } ?: "—"),
        "Roll" to (state.aircraftRollDeg?.let { "%.1f°".format(it) } ?: "—"),
        "Ground speed" to "%.1f m/s".format(t.groundSpeedMps),
        "Battery" to "%.0f%%".format(t.batteryPercent),
        "GPS" to t.gpsStatus.name,
        "Armed" to t.isArmed.toString(),
        "Mode" to t.mode,
    )
}

private fun gimbalRows(gimbal: GimbalSnapshot?): List<Pair<String, String>> {
    if (gimbal == null) return listOf("Attitude" to "—")
    return listOf(
        "Pitch" to "%.1f°".format(gimbal.pitchDeg),
        "Yaw" to "%.1f°".format(gimbal.yawDeg),
        "Roll" to "%.1f°".format(gimbal.rollDeg),
    )
}

private fun rtkRows(rtk: RtkSnapshot?): List<Pair<String, String>> {
    if (rtk == null) return listOf("Status" to "N/A (unsupported on Air 2S)")
    return listOf(
        "Status" to rtk.status.name,
        "Accuracy" to (rtk.accuracyCm?.let { "%.1f cm".format(it) } ?: "—"),
    )
}

private fun capabilityRows(cap: AircraftCapabilities?): List<Pair<String, String>> {
    if (cap == null) return listOf("None" to "no product connected")
    return listOf(
        "Mission execution" to cap.supportsMissionExecution.toString(),
        "Virtual stick" to cap.supportsVirtualStick.toString(),
        "RTK" to cap.supportsRtk.toString(),
        "Time-interval capture" to cap.supportsTimeIntervalCapture.toString(),
        "Distance-interval capture" to cap.supportsDistanceIntervalCapture.toString(),
        "Gimbal control" to cap.supportsGimbalControl.toString(),
        "Video" to cap.supportsVideo.toString(),
        "Max waypoints" to (cap.maxWaypointCount?.toString() ?: "unlimited"),
    )
}

/**
 * Fase 13C-A — pure rendering of the read-only capability probe results.
 * Testable on the JVM without Compose.
 */
internal fun capabilityProbeRows(probes: List<DjiStubCapabilityProbe>): List<Pair<String, String>> {
    if (probes.isEmpty()) return listOf("Status" to "not probed yet")
    return probes.map { p ->
        capabilityLabel(p.capability) to "${p.status.name} [${p.source.name}]"
    }
}

private fun capabilityLabel(capability: DjiStubCapability): String = when (capability) {
    DjiStubCapability.VIRTUAL_STICK_AVAILABLE -> "Virtual Stick available"
    DjiStubCapability.VIRTUAL_STICK_ENABLED -> "Virtual Stick enabled"
    DjiStubCapability.WAYPOINT_1 -> "Waypoint 1.0"
    DjiStubCapability.WAYPOINT_2 -> "Waypoint 2.0"
    DjiStubCapability.TAKEOFF -> "Takeoff API"
    DjiStubCapability.LANDING -> "Landing API"
    DjiStubCapability.RTH -> "RTH API"
    DjiStubCapability.YAW_CONTROL -> "Yaw control"
    DjiStubCapability.HORIZONTAL_CONTROL -> "Horizontal control"
    DjiStubCapability.VERTICAL_CONTROL -> "Vertical control"
    DjiStubCapability.CAMERA_COMMAND -> "Camera command support"
    DjiStubCapability.TIME_INTERVAL_CAPTURE -> "Time interval support"
    DjiStubCapability.DISTANCE_INTERVAL_NATIVE -> "Distance interval native support"
    DjiStubCapability.GIMBAL_COMMAND -> "Gimbal command support"
}

/** Fase 13C-A — capability probe card: status/source per capability + SDK evidence. */
@Composable
private fun CapabilityProbeCard(probes: List<DjiStubCapabilityProbe>) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "FLIGHT CONTROL CAPABILITY PROBE",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(4.dp))
            if (probes.isEmpty()) {
                Text(
                    "No results yet — tap Probe (read-only)",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                )
            } else {
                probes.zip(capabilityProbeRows(probes)).forEach { (probe, row) ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            "${row.first}: ",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            row.second,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    Text(
                        "${probe.api}: ${probe.evidence}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        fontFamily = FontFamily.Monospace,
                    )
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

/**
 * Fase 13C-B — virtual-stick section: live state, precondition snapshot and the
 * three actions. Enable is additionally gated on the aircraft being on the
 * ground (motors off); the bridge enforces the same guard with
 * `VS_ENABLE_BLOCKED_FLYING`. Disable stays reachable while connected.
 */
@Composable
private fun VirtualStickSection(
    vs: VirtualStickUiState,
    connected: Boolean,
    armed: Boolean,
    busy: Boolean,
    onCheck: () -> Unit,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
) {
    val enabled = connected && !busy
    InfoCard(title = "VIRTUAL STICK", rows = virtualStickRows(vs))
    Row(Modifier.padding(vertical = 4.dp)) {
        OutlinedButton(onClick = onCheck, enabled = enabled, modifier = Modifier.weight(1f)) {
            Text("Check VS availability")
        }
    }
    Row(Modifier.padding(vertical = 4.dp)) {
        Button(onClick = onEnable, enabled = enabled && !armed, modifier = Modifier.weight(1f)) {
            Text("Enable Virtual Stick")
        }
        Spacer(Modifier.width(8.dp))
        Button(onClick = onDisable, enabled = enabled, modifier = Modifier.weight(1f)) {
            Text("Disable Virtual Stick")
        }
    }
    if (armed) {
        Text(
            "Enable blocked while motors are on (bridge guard: VS_ENABLE_BLOCKED_FLYING)",
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = Color(0xFFE74C3C),
        )
    }
}

/**
 * Fase 13C-B — pure row rendering of the virtual-stick state + last operation.
 * Testable on the JVM without Compose.
 */
internal fun virtualStickRows(vs: VirtualStickUiState): List<Pair<String, String>> {
    val rows = mutableListOf<Pair<String, String>>()
    rows += "Available" to boolLabel(vs.available)
    rows += "Enabled" to boolLabel(vs.enabled)
    rows += "Advanced" to boolLabel(vs.advancedEnabled)
    rows += "Roll/Pitch" to (vs.rollPitchMode ?: "—")
    rows += "Yaw" to (vs.yawMode ?: "—")
    rows += "Vertical" to (vs.verticalMode ?: "—")
    rows += "Coordinate" to (vs.coordinateSystem ?: "—")
    if (vs.lastAction != null) {
        rows += "Last action" to vs.lastAction
        rows += "Outcome" to (vs.lastOutcome ?: "—")
        rows += "Error code" to (vs.lastErrorCode?.toString() ?: "—")
        rows += "Error detail" to (vs.lastErrorDescription ?: "—")
        rows += "Anomaly" to (vs.anomaly ?: "—")
        rows += "Rollback" to vs.rollbackPerformed.toString()
    }
    return rows
}

private fun boolLabel(value: Boolean?): String = when (value) {
    true -> "YES"
    false -> "NO"
    null -> "—"
}

/**
 * Fase 13C-C — virtual-stick command stream section. Start requires VS enabled
 * (13C-B) and motors off; the emergency disable button stays reachable while
 * connected. The stream emits only ZERO-VELOCITY commands in this phase.
 */
@Composable
private fun VirtualStickCommandSection(
    vc: VirtualStickCommandUiState,
    vsEnabled: Boolean,
    connected: Boolean,
    armed: Boolean,
    busy: Boolean,
    onStart: () -> Unit,
    onStartScript: () -> Unit,
    onStop: () -> Unit,
    onSimulateHeartbeatLoss: () -> Unit,
    onEmergency: () -> Unit,
) {
    val streaming = vc.status == "CONFIGURING" || vc.status == "STREAMING"
    InfoCard(title = "VIRTUAL STICK COMMAND TEST", rows = virtualStickCommandRows(vc))
    Row(Modifier.padding(vertical = 4.dp)) {
        Button(
            onClick = onStart,
            enabled = connected && !busy && !streaming && vsEnabled && !armed,
            modifier = Modifier.weight(1f),
        ) {
            Text("Start stream (ZERO)")
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = onStop, enabled = connected && streaming, modifier = Modifier.weight(1f)) {
            Text("Stop stream")
        }
    }
    Row(Modifier.padding(vertical = 4.dp)) {
        Button(
            onClick = onStartScript,
            enabled = connected && !busy && !streaming && vsEnabled && !armed,
            modifier = Modifier.weight(1f),
        ) {
            Text("Start P1 script (motors off)")
        }
        Spacer(Modifier.width(8.dp))
        Button(onClick = onEmergency, enabled = connected, modifier = Modifier.weight(1f)) {
            Text("Emergency disable")
        }
    }
    Row(Modifier.padding(vertical = 4.dp)) {
        OutlinedButton(
            onClick = onSimulateHeartbeatLoss,
            enabled = connected && streaming,
            modifier = Modifier.weight(1f),
        ) {
            Text("Simulate heartbeat loss")
        }
    }
    if (!vsEnabled) {
        Text(
            "Start requires Virtual Stick ENABLED (enable it above first)",
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )
    }
}

/**
 * Fase 13C-C — pure row rendering of the command stream state + last result.
 * Testable on the JVM without Compose.
 */
internal fun virtualStickCommandRows(vc: VirtualStickCommandUiState): List<Pair<String, String>> {
    val rows = mutableListOf<Pair<String, String>>()
    rows += "Status" to vc.status
    rows += "Modes" to (vc.modes ?: "—")
    rows += "Sequence" to (if (vc.sequence > 0) vc.sequence.toString() else "—")
    rows += "Commands sent" to vc.commandsSent.toString()
    rows += "Accepted" to vc.acceptedCount.toString()
    if (vc.lastOutcome != null) {
        rows += "Last outcome" to vc.lastOutcome
        rows += "Last accepted" to boolLabel(vc.lastAccepted)
        rows += "Last clamped" to vc.lastClamped.toString()
        rows += "Last setpoint" to
            "p=${fmtFloat(vc.lastPitch)} r=${fmtFloat(vc.lastRoll)} " +
            "y=${fmtFloat(vc.lastYaw)} v=${fmtFloat(vc.lastVerticalThrottle)}"
        rows += "Last error code" to (vc.lastErrorCode?.toString() ?: "—")
        rows += "Last error detail" to (vc.lastErrorDescription ?: "—")
    }
    if (vc.lastReason != null) {
        rows += "End reason" to vc.lastReason
        rows += "Disable confirmed" to boolLabel(vc.disableConfirmed)
        rows += "Anomaly" to (vc.anomaly ?: "—")
    }
    return rows
}

private fun fmtFloat(v: Float?): String = v?.let { "%.2f".format(it) } ?: "—"