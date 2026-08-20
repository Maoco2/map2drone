package com.map2drone.m2d

import com.map2drone.m2d.format.M2dConstants
import com.map2drone.m2d.format.M2dEnvelope
import com.map2drone.m2d.format.M2dProducer
import com.map2drone.m2d.format.M2dReadResult
import com.map2drone.m2d.format.M2dReader
import com.map2drone.m2d.format.M2dWriter
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class M2dCodecTest {

    private val payload = buildJsonObject {
        put("schema_version", "1.0")
        put("mission_type", "grid")
        put("mission_id", "m-42")
        put("name", "Grid X")
        put("created_at", "2026-08-19T09:00:00Z")
        put("parameters", buildJsonObject { put("altitude_m", 100.0) })
    }

    @Test
    fun writeInitialProducesVersion1Envelope() {
        val envelope = M2dWriter.writeInitial(payload, M2dProducer.MAP2DRONE_WEB)
        assertEquals(M2dConstants.FORMAT, envelope.format)
        assertEquals(M2dConstants.FORMAT_VERSION, envelope.formatVersion)
        assertEquals("m-42", envelope.mission.lineageId)
        assertEquals(1, envelope.mission.version)
        assertEquals(null, envelope.mission.parentVersion)
        assertEquals(M2dProducer.MAP2DRONE_WEB.wire, envelope.mission.producer)
        assertEquals(null, envelope.mission.modifiedAt)
        assertEquals(null, envelope.mission.modificationReason)
        assertEquals(M2dConstants.filename("m-42", 1), envelope.filename())
        assertEquals("m-42_0001.m2d", envelope.filename())
    }

    @Test
    fun roundTripSerializesAndValidates() {
        val envelope = M2dWriter.writeInitial(payload, M2dProducer.MAP2DRONE_WEB)
        val serialized = M2dWriter.serialize(envelope)
        val result = M2dReader.read(serialized)
        assertIs<M2dReadResult.Success>(result)
        assertEquals("m-42", result.envelope.mission.lineageId)
    }

    @Test
    fun readerRejectsTamperedSha256() {
        val envelope = M2dWriter.writeInitial(payload, M2dProducer.MAP2DRONE_WEB)
        val tampered = envelope.copy(sha256 = "0".repeat(64))
        val result = M2dReader.read(tampered)
        assertIs<M2dReadResult.Invalid>(result)
        assertTrue(result.reason.contains("sha256"))
    }

    @Test
    fun readerRejectsUnsupportedFormatVersion() {
        val envelope = M2dWriter.writeInitial(payload, M2dProducer.MAP2DRONE_WEB)
        val unsupported = envelope.copy(formatVersion = "9.9")
        val result = M2dReader.read(unsupported)
        assertIs<M2dReadResult.Invalid>(result)
    }

    @Test
    fun newVersionNeverOverwritesPrevious() {
        val v1 = M2dWriter.writeInitial(payload, M2dProducer.MAP2DRONE_WEB)
        val edited = buildJsonObject {
            put("schema_version", "1.0")
            put("mission_type", "grid")
            put("mission_id", "m-42")
            put("name", "Grid X")
            put("created_at", "2026-08-19T09:00:00Z")
            put("parameters", buildJsonObject { put("altitude_m", 120.0) })
        }
        val v2 = M2dWriter.writeNewVersion(
            previous = v1,
            newPayload = edited,
            producer = M2dProducer.MAP2DRONE_FLIGHT,
            modificationReason = "altitude changed",
            modifiedAt = "2026-08-19T11:00:00Z",
        )

        // Lineage preserved; version bumped; parent linked; v1 untouched.
        assertEquals(v1.mission.lineageId, v2.mission.lineageId)
        assertEquals(2, v2.mission.version)
        assertEquals(1, v2.mission.parentVersion)
        assertEquals(M2dProducer.MAP2DRONE_FLIGHT.wire, v2.mission.producer)
        assertEquals("altitude changed", v2.mission.modificationReason)
        assertEquals("2026-08-19T11:00:00Z", v2.mission.modifiedAt)
        assertEquals(v1.mission.createdAt, v2.mission.createdAt)
        assertTrue(v2.sha256 != v1.sha256)
        assertEquals(1, v1.mission.version)
        assertEquals(null, v1.mission.modifiedAt)
        assertEquals("m-42_0002.m2d", v2.filename())

        // Both versions round-trip through the reader.
        assertIs<M2dReadResult.Success>(M2dReader.read(v2))
        assertIs<M2dReadResult.Success>(M2dReader.read(v1))
    }

    @Test
    fun lineageStableWithoutMissionIdUsesCreatedAtAnchor() {
        val noId = buildJsonObject {
            put("schema_version", "1.0")
            put("created_at", "2026-08-19T09:00:00Z")
            put("name", "Mission")
        }
        val edited = buildJsonObject {
            put("schema_version", "1.0")
            put("created_at", "2026-08-19T09:00:00Z")
            put("name", "Mission")
            put("extra", "changed")
        }
        val a = M2dWriter.writeInitial(noId, M2dProducer.MAP2DRONE_WEB)
        val b = M2dWriter.writeInitial(edited, M2dProducer.MAP2DRONE_WEB)
        assertEquals(a.mission.lineageId, b.mission.lineageId)
        // Both are UUIDv5 anchored on created_at, stable across edits.
        assertTrue(a.mission.lineageId.isNotEmpty())
    }
}