package com.map2drone.flight.ui.missions

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.library.LibraryUiState
import com.map2drone.flight.ui.components.Map2DroneLogo
import com.map2drone.flight.ui.components.Map2DroneTopBar
import com.map2drone.flight.ui.components.MissionCard
import com.map2drone.flight.ui.components.PrimaryButton
import com.map2drone.flight.ui.components.toMissionCardModel
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors
import java.util.Locale

/** Fase 14B.2 — mission list filters over existing metadata (no domain change). */
enum class MissionFilter { ALL, AREA, CORRIDOR, RECENT }

/**
 * Fase 14B.1.1 / 14B.2 — Missions screen following the approved visual
 * direction: title, real filter chips, import action, and mission cards populated
 * with real `.m2d` data (name/type/date/distance/duration/waypoints/GSD/altitude).
 */
@Composable
fun MissionsScreen(
    state: LibraryUiState,
    onPickMission: () -> Unit,
    onOpen: (id: String) -> Unit,
) {
    val colors = LocalMap2DroneColors.current
    var filter by rememberSaveable { mutableStateOf(MissionFilter.ALL) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.spacingLg),
    ) {
        Map2DroneTopBar(title = "Misiones")
        FilterChipsRow(selected = filter, onSelect = { filter = it })

        Spacer(Modifier.height(Dimens.spacingMd))

        PrimaryButton(
            text = if (state.importing) "Importando…" else "Importar misión",
            onClick = onPickMission,
            enabled = !state.importing,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        )

        state.importError?.let {
            Spacer(Modifier.height(Dimens.spacingSm))
            Text(it, fontSize = 12.sp, color = colors.critical)
        }

        if (state.missions.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = Dimens.spacingXl),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Map2DroneLogo(size = 72.dp)
                Spacer(Modifier.height(Dimens.spacingLg))
                Text(
                    "Aún no tienes misiones",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                )
                Spacer(Modifier.height(Dimens.spacingSm))
                Text(
                    "Importa una misión .m2d creada en Map2Drone para comenzar.",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = Dimens.spacingXl),
                )
            }
        } else {
            val filtered = when (filter) {
                MissionFilter.ALL -> state.missions
                MissionFilter.AREA -> state.missions.filter { isAreaType(it.entry.missionType) }
                MissionFilter.CORRIDOR -> state.missions.filter { isCorridorType(it.entry.missionType) }
                MissionFilter.RECENT -> state.recents
            }
            Spacer(Modifier.height(Dimens.spacingMd))
            if (filtered.isEmpty()) {
                Text(
                    "Sin misiones en este filtro",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(vertical = Dimens.spacingLg),
                )
            } else {
                filtered.forEach { summary ->
                    MissionCard(
                        model = summary.toMissionCardModel(),
                        onClick = { onOpen(summary.entry.id) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = Dimens.spacingXs),
                    )
                }
            }
        }

        Spacer(Modifier.height(Dimens.spacingLg))
    }
}

@Composable
private fun FilterChipsRow(
    selected: MissionFilter,
    onSelect: (MissionFilter) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.spacingSm)) {
        FilterChip("Todas", selected == MissionFilter.ALL) { onSelect(MissionFilter.ALL) }
        FilterChip("Área", selected == MissionFilter.AREA) { onSelect(MissionFilter.AREA) }
        FilterChip("Corredor", selected == MissionFilter.CORRIDOR) { onSelect(MissionFilter.CORRIDOR) }
        FilterChip("Recientes", selected == MissionFilter.RECENT) { onSelect(MissionFilter.RECENT) }
    }
}

@Composable
private fun FilterChip(label: String, active: Boolean, onClick: () -> Unit) {
    val colors = LocalMap2DroneColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = if (active) colors.brightGreen.copy(alpha = 0.16f) else colors.surface,
        border = BorderStroke(
            1.dp,
            if (active) colors.brightGreen.copy(alpha = 0.6f) else colors.border,
        ),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            color = if (active) colors.brightGreen else colors.textSecondary,
        )
    }
}

private fun isAreaType(raw: String?): Boolean =
    raw?.lowercase(Locale.ROOT) in setOf("grid", "area")

private fun isCorridorType(raw: String?): Boolean =
    raw?.lowercase(Locale.ROOT) in setOf("linear_corridor", "corridor")
