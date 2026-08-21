package com.map2drone.flight.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors
import java.util.Locale

/**
 * Fase 14E — small camera status card (overlay). Prepared for the live camera
 * fields of `AircraftLiveState`; unknown values render "—". No commands issued.
 */
@Composable
fun CameraStatusCard(
    detected: Boolean?,
    mode: String?,
    shooting: Boolean?,
    intervalSeconds: Double?,
    storagePercent: Double?,
    gimbalPitchDeg: Double?,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMap2DroneColors.current
    Map2DroneCard(modifier = modifier, elevated = true) {
        Text("Cámara", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
        CameraRow("Detectada", detected?.let { if (it) "Sí" else "No" } ?: "—")
        CameraRow("Modo", mode?.let(::cameraModeLabel) ?: "—")
        CameraRow("Estado", shooting?.let { if (it) "Capturando" else "En espera" } ?: "—")
        CameraRow("Intervalo", intervalSeconds?.let { String.format(Locale.US, "%.1f s", it) } ?: "—")
        CameraRow("Almacenamiento", storagePercent?.let { "${it.toInt()}%" } ?: "—")
        CameraRow("Gimbal pitch", gimbalPitchDeg?.let { String.format(Locale.US, "%.0f°", it) } ?: "—")
    }
}

@Composable
private fun CameraRow(label: String, value: String) {
    val colors = LocalMap2DroneColors.current
    Text(
        "$label  $value",
        fontSize = 11.sp,
        color = colors.textSecondary,
        modifier = Modifier.padding(top = Dimens.spacingXs),
    )
}

private fun cameraModeLabel(mode: String): String = when (mode.uppercase(Locale.ROOT)) {
    "PHOTO" -> "Foto"
    "VIDEO" -> "Video"
    else -> mode
}
