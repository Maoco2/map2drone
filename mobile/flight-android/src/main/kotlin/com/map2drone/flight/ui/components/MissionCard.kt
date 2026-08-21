package com.map2drone.flight.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.library.MissionSummary
import com.map2drone.flight.ui.theme.LocalMap2DroneColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Fase 14B.1 — display model for a mission card. Values are supplied by the
 * caller; the component never reads storage.
 */
data class MissionCardModel(
    val id: String,
    val name: String,
    val type: String,
    val dateLabel: String? = null,
    val distanceLabel: String? = null,
    val durationLabel: String? = null,
    val waypointCount: Int? = null,
    val gsdLabel: String? = null,
    val altitudeLabel: String? = null,
)

/** Fase 14B.2 — maps a rich [MissionSummary] to the card model (formatting only). */
fun MissionSummary.toMissionCardModel(): MissionCardModel = MissionCardModel(
    id = entry.id,
    name = entry.name,
    type = missionTypeLabel(entry.missionType),
    dateLabel = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(entry.importedAtEpochMs)),
    distanceLabel = distanceMeters?.let(::formatDistance),
    durationLabel = durationSeconds?.let(::formatDuration),
    waypointCount = entry.waypointCount.takeIf { it > 0 },
    gsdLabel = gsdCm?.let(::formatGsd),
    altitudeLabel = altitudeMeters?.let(::formatAltitude),
)

/** Fase 14B.1 — mission card: type badge + name + metadata line. */
@Composable
fun MissionCard(
    model: MissionCardModel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMap2DroneColors.current
    Map2DroneCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        model.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                    Spacer(Modifier.padding(start = 8.dp))
                    MissionTypeChip(model.type)
                }
                if (model.dateLabel != null) {
                    Text(model.dateLabel, fontSize = 11.sp, color = colors.textSecondary)
                }
            }
        }
        val meta = buildList {
            model.distanceLabel?.let { add(it) }
            model.durationLabel?.let { add(it) }
            model.waypointCount?.let { add("$it WP") }
            model.gsdLabel?.let { add(it) }
            model.altitudeLabel?.let { add(it) }
        }
        if (meta.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                meta.joinToString(" · "),
                fontSize = 12.sp,
                color = colors.textSecondary,
            )
        }
    }
}
