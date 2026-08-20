package com.map2drone.flight.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.review.LogIntegrity
import com.map2drone.flight.review.LogReviewSummary
import com.map2drone.flight.review.LogTimelineItem

@Composable
fun FlightReviewScreen(
    summary: LogReviewSummary,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
    ) {
        TopBar("Session review", onBack)
        Spacer(Modifier.height(8.dp))

        if (summary.integrity != LogIntegrity.VALID) {
            Surface(shape = RoundedCornerShape(10.dp), color = Color(0xFFE74C3C).copy(alpha = 0.15f)) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        "Log integrity: ${summary.integrity.name}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = Color(0xFFE74C3C),
                    )
                    summary.error?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it, fontSize = 12.sp)
                    }
                }
            }
            return@Column
        }

        val log = summary.log
        if (log == null) {
            Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                Text("No log to review", color = Color(0xFF8B98A5))
            }
            return@Column
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            MetricCell("DURATION", summary.durationMs?.let { "${it / 1000}s" } ?: "—", Modifier.weight(1f))
            MetricCell("WAYPOINTS", "${summary.waypointsEntered}", Modifier.weight(1f))
            MetricCell("PHOTOS", "${summary.photosCaptured}", Modifier.weight(1f))
            MetricCell("SAFETY", "${summary.safetyEvents}", Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Text("session ${log.sessionIdHex()}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        Text(
            "lineage ${log.lineageIdHex()} · v${log.missionVersion} · ${log.recordCount} records · ${summary.commands} commands · ${summary.stateEvents} states",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )

        Spacer(Modifier.height(10.dp))
        SectionTitle("TIMELINE (${summary.timeline.size})")
        Spacer(Modifier.height(4.dp))
        if (summary.timeline.isEmpty()) {
            Text("No timeline events", color = Color(0xFF8B98A5), fontSize = 12.sp)
        } else {
            summary.timeline.forEach { TimelineRow(it) }
        }
    }
}

@Composable
private fun TimelineRow(item: LogTimelineItem) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${(item.dtMs / 1000.0).toStringAs(1)}s",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.primary,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            )
            Spacer(Modifier.width(10.dp))
            Text(item.label, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            Text(item.detail, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun MetricCell(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            Text(value, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}