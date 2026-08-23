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
    /** Engine metric copied verbatim from ``metrics.total_distance_m`` (Fase 16C / F10). */
    val metricsTotalDistanceMeters: Double?,
) {
    /** Segment i connects waypoint i and i+1. */
    val segmentDistances: List<Double> by lazy {
        (0 until waypoints.size - 1).map { i ->
            Geodesy.haversineMeters(waypoints[i].toCoordinate(), waypoints[i + 1].toCoordinate())
        }
    }

    /**
     * Fase 16C (F10) — the persisted engine metric is authoritative; the
     * haversine sum is ONLY a fallback for legacy payloads without metrics.
     * No photogrammetric value is ever recomputed for display.
     */
    val totalDistanceMeters: Double
        get() = metricsTotalDistanceMeters ?: segmentDistances.sum()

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
            // Fase 16B — optional UMM blocks may be absent OR explicit JSON
            // null (both mean "not provided" under the contract); neither may
            // crash interpretation. Non-object values are treated as absent.
            val parameters = root.objOrNull("parameters")
            val capturePlan = parseCapturePlan(root)

            val rawWaypoints = root["waypoints"] as? JsonArray ?: JsonArray(emptyList())
            val waypoints = rawWaypoints.mapIndexed { index, element ->
                val wp = element.jsonObject
                // Fase 16C (F9) — identity-critical fields are REQUIRED and
                // range-checked: a waypoint without a usable position would
                // silently become (0, 0) and corrupt navigation.
                val latitude = wp.dbl("latitude")
                    ?: throw IllegalArgumentException("waypoint $index missing latitude")
                val longitude = wp.dbl("longitude")
                    ?: throw IllegalArgumentException("waypoint $index missing longitude")
                if (latitude < -90.0 || latitude > 90.0) {
                    throw IllegalArgumentException("waypoint $index latitude out of range: $latitude")
                }
                if (longitude < -180.0 || longitude > 180.0) {
                    throw IllegalArgumentException("waypoint $index longitude out of range: $longitude")
                }
                MissionWaypoint(
                    index = wp.int("index") ?: index,
                    latitude = latitude,
                    longitude = longitude,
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
                metricsTotalDistanceMeters = root.objOrNull("metrics")?.dbl("total_distance_m"),
            )
        }

        private fun parseCapturePlan(root: JsonObject): CapturePlan {
            // Fase 16C — the normative block is AUTHORITATIVE when present:
            // an explicit NONE must never be upgraded from the legacy interval
            // block, and a malformed mode invents nothing (stays NONE).
            root.objOrNull("capture_plan")?.let { plan ->
                return when (plan.str("mode")) {
                    "TIME" -> CapturePlan(
                        mode = CaptureMode.TIME,
                        intervalSeconds = plan.dbl("scientific_interval_s")
                            ?: plan.dbl("commercial_interval_s"),
                        spacingMeters = plan.dbl("photo_spacing_m"),
                    )
                    "DISTANCE" -> CapturePlan(
                        mode = CaptureMode.DISTANCE,
                        spacingMeters = plan.dbl("photo_spacing_m"),
                    )
                    // NONE or invalid/unspecified mode → no capture semantics.
                    else -> CapturePlan(mode = CaptureMode.NONE)
                }
            }
            // Legacy capture_interval block (recommended_interval_s) — only
            // consulted when no normative capture_plan exists at all.
            root.objOrNull("capture_interval")?.let { block ->
                block.dbl("recommended_interval_s")?.let { interval ->
                    return CapturePlan(mode = CaptureMode.TIME, intervalSeconds = interval)
                }
            }
            return CapturePlan(mode = CaptureMode.NONE)
        }
    }
}

private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

private fun JsonObject.objOrNull(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.dbl(key: String): Double? = this[key]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()

private fun JsonObject.int(key: String): Int? = this[key]?.jsonPrimitive?.contentOrNull?.toIntOrNull()