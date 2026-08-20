package com.map2drone.flight.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.library.LibraryEntry
import com.map2drone.flight.library.LibraryUiState
import com.map2drone.flight.library.MissionIntegrity

/** Mission Library screen: recents + all stored missions, import + remove. */
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    onBack: () -> Unit,
    onPickMission: () -> Unit,
    onImport: (raw: String, sourceName: String) -> Unit,
    onOpen: (id: String) -> Unit,
    onRemove: (id: String) -> Unit,
    onHistory: () -> Unit,
) {
    var pendingRaw by remember { mutableStateOf<String?>(null) }
    var pendingName by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
    ) {
        TopBar(
            title = "Mission Library",
            onBack = onBack,
            trailing = {
                OutlinedButton(onClick = onHistory) { Text("History") }
            },
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onPickMission,
            enabled = !state.importing,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text(if (state.importing) "Importing…" else "Import .m2d")
        }
        state.importError?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = Color(0xFFE74C3C), fontSize = 12.sp)
        }

        if (state.recents.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            SectionTitle("RECENT")
            state.recents.forEach { MissionRow(it, onOpen, onRemove) }
        }

        Spacer(Modifier.height(14.dp))
        SectionTitle("ALL MISSIONS (${state.missions.size})")
        if (state.missions.isEmpty()) {
            Box(
                Modifier.fillMaxWidth().height(160.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("No missions yet", color = Color(0xFF8B98A5), fontSize = 14.sp)
            }
        } else {
            state.missions.forEach { MissionRow(it, onOpen, onRemove) }
        }
    }

    pendingRaw?.let { raw ->
        AlertDialog(
            onDismissRequest = { pendingRaw = null },
            title = { Text("Import mission") },
            text = {
                Text("Name: $pendingName\nStore this .m2d in the local mission library?")
            },
            confirmButton = {
                TextButton(onClick = {
                    onImport(raw, pendingName)
                    pendingRaw = null
                }) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRaw = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun MissionRow(entry: LibraryEntry, onOpen: (String) -> Unit, onRemove: (String) -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    entry.name,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    "v${entry.missionVersion} · ${entry.waypointCount} wp · ${entry.producer} · ${entry.missionType}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .width(8.dp)
                            .height(8.dp)
                            .background(integrityColor(entry.integrity), RoundedCornerShape(4.dp)),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        entry.integrity.name,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    )
                }
            }
            OutlinedButton(onClick = { onRemove(entry.id) }) { Text("Remove") }
            Spacer(Modifier.width(6.dp))
            Button(onClick = { onOpen(entry.id) }, enabled = entry.integrity == MissionIntegrity.VALID) {
                Text("Open")
            }
        }
    }
}