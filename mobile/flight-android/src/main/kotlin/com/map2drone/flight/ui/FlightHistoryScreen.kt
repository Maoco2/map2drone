package com.map2drone.flight.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.history.FlightHistoryEntry
import com.map2drone.flight.history.FlightResult

@Composable
fun FlightHistoryScreen(
    entries: List<FlightHistoryEntry>,
    onBack: () -> Unit,
    onOpen: (sessionId: String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
    ) {
        TopBar("Flight history", onBack)
        Spacer(Modifier.height(8.dp))
        if (entries.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                Text("No flights recorded yet", color = Color(0xFF8B98A5), fontSize = 14.sp)
            }
        } else {
            entries.forEach { entry ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(entry.missionName, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "v${entry.missionVersion} · ${formatDuration(entry.durationMs)} · ${entry.distanceMeters.toInt()} m · ${entry.photosCaptured} photos",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                )
                            }
                            StatusPill(entry.result.name, resultColor(entry.result))
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            Text(
                                "battery ${entry.initialBatteryPercent.toInt()}% → ${entry.finalBatteryPercent.toInt()}% · ${entry.safetyEventsCount} safety events · started ${formatTime(entry.startedAtEpochMs)}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                            )
                            Spacer(Modifier.weight(1f))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                modifier = Modifier.clickable { onOpen(entry.sessionId) },
                            ) {
                                Text(
                                    "Review log",
                                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun resultColor(result: FlightResult): Color = when (result) {
    FlightResult.COMPLETED -> Color(0xFF2ECC71)
    FlightResult.ABORTED -> Color(0xFFE74C3C)
    FlightResult.FAILED -> Color(0xFFE67E22)
    FlightResult.UNKNOWN -> Color(0xFF7F8C99)
}

private fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val m = total / 60
    val s = total % 60
    return "%02d:%02d".format(m, s)
}

private fun formatTime(epochMs: Long): String = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
    .format(java.util.Date(epochMs))