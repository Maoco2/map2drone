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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.preflight.CheckStatus
import com.map2drone.flight.preflight.PreflightCheck
import com.map2drone.flight.preflight.PreflightUiState

@Composable
fun PreflightScreen(
    state: PreflightUiState,
    onBack: () -> Unit,
    onRun: () -> Unit,
    onStart: () -> Unit,
) {
    LaunchedEffect(state.running) {
        // the screen is rendered only when navigated to; run once via caller
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
    ) {
        TopBar("Preflight", onBack)
        Spacer(Modifier.height(8.dp))
        Text(state.missionName.ifEmpty { "—" }, fontSize = 16.sp, fontWeight = FontWeight.Bold)

        Spacer(Modifier.height(10.dp))
        if (state.running) {
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface) {
                Text(
                    "Running preflight checks…",
                    Modifier.padding(14.dp),
                    fontSize = 14.sp,
                )
            }
        } else if (state.result == null) {
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface) {
                Text(
                    "Run preflight to evaluate mission, aircraft, battery, GPS, RTK and safety.",
                    Modifier.padding(14.dp),
                    fontSize = 14.sp,
                )
            }
        } else {
            val result = state.result
            result.checks.forEach { CheckRow(it) }
            Spacer(Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (result.canStart) Color(0xFF2ECC71).copy(alpha = 0.15f) else Color(0xFFE74C3C).copy(alpha = 0.15f),
            ) {
                Text(
                    if (result.canStart) "Preflight PASSED — ready to start" else "Preflight BLOCKED — do not start",
                    Modifier.padding(12.dp),
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                )
            }
        }
        state.error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = Color(0xFFE74C3C), fontSize = 12.sp)
        }

        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onRun, enabled = !state.running, modifier = Modifier.weight(1f)) {
                Text(if (state.result == null) "Run preflight" else "Re-run")
            }
            Button(
                onClick = onStart,
                enabled = state.result?.canStart == true && !state.running,
                modifier = Modifier.weight(1f),
            ) {
                Text("Start flight")
            }
        }
    }
}

@Composable
private fun CheckRow(check: PreflightCheck) {
    val color = statusColor(check.status)
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(check.title, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(check.message, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
            }
            StatusPill(check.status.name, color)
        }
    }
}

private fun statusColor(status: CheckStatus): Color = when (status) {
    CheckStatus.PASS -> Color(0xFF2ECC71)
    CheckStatus.WARNING -> Color(0xFFF39C12)
    CheckStatus.FAIL -> Color(0xFFE74C3C)
    CheckStatus.NOT_APPLICABLE -> Color(0xFF7F8C99)
}