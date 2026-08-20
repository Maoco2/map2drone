package com.map2drone.flight.library

import com.map2drone.m2d.mission.MissionDocument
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
    val turnRadiusMeters: Double?,
    val droneName: String?,
    val cameraName: String?,
)

fun buildMissionDetail(entry: LibraryEntry, document: MissionDocument): MissionDetail {
    val firstWaypoint = document.waypoints.firstOrNull()
    val payload = runCatching { document.envelope.payload.jsonObject }.getOrNull()
    val droneName = payload?.get("drone_profile")?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
    val cameraName = payload?.get("camera_profile")?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
    val captureMode = when (document.capturePlan.mode) {
        com.map2drone.m2d.mission.CaptureMode.TIME -> "TIME"
        com.map2drone.m2d.mission.CaptureMode.DISTANCE -> "DISTANCE"
        com.map2drone.m2d.mission.CaptureMode.NONE -> "NONE"
    }
    return MissionDetail(
        entry = entry,
        altitudeMeters = firstWaypoint?.altitudeMslMeters,
        speedMps = document.speedMps.takeIf { it > 0.0 },
        captureMode = captureMode,
        captureIntervalSeconds = document.capturePlan.intervalSeconds,
        turnRadiusMeters = firstWaypoint?.turnRadiusMeters?.takeIf { it > 0.0 },
        droneName = droneName,
        cameraName = cameraName,
    )
}