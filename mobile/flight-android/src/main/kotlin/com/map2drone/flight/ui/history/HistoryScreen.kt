package com.map2drone.flight.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.history.FlightHistoryEntry
import com.map2drone.flight.history.FlightResult
import com.map2drone.flight.ui.components.Map2DroneCard
import com.map2drone.flight.ui.components.Map2DroneLogo
import com.map2drone.flight.ui.components.Map2DroneTopBar
import com.map2drone.flight.ui.components.StatusChip
import com.map2drone.flight.ui.components.StatusTone
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Fase 14B.1.1 — flight history screen. Empty state per the approved reference;
 * entries render via [FlightHistoryCard] (prepared for future records).
 */
@Composable
fun HistoryScreen(
    entries: List<FlightHistoryEntry>,
    onOpen: (sessionId: String) -> Unit,
) {
    val colors = LocalMap2DroneColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.spacingLg),
    ) {
        Map2DroneTopBar(title = "Historial de vuelos")

        if (entries.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = Dimens.spacingXxl),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Map2DroneLogo(size = 72.dp)
                Spacer(Modifier.height(Dimens.spacingLg))
                Text(
                    "Todavía no hay vuelos",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                )
                Spacer(Modifier.height(Dimens.spacingSm))
                Text(
                    "Aquí aparecerán las misiones realizadas y sus registros de vuelo.",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = Dimens.spacingXl),
                )
            }
        } else {
            Spacer(Modifier.height(Dimens.spacingMd))
            entries.forEach { entry ->
                FlightHistoryCard(entry = entry, onClick = { onOpen(entry.sessionId) })
            }
        }
        Spacer(Modifier.height(Dimens.spacingLg))
    }
}

/** Fase 14B.1.1 — one recorded flight: mission, date/time, duration, distance, result. */
@Composable
fun FlightHistoryCard(
    entry: FlightHistoryEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMap2DroneColors.current
    Map2DroneCard(
        modifier = modifier.fillMaxWidth().padding(vertical = Dimens.spacingXs),
        content = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.missionName,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                    Text(
                        formatHistoryDate(entry.startedAtEpochMs),
                        fontSize = 11.sp,
                        color = colors.textSecondary,
                    )
                }
                StatusChip(
                    label = resultLabel(entry.result),
                    tone = resultTone(entry.result),
                    showDot = false,
                )
            }
            Spacer(Modifier.height(Dimens.spacingSm))
            Text(
                "${formatDuration(entry.durationMs)} · ${entry.distanceMeters.toInt()} m · ${entry.photosCaptured} fotos",
                fontSize = 12.sp,
                color = colors.textSecondary,
            )
        },
    )
}

private fun resultLabel(result: FlightResult): String = when (result) {
    FlightResult.COMPLETED -> "Éxito"
    FlightResult.ABORTED -> "Fallido"
    FlightResult.FAILED -> "Fallido"
    FlightResult.UNKNOWN -> "Advertencia"
}

private fun resultTone(result: FlightResult): StatusTone = when (result) {
    FlightResult.COMPLETED -> StatusTone.SUCCESS
    FlightResult.ABORTED -> StatusTone.CRITICAL
    FlightResult.FAILED -> StatusTone.CRITICAL
    FlightResult.UNKNOWN -> StatusTone.WARNING
}

private fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}

private fun formatHistoryDate(epochMs: Long): String =
    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(epochMs))
