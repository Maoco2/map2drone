package com.map2drone.flight.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.ui.components.Map2DroneCard
import com.map2drone.flight.ui.components.Map2DroneTopBar
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14B.1.1 — secondary Developer / Diagnostics list. Entry points into the
 * existing DJI instrumentation (13B/13C), kept intact and out of the operator
 * flow.
 */
@Composable
fun DeveloperDiagnosticsScreen(
    onBack: () -> Unit,
    onOpen: () -> Unit,
) {
    val colors = LocalMap2DroneColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.spacingLg),
    ) {
        Map2DroneTopBar(title = "Developer / Diagnostics", onBack = onBack)
        Spacer(Modifier.height(Dimens.spacingMd))
        DiagnosticsRow("DJI Connection Test", onOpen)
        DiagnosticsRow("Virtual Stick Diagnostics", onOpen)
        DiagnosticsRow(".m2dlog Viewer", onOpen)
    }
}

@Composable
private fun DiagnosticsRow(label: String, onClick: () -> Unit) {
    val colors = LocalMap2DroneColors.current
    Map2DroneCard(
        modifier = Modifier.fillMaxWidth().padding(vertical = Dimens.spacingXs),
        content = {
            Row(
                modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = Dimens.spacingSm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    label,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    Icons.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
    )
}
