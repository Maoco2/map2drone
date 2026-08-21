package com.map2drone.flight.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14E — compact circular map control. Only local (non-DJI) actions are
 * wired: zoom +/−, fit mission, center home. Layers is disabled (MissionMap has
 * no alternative layers); north is a no-op (no rotation yet). [enabled] greys
 * out the button.
 */
@Composable
fun MapControlButton(
    contentDescription: String?,
    enabled: Boolean = true,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = LocalMap2DroneColors.current
    val tint = if (enabled) colors.textSecondary else colors.textSecondary.copy(alpha = 0.35f)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = colors.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, colors.border),
        modifier = modifier.size(48.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides tint,
            ) { content() }
        }
    }
}

/** Fase 14E — right-edge map controls overlay. */
@Composable
fun MapControlsOverlay(
    onZoomIn: () -> Unit = {},
    onZoomOut: () -> Unit = {},
    onFit: () -> Unit = {},
    onCenterHome: () -> Unit = {},
    onNorth: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Dimens.spacingSm)) {
        MapControlButton(contentDescription = "Capas", enabled = false) {
            Icon(Icons.Filled.List, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        MapControlButton(contentDescription = "Centrar misión", onClick = onFit) {
            Icon(Icons.Filled.Place, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        MapControlButton(contentDescription = "Centrar home", onClick = onCenterHome) {
            Icon(Icons.Filled.Home, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        MapControlButton(contentDescription = "Orientación norte", onClick = onNorth) {
            Text("N", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        MapControlButton(contentDescription = "Zoom +", onClick = onZoomIn) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        MapControlButton(contentDescription = "Zoom −", onClick = onZoomOut) {
            Text("−", fontSize = 18.sp)
        }
    }
}
