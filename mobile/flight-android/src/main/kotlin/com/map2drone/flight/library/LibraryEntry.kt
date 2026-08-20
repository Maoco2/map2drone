package com.map2drone.flight.library

import kotlinx.serialization.Serializable

/**
 * A lightweight index entry for a stored mission. Only metadata that actually
 * exists in the ``.m2d`` is kept; nothing is invented. The raw file itself is
 * preserved under the library directory for re-validation and flight.
 */
@Serializable
data class LibraryEntry(
    val id: String,
    val fileName: String,
    val name: String,
    val lineageId: String,
    val missionVersion: Int,
    val producer: String,
    val missionType: String,
    val waypointCount: Int,
    val integrity: MissionIntegrity,
    val importedAtEpochMs: Long,
    val lastOpenedAtEpochMs: Long? = null,
)