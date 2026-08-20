package com.map2drone.flight

import com.map2drone.flight.mission.MissionRepository
import com.map2drone.m2d.format.M2dConstants
import com.map2drone.m2d.format.M2dWriter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class MissionRepositoryTest {

    @Test
    fun validMissionLoadsIntoDocument() {
        val raw = TestMissions.envelopeJson(waypointCount = 5)
        val document = MissionRepository.open(raw).getOrThrow()
        assertEquals(5, document.waypoints.size)
        assertEquals("Corridor 12A", document.name)
        assertEquals(1, document.missionVersion)
        assertTrue(document.totalDistanceMeters > 0.0)
    }

    @Test
    fun tamperedChecksumIsRejected() {
        val tampered = TestMissions.envelope(waypointCount = 3).copy(sha256 = "0".repeat(64))
        val raw = M2dWriter.serialize(tampered)
        val result = MissionRepository.open(raw)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("sha256 mismatch"))
    }

    @Test
    fun unsupportedFormatVersionIsRejected() {
        val unsupported = TestMissions.envelope().copy(formatVersion = "9.9")
        val raw = M2dWriter.serialize(unsupported)
        val result = MissionRepository.open(raw)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("format_version"))
    }

    @Test
    fun malformedJsonIsRejected() {
        val result = MissionRepository.open("{ not json")
        assertTrue(result.isFailure)
    }

    @Test
    fun wrongFormatMarkerIsRejected() {
        val wrong = TestMissions.envelope().copy(format = "OTHER")
        val result = MissionRepository.open(M2dWriter.serialize(wrong))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("format"))
    }

    @Test
    fun documentReferencesTheSameChecksumAndLineage() {
        val document = MissionRepository.open(TestMissions.envelopeJson()).getOrThrow()
        assertEquals(M2dConstants.FORMAT, document.envelope.format)
        assertEquals(64, document.envelope.sha256.length)
        assertTrue(document.lineageId.isNotBlank())
    }
}