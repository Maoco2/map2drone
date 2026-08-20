package com.map2drone.m2d

import com.map2drone.m2d.format.M2dEnvelope
import com.map2drone.m2d.format.M2dProducer
import com.map2drone.m2d.format.M2dWriter
import com.map2drone.m2d.mission.CaptureMode
import com.map2drone.m2d.mission.MissionDocument
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MissionDocumentTest {

    private fun envelope(): M2dEnvelope {
        val payload = buildJsonObject {
            put("schema_version", "1.0")
            put("mission_type", "linear_corridor")
            put("mission_id", "m-7")
            put("name", "Corridor")
            put("created_at", "2026-08-19T08:00:00Z")
            put("parameters", buildJsonObject {
                put("speed_ms", 6.8)
                put("altitude_m", 100.0)
                put("capture_mode", "TIME")
            })
            putJsonArray("waypoints") {
                add(waypoint(0, 37.10, -3.60, action = 1, curve = 0.0))
                add(waypoint(1, 37.10, -3.55, action = 1, curve = 12.6))
                add(waypoint(2, 37.10, -3.50, action = -1, curve = 12.6))
            }
            put("capture_plan", buildJsonObject {
                put("mode", "TIME")
                put("scientific_interval_s", 5.3)
                put("commercial_interval_s", 5)
                put("photo_spacing_m", 36.4)
                put("status", "VALID")
            })
        }
        return M2dWriter.writeInitial(payload, M2dProducer.MAP2DRONE_WEB)
    }

    private fun waypoint(index: Int, lat: Double, lon: Double, action: Int, curve: Double) = buildJsonObject {
        put("index", index)
        put("latitude", lat)
        put("longitude", lon)
        put("altitude_m", 100.0)
        put("heading_deg", 90.0)
        put("speed_mps", 6.8)
        put("action_type", action)
        put("curve_size_m", curve)
    }

    @Test
    fun documentParsesWaypointsSpeedAndCapturePlan() {
        val doc = MissionDocument.fromEnvelope(envelope()).getOrThrow()
        assertEquals(3, doc.waypoints.size)
        assertEquals("m-7", doc.lineageId)
        assertEquals(1, doc.missionVersion)
        assertEquals("Corridor", doc.name)
        assertEquals("linear_corridor", doc.missionType)
        assertEquals(6.8, doc.speedMps, 1e-9)
        assertEquals(CaptureMode.TIME, doc.capturePlan.mode)
        assertEquals(5.3, doc.capturePlan.intervalSeconds!!, 1e-9)
        assertEquals(0.0, doc.waypoints[0].turnRadiusMeters, 1e-9)
        assertEquals(12.6, doc.waypoints[1].turnRadiusMeters, 1e-9)
        assertTrue(doc.waypoints[0].isPhotoTrigger)
        assertTrue(!doc.waypoints[2].isPhotoTrigger)
        assertTrue(doc.totalDistanceMeters > 8000.0) // ~8.9 km corridor, in-house geodesy
    }

    @Test
    fun documentRejectsInvalidEnvelope() {
        val invalid = envelope().copy(sha256 = "0".repeat(64))
        val result = MissionDocument.fromEnvelope(invalid)
        assertTrue(result.isFailure)
    }
}