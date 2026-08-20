package com.map2drone.m2d.mission

import com.map2drone.m2d.format.M2dEnvelope
import com.map2drone.m2d.format.M2dReadResult
import com.map2drone.m2d.format.M2dReader
import com.map2drone.m2d.geometry.Coordinate
import com.map2drone.m2d.geometry.Geodesy
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Capture mode interpreted from the UMM ``capture_plan`` block. */
enum class CaptureMode {
    NONE,
    TIME,
    DISTANCE,
}

/** Capture plan copied verbatim from the mission (nothing recomputed). */
data class CapturePlan(
    val mode: CaptureMode,
    val intervalSeconds: Double? = null,
    val spacingMeters: Double? = null,
)

/** A mission waypoint, interpreted for execution. */
data class MissionWaypoint(
    val index: Int,
    val latitude: Double,
    val longitude: Double,
    val altitudeMslMeters: Double,
    val headingDeg: Double,
    val speedMps: Double,
    val turnRadiusMeters: Double,
    val isPhotoTrigger: Boolean,
) {
    fun toCoordinate(): Coordinate = Coordinate(latitude, longitude)
}

/**
 * A validated, execution-ready mission. Built from a ``.m2d`` envelope: the
 * payload is interpreted (never recomputed) into the flight plan. Geometry
 * (distances/bearings) is derived in-house from the waypoints for navigation.
 */
data class MissionDocument(
    val envelope: M2dEnvelope,
    val lineageId: String,
    val missionVersion: Int,
    val name: String,
    val missionType: String,
    val waypoints: List<MissionWaypoint>,
    val speedMps: Double,
    val capturePlan: CapturePlan,
) {
    /** Segment i connects waypoint i and i+1. */
    val segmentDistances: List<Double> by lazy {
        (0 until waypoints.size - 1).map { i ->
            Geodesy.haversineMeters(waypoints[i].toCoordinate(), waypoints[i + 1].toCoordinate())
        }
    }

    val totalDistanceMeters: Double get() = segmentDistances.sum()

    /** Remaining flight distance when the target is [waypointIndex]. */
    fun distanceRemainingFrom(waypointIndex: Int, distanceToWaypoint: Double): Double =
        distanceToWaypoint + segmentDistances.drop(waypointIndex).sum()

    companion object {
        fun fromEnvelope(envelope: M2dEnvelope): Result<MissionDocument> {
            val validation = M2dReader.read(envelope)
            if (validation is M2dReadResult.Invalid) {
                return Result.failure(IllegalArgumentException(validation.reason))
            }
            val payload = (validation as M2dReadResult.Success).envelope.payload
            return try {
                Result.success(parse(payload, envelope))
            } catch (e: Exception) {
                Result.failure(IllegalArgumentException("invalid mission payload: ${e.message}", e))
            }
        }

        internal fun parse(payload: JsonElement, envelope: M2dEnvelope): MissionDocument {
            val root = payload.jsonObject
            val parameters = root["parameters"]?.jsonObject
            val capturePlan = parseCapturePlan(root)

            val rawWaypoints = root["waypoints"] as? JsonArray ?: JsonArray(emptyList())
            val waypoints = rawWaypoints.mapIndexed { index, element ->
                val wp = element.jsonObject
                MissionWaypoint(
                    index = wp.int("index") ?: index,
                    latitude = wp.dbl("latitude") ?: 0.0,
                    longitude = wp.dbl("longitude") ?: 0.0,
                    altitudeMslMeters = wp.dbl("altitude_m") ?: 0.0,
                    headingDeg = wp.dbl("heading_deg") ?: 0.0,
                    speedMps = wp.dbl("speed_mps") ?: 0.0,
                    turnRadiusMeters = wp.dbl("curve_size_m") ?: 0.0,
                    isPhotoTrigger = (wp.int("action_type") == 1) ||
                        (wp["capture_enabled"]?.jsonPrimitive?.content == "true"),
                )
            }

            val speedMps = parameters?.dbl("speed_ms")
                ?: parameters?.dbl("recommended_speed_mps")
                ?: waypoints.firstOrNull()?.takeIf { it.speedMps > 0.0 }?.speedMps
                ?: 0.0

            return MissionDocument(
                envelope = envelope,
                lineageId = envelope.mission.lineageId,
                missionVersion = envelope.mission.version,
                name = root.str("name") ?: "Mission",
                missionType = root.str("mission_type") ?: "grid",
                waypoints = waypoints,
                speedMps = speedMps,
                capturePlan = capturePlan,
            )
        }

        private fun parseCapturePlan(root: JsonObject): CapturePlan {
            root["capture_plan"]?.jsonObject?.let { plan ->
                val mode = when (plan.str("mode")) {
                    "TIME" -> CaptureMode.TIME
                    "DISTANCE" -> CaptureMode.DISTANCE
                    else -> CaptureMode.NONE
                }
                if (mode != CaptureMode.NONE) {
                    val interval = plan.dbl("scientific_interval_s")
                        ?: plan.dbl("commercial_interval_s")
                    return CapturePlan(
                        mode = mode,
                        intervalSeconds = interval,
                        spacingMeters = plan.dbl("photo_spacing_m"),
                    )
                }
            }
            // Legacy capture_interval block (recommended_interval_s).
            root["capture_interval"]?.jsonObject?.let { block ->
                block.dbl("recommended_interval_s")?.let { interval ->
                    return CapturePlan(mode = CaptureMode.TIME, intervalSeconds = interval)
                }
            }
            return CapturePlan(mode = CaptureMode.NONE)
        }
    }
}

private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

private fun JsonObject.dbl(key: String): Double? = this[key]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()

private fun JsonObject.int(key: String): Int? = this[key]?.jsonPrimitive?.contentOrNull?.toIntOrNull()