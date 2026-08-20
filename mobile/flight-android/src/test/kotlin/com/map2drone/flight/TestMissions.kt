package com.map2drone.flight

import com.map2drone.m2d.format.M2dEnvelope
import com.map2drone.m2d.format.M2dProducer
import com.map2drone.m2d.format.M2dWriter
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Shared mission fixtures for the Android shell JVM tests. */
object TestMissions {

    fun missionPayload(
        waypointCount: Int = 4,
        spacingDeg: Double = 0.001,
        speed: Double = 10.0,
        missionId: String = "m-12a",
        name: String = "Corridor 12A",
    ): JsonElement {
        val startLon = -3.60
        return buildJsonObject {
            put("schema_version", "1.0")
            put("mission_type", "linear_corridor")
            put("mission_id", missionId)
            put("name", name)
            put("created_at", "2026-08-19T09:00:00Z")
            put("parameters", buildJsonObject {
                put("speed_ms", speed)
                put("altitude_m", 100.0)
                put("capture_mode", "TIME")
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
                        put("action_type", 1)
                        put("curve_size_m", 0.0)
                    })
                }
            }
            put("capture_plan", buildJsonObject {
                put("mode", "TIME")
                put("scientific_interval_s", 5.0)
                put("commercial_interval_s", 5)
                put("photo_spacing_m", 40.0)
                put("status", "VALID")
            })
        }
    }

    /** A valid, serialized .m2d for a linear-corridor mission. */
    fun envelopeJson(
        waypointCount: Int = 4,
        spacingDeg: Double = 0.001,
        producer: M2dProducer = M2dProducer.MAP2DRONE_WEB,
        name: String = "Corridor 12A",
    ): String = M2dWriter.serialize(envelope(waypointCount, spacingDeg, producer, name))

    fun envelope(
        waypointCount: Int = 4,
        spacingDeg: Double = 0.001,
        producer: M2dProducer = M2dProducer.MAP2DRONE_WEB,
        name: String = "Corridor 12A",
    ): M2dEnvelope = M2dWriter.writeInitial(missionPayload(waypointCount, spacingDeg, name = name), producer)
}