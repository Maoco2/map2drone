package com.map2drone.flight.ui

import androidx.compose.foundation.background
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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.library.MissionDetail
import com.map2drone.flight.library.MissionIntegrity

@Composable
fun MissionDetailScreen(
    detail: MissionDetail?,
    onBack: () -> Unit,
    onPreflight: () -> Unit,
    onRemove: () -> Unit,
) {
    if (detail == null) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(10.dp)) {
            TopBar("Mission detail", onBack)
            Spacer(Modifier.height(16.dp))
            Text("Mission not found or cannot be read", color = Color(0xFFE74C3C))
        }
        return
    }
    val entry = detail.entry
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
    ) {
        TopBar("Mission detail", onBack)
        Spacer(Modifier.height(12.dp))

        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(14.dp)) {
                Text(entry.name, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${entry.fileName} · v${entry.missionVersion} · ${entry.missionType}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
                Spacer(Modifier.height(6.dp))
                StatusPill(entry.integrity.name, integrityColor(entry.integrity))
            }
        }

        Spacer(Modifier.height(10.dp))
        InfoRow("Lineage", entry.lineageId)
        InfoRow("Producer", entry.producer)
        InfoRow("Waypoints", "${entry.waypointCount}")
        InfoRow("Altitude", detail.altitudeMeters?.let { "${it.toInt()} m" } ?: "—")
        InfoRow("Speed", detail.speedMps?.let { "${it.toStringAs(1)} m/s" } ?: "—")
        InfoRow("Capture mode", detail.captureMode)
        InfoRow("Capture interval", detail.captureIntervalSeconds?.let { "${it} s" } ?: "—")
        InfoRow("Turn radius", detail.turnRadiusMeters?.let { "${it} m" } ?: "—")
        InfoRow("Drone profile", detail.droneName ?: "—")
        InfoRow("Camera profile", detail.cameraName ?: "—")

        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onRemove, modifier = Modifier.weight(1f)) { Text("Remove") }
            Button(
                onClick = onPreflight,
                enabled = entry.integrity == MissionIntegrity.VALID,
                modifier = Modifier.weight(1f),
            ) {
                Text("Run preflight")
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
    }
}