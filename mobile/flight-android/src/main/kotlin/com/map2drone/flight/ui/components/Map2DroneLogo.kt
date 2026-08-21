package com.map2drone.flight.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14B.1 — official Map2Drone mark: a quadcopter above a map route and a
 * location pin. Drawn with Canvas (no raster asset), using the semantic palette
 * so it adapts to the current theme.
 */
@Composable
fun Map2DroneLogo(modifier: Modifier = Modifier, size: Dp = 96.dp) {
    val colors = LocalMap2DroneColors.current
    val arm = colors.brightGreen
    val body = colors.secondary
    val pin = colors.success
    val route = colors.secondary
    Canvas(modifier = modifier.size(size)) {
        val s = size.toPx()
        val cx = s / 2f

        // Route polyline (cyan) at the base.
        val routePath = Path().apply {
            moveTo(s * 0.10f, s * 0.64f)
            lineTo(s * 0.38f, s * 0.54f)
            lineTo(s * 0.66f, s * 0.62f)
            lineTo(s * 0.90f, s * 0.48f)
        }
        drawPath(routePath, route, style = Stroke(width = s * 0.028f, cap = StrokeCap.Round))

        // Location pin (teardrop) centered.
        val pinCenter = Offset(cx, s * 0.52f)
        val pinRadius = s * 0.13f
        drawCircle(pin, radius = pinRadius, center = pinCenter)
        val pinTip = Path().apply {
            moveTo(pinCenter.x - pinRadius * 0.62f, pinCenter.y + pinRadius * 0.66f)
            lineTo(pinCenter.x + pinRadius * 0.62f, pinCenter.y + pinRadius * 0.66f)
            lineTo(pinCenter.x, pinCenter.y + pinRadius * 1.55f)
            close()
        }
        drawPath(pinTip, pin)
        // Pin inner dot.
        drawCircle(colors.background, radius = s * 0.045f, center = pinCenter)

        // Quadcopter above the pin: four arms + rotors + body.
        val droneCy = s * 0.28f
        val armLen = s * 0.17f
        val rotorR = s * 0.048f
        val offsets = listOf(
            Offset(cx - armLen, droneCy - armLen * 0.78f),
            Offset(cx + armLen, droneCy - armLen * 0.78f),
            Offset(cx - armLen, droneCy + armLen * 0.78f),
            Offset(cx + armLen, droneCy + armLen * 0.78f),
        )
        offsets.forEach { tip ->
            drawLine(arm, Offset(cx, droneCy), tip, strokeWidth = s * 0.026f, cap = StrokeCap.Round)
            drawCircle(arm, rotorR, tip)
        }
        drawCircle(body, s * 0.05f, Offset(cx, droneCy))
    }
}

/** Official wordmark + tagline, centered under the logo. */
@Composable
fun Map2DroneBrand(
    modifier: Modifier = Modifier,
    logoSize: Dp = 96.dp,
    showTagline: Boolean = true,
) {
    val colors = LocalMap2DroneColors.current
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Map2DroneLogo(size = logoSize)
        Spacer(Modifier.height(12.dp))
        Text(
            "map2drone",
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
        )
        if (showTagline) {
            Spacer(Modifier.height(6.dp))
            Text(
                "PLAN • MAP • FLY",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
                color = colors.brightGreen,
            )
        }
    }
}
