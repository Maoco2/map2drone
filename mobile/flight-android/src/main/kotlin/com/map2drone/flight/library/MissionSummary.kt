package com.map2drone.flight.library

import com.map2drone.flight.mission.MissionRepository
import com.map2drone.m2d.geometry.Coordinate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Fase 14B.2 — rich mission summary for the library list. Every value is read
 * from the existing `.m2d` / [com.map2drone.m2d.mission.MissionDocument]; nothing
 * is recomputed (no photogrammetry, no geometry) and nothing is invented.
 */
data class MissionSummary(
    val entry: LibraryEntry,
    val distanceMeters: Double?,
    val durationSeconds: Double?,
    val altitudeMeters: Double?,
    val gsdCm: Double?,
    val droneName: String?,
    val cameraName: String?,
    val captureIntervalSeconds: Double? = null,
    /** Route geometry copied from the document (display only). */
    val waypoints: List<Coordinate> = emptyList(),
)

/**
 * Builds a summary from the stored `.m2d` raw text. [raw] null (or unreadable)
 * yields a summary with only the index metadata.
 */
fun buildMissionSummary(entry: LibraryEntry, raw: String?): MissionSummary {
    if (raw == null) return MissionSummary(entry, null, null, null, null, null, null)
    val document = MissionRepository.open(raw).getOrNull()
        ?: return MissionSummary(entry, null, null, null, null, null, null)
    val payload = runCatching { document.envelope.payload.jsonObject }.getOrNull()
    val distance = document.totalDistanceMeters
    val speed = document.speedMps.takeIf { it > 0.0 }
    val durationSeconds = if (speed != null) distance / speed else null
    val altitude = document.waypoints.firstOrNull()?.altitudeMslMeters
    // Optional blocks may be absent or explicit null (contract: both = "not provided").
    val gsd = (payload?.get("metrics") as? JsonObject)?.get("gsd_cm")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
    val droneName = (payload?.get("drone_profile") as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
    val cameraName = (payload?.get("camera_profile") as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
    return MissionSummary(
        entry = entry,
        distanceMeters = distance,
        durationSeconds = durationSeconds,
        altitudeMeters = altitude,
        gsdCm = gsd,
        droneName = droneName,
        cameraName = cameraName,
        captureIntervalSeconds = document.capturePlan.intervalSeconds,
        waypoints = document.waypoints.map { it.toCoordinate() },
    )
}
