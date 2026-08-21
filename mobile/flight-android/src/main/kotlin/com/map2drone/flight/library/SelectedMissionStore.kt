package com.map2drone.flight.library

import java.io.File

/**
 * Fase 14C — persists the id of the mission currently selected for flight
 * (survives app restart). Plain file, no database.
 */
interface SelectedMissionStore {
    fun get(): String?
    fun set(missionId: String)
    fun clear()
}

/** File-backed implementation; tolerates IO failures silently. */
class FileSelectedMissionStore(private val file: File) : SelectedMissionStore {
    override fun get(): String? =
        runCatching { file.readText().trim() }.getOrNull()?.takeIf { it.isNotBlank() }

    override fun set(missionId: String) {
        runCatching { file.writeText(missionId) }
    }

    override fun clear() {
        runCatching { file.delete() }
    }
}

/**
 * Resolves the selected mission id to a summary, or null when it no longer
 * exists (deleted) or no mission is selected.
 */
fun resolveSelectedMission(library: MissionLibraryRepository, id: String?): MissionSummary? {
    if (id == null) return null
    val entry = library.get(id) ?: return null
    return buildMissionSummary(entry, library.readMissionRaw(id).getOrNull())
}
