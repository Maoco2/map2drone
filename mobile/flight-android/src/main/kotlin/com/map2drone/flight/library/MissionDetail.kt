package com.map2drone.flight.library

import com.map2drone.m2d.mission.CaptureMode
import com.map2drone.m2d.mission.MissionDocument
import com.map2drone.m2d.mission.MissionWaypoint
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Detail view of a stored mission. Every value is copied verbatim from the
 * validated [MissionDocument] / raw payload — nothing is recomputed.
 */
data class MissionDetail(
    val entry: LibraryEntry,
    val altitudeMeters: Double?,
    val speedMps: Double?,
    val captureMode: String,
    val captureIntervalSeconds: Double?,
    val captureSpacingMeters: Double? = null,
    val turnRadiusMeters: Double?,
    val droneName: String?,
    val cameraName: String?,
    val distanceMeters: Double? = null,
    val durationSeconds: Double? = null,
    val gsdCm: Double? = null,
    val waypoints: List<MissionWaypoint> = emptyList(),
)

fun buildMissionDetail(entry: LibraryEntry, document: MissionDocument): MissionDetail {
    val firstWaypoint = document.waypoints.firstOrNull()
    val payload = runCatching { document.envelope.payload.jsonObject }.getOrNull()
    // Optional blocks may be absent or explicit null (contract: both = "not provided").
    val droneName = (payload?.get("drone_profile") as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
    val cameraName = (payload?.get("camera_profile") as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
    val gsdCm = (payload?.get("metrics") as? JsonObject)?.get("gsd_cm")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
    val captureMode = when (document.capturePlan.mode) {
        CaptureMode.TIME -> "TIME"
        CaptureMode.DISTANCE -> "DISTANCE"
        CaptureMode.NONE -> "NONE"
    }
    val distance = document.totalDistanceMeters
    val speed = document.speedMps.takeIf { it > 0.0 }
    val durationSeconds = if (speed != null) distance / speed else null
    return MissionDetail(
        entry = entry,
        altitudeMeters = firstWaypoint?.altitudeMslMeters,
        speedMps = speed,
        captureMode = captureMode,
        captureIntervalSeconds = document.capturePlan.intervalSeconds,
        captureSpacingMeters = document.capturePlan.spacingMeters,
        turnRadiusMeters = firstWaypoint?.turnRadiusMeters?.takeIf { it > 0.0 },
        droneName = droneName,
        cameraName = cameraName,
        distanceMeters = distance,
        durationSeconds = durationSeconds,
        gsdCm = gsdCm,
        waypoints = document.waypoints,
    )
}
