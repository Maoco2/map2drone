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
import com.map2drone.flight.ui.components.InfoRow
import com.map2drone.flight.ui.components.Map2DroneCard
import com.map2drone.flight.ui.components.SectionHeader
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14B.1 — settings screen. General/Flight/Data values are placeholders;
 * the only real action is the Developer/Diagnostics entry hosting the existing
 * DJI instrumentation (13B/13C) away from the operator flow.
 */
@Composable
fun SettingsScreen(
    onOpenDiagnostics: () -> Unit,
) {
    val colors = LocalMap2DroneColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.spacingLg),
    ) {
        Spacer(Modifier.height(Dimens.spacingLg))
        Text("Ajustes", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)

        Spacer(Modifier.height(Dimens.spacingLg))

        SectionHeader("General")
        Map2DroneCard {
            InfoRow("Unidades", "Métrico")
            InfoRow("Tema", "Oscuro")
        }

        Spacer(Modifier.height(Dimens.spacingLg))

        SectionHeader("Vuelo")
        Map2DroneCard {
            InfoRow("Altitud máxima", "—")
            InfoRow("Altitud RTH", "—")
            InfoRow("Límites de vuelo", "—")
        }

        Spacer(Modifier.height(Dimens.spacingLg))

        SectionHeader("Datos")
        Map2DroneCard {
            InfoRow("Almacenamiento", "—")
            InfoRow("Calidad de imagen", "—")
        }

        Spacer(Modifier.height(Dimens.spacingLg))

        SectionHeader("Developer / Diagnostics")
        Map2DroneCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenDiagnostics)
                    .padding(vertical = Dimens.spacingSm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Developer / Diagnostics",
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
        }

        Spacer(Modifier.height(Dimens.spacingLg))
    }
}
