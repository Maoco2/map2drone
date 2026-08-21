package com.map2drone.flight.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.review.LogIntegrity
import com.map2drone.flight.review.LogReviewSummary
import com.map2drone.flight.review.LogTimelineItem
import com.map2drone.flight.ui.components.Map2DroneTopBar
import com.map2drone.flight.ui.components.SectionHeader
import com.map2drone.flight.ui.components.TelemetryMetric
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/** Fase 14F — flight review (operator screen, Spanish + Design System). */
@Composable
fun FlightReviewScreen(
    summary: LogReviewSummary,
    onBack: () -> Unit,
) {
    val colors = LocalMap2DroneColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.spacingLg),
    ) {
        Map2DroneTopBar(title = "Revisión de sesión", onBack = onBack)

        if (summary.integrity != LogIntegrity.VALID) {
            Text(
                "Integridad del registro: ${summary.integrity.name}",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = colors.critical,
            )
            summary.error?.let {
                Spacer(Modifier.height(Dimens.spacingSm))
                Text(it, fontSize = 12.sp, color = colors.textSecondary)
            }
            return@Column
        }

        val log = summary.log
        if (log == null) {
            Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                Text("No hay registro para revisar", color = colors.textSecondary)
            }
            return@Column
        }

        Spacer(Modifier.height(Dimens.spacingMd))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.spacingSm)) {
            TelemetryMetric("Duración", summary.durationMs?.let { "${it / 1000}s" } ?: "—", Modifier.weight(1f))
            TelemetryMetric("Waypoints", "${summary.waypointsEntered}", Modifier.weight(1f))
            TelemetryMetric("Fotos", "${summary.photosCaptured}", Modifier.weight(1f))
            TelemetryMetric("Seguridad", "${summary.safetyEvents}", Modifier.weight(1f))
        }

        Spacer(Modifier.height(Dimens.spacingMd))
        Text(
            "sesión ${log.sessionIdHex()}",
            fontSize = 11.sp,
            color = colors.textSecondary,
        )
        Text(
            "linaje ${log.lineageIdHex()} · v${log.missionVersion} · ${log.recordCount} registros · " +
                "${summary.commands} comandos · ${summary.stateEvents} estados",
            fontSize = 11.sp,
            color = colors.textSecondary,
        )

        Spacer(Modifier.height(Dimens.spacingMd))
        SectionHeader("Cronología (${summary.timeline.size})")

        if (summary.timeline.isEmpty()) {
            Text("Sin eventos de cronología", color = colors.textSecondary, fontSize = 12.sp)
        } else {
            summary.timeline.forEach { TimelineRow(it) }
        }
        Spacer(Modifier.height(Dimens.spacingLg))
    }
}

@Composable
private fun TimelineRow(item: LogTimelineItem) {
    val colors = LocalMap2DroneColors.current
    com.map2drone.flight.ui.components.Map2DroneCard(
        modifier = Modifier.fillMaxWidth().padding(vertical = Dimens.spacingXs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${(item.dtMs / 1000.0).toStringAs(1)}s",
                fontSize = 12.sp,
                color = colors.textPrimary,
            )
            Spacer(Modifier.width(Dimens.spacingSm))
            Text(item.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Spacer(Modifier.width(Dimens.spacingSm))
            Text(item.detail, fontSize = 12.sp, color = colors.textSecondary)
        }
    }
}
