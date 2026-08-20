package com.map2drone.flight

import com.map2drone.flight.library.MissionIntegrity
import com.map2drone.flight.library.classifyIntegrity
import kotlin.test.Test
import kotlin.test.assertEquals

class MissionIntegrityTest {

    @Test
    fun validMissionClassifiesValid() {
        assertEquals(MissionIntegrity.VALID, classifyIntegrity(TestMissions.envelopeJson()))
    }

    @Test
    fun tamperedPayloadIsChecksumError() {
        val raw = TestMissions.envelopeJson(name = "Corridor 12A")
        val tampered = raw.replace("Corridor 12A", "Corridor 12B")
        assertEquals(MissionIntegrity.CHECKSUM_ERROR, classifyIntegrity(tampered))
    }

    @Test
    fun unsupportedFormatVersionIsUnsupported() {
        val raw = TestMissions.envelopeJson()
        val tampered = raw.replace(
            Regex("\"format_version\"\\s*:\\s*\"1\\.0\""),
            "\"format_version\": \"99.0\"",
        )
        assertEquals(MissionIntegrity.UNSUPPORTED_VERSION, classifyIntegrity(tampered))
    }

    @Test
    fun garbageIsReadError() {
        assertEquals(MissionIntegrity.READ_ERROR, classifyIntegrity("{ not json"))
    }
}