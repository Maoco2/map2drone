package com.map2drone.m2d

import com.map2drone.m2d.format.M2dEnvelope
import com.map2drone.m2d.format.M2dProducer
import com.map2drone.m2d.format.M2dWriter
import com.map2drone.m2d.mission.MissionDocument
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Shared mission fixtures for the JVM tests. */
object Fixtures {

    /**
     * Builds a linear-corridor mission document. Default spacing ~45 m per
     * waypoint step; used by the engine/simulator/integration tests.
     */
    fun missionDocument(
        waypointCount: Int = 4,
        spacingDeg: Double = 0.0005,
        speed: Double = 6.8,
        captureMode: String = "TIME",
        missionId: String = "m-999",
        photoEveryWaypoint: Boolean = true,
    ): MissionDocument {
        val startLon = -3.60
        val payload = buildJsonObject {
            put("schema_version", "1.0")
            put("mission_type", "linear_corridor")
            put("mission_id", missionId)
            put("name", "Corridor")
            put("created_at", "2026-08-19T08:00:00Z")
            put("parameters", buildJsonObject {
                put("speed_ms", speed)
                put("altitude_m", 100.0)
                put("capture_mode", captureMode)
            })
            putJsonArray("waypoints") {
                for (i in 0 until waypointCount) {
                    add(buildJsonObject {
                        put("index", i)
                        put("latitude", 37.10)
                        put("longitude", startLon + i * spacingDeg)
                        put("altitude_m", 100.0)
                        put("heading_deg", 90.0)
                        put("speed_mps", speed)
                        put("action_type", if (photoEveryWaypoint || i != waypointCount - 1) 1 else -1)
                        put("curve_size_m", 0.0)
                    })
                }
            }
            put("capture_plan", buildJsonObject {
                put("mode", captureMode)
                put("scientific_interval_s", 5.0)
                put("commercial_interval_s", 5)
                put("photo_spacing_m", 40.0)
                put("status", "VALID")
            })
        }
        val envelope = M2dWriter.writeInitial(payload, M2dProducer.MAP2DRONE_WEB)
        return MissionDocument.fromEnvelope(envelope).getOrThrow()
    }

    fun envelopeFor(payload: kotlinx.serialization.json.JsonObject): M2dEnvelope =
        M2dWriter.writeInitial(payload, M2dProducer.MAP2DRONE_WEB)
}