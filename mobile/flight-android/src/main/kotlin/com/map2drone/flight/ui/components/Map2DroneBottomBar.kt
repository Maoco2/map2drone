package com.map2drone.flight.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.nav.TopLevelDestination
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14B.1 — bottom navigation: Inicio | Misiones | Volar | Historial | Ajustes.
 * "Volar" sits in the center as a raised circular action (higher hierarchy).
 */
@Composable
fun Map2DroneBottomBar(
    selected: TopLevelDestination,
    onSelect: (TopLevelDestination) -> Unit,
) {
    val colors = LocalMap2DroneColors.current
    Surface(color = colors.surface, border = BorderStroke(1.dp, colors.border)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(68.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BottomBarItem(TopLevelDestination.HOME, Icons.Filled.Home, selected, onSelect, Modifier.weight(1f))
            BottomBarItem(TopLevelDestination.MISSIONS, Icons.Filled.Place, selected, onSelect, Modifier.weight(1f))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                VolarButton(selected == TopLevelDestination.FLY) { onSelect(TopLevelDestination.FLY) }
            }
            BottomBarItem(TopLevelDestination.HISTORY, Icons.Filled.DateRange, selected, onSelect, Modifier.weight(1f))
            BottomBarItem(TopLevelDestination.SETTINGS, Icons.Filled.Settings, selected, onSelect, Modifier.weight(1f))
        }
    }
}

@Composable
private fun BottomBarItem(
    destination: TopLevelDestination,
    icon: ImageVector,
    selected: TopLevelDestination,
    onSelect: (TopLevelDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMap2DroneColors.current
    val active = selected == destination
    val tint = if (active) colors.brightGreen else colors.textSecondary
    Column(
        modifier = modifier.clickable { onSelect(destination) }.padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = destination.label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(3.dp))
        Text(
            destination.label,
            fontSize = 10.sp,
            color = tint,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

@Composable
private fun VolarButton(selected: Boolean, onClick: () -> Unit) {
    val colors = LocalMap2DroneColors.current
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) colors.brightGreen else colors.primary,
        contentColor = colors.onActiveMission,
        modifier = Modifier.size(50.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.PlayArrow, contentDescription = "Volar", modifier = Modifier.size(28.dp))
        }
    }
}
