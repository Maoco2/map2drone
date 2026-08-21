package com.map2drone.m2d

import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.flight.AircraftCommand
import com.map2drone.m2d.flight.FlightCommand
import com.map2drone.m2d.format.Hashing
import com.map2drone.m2d.log.M2dLogCodes
import com.map2drone.m2d.log.M2dLogReader
import com.map2drone.m2d.log.M2dLogWriter
import com.map2drone.m2d.log.FlightRecord
import com.map2drone.m2d.log.M2dLogResult
import com.map2drone.m2d.log.PlatformMetadata
import com.map2drone.m2d.mission.MissionPhase
import com.map2drone.m2d.rtk.RtkSnapshot
import com.map2drone.m2d.rtk.RtkStatus
import com.map2drone.m2d.safety.SafetyState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class M2dLogTest {

    private fun telemetry(battery: Double = 95.0, index: Int = 1): TelemetrySnapshot =
        TelemetrySnapshot(
            timestampMs = 0,
            latitude = 37.10,
            longitude = -3.60 + index * 0.001,
            altitudeMslMeters = 100.0,
            headingDeg = 90.0,
            groundSpeedMps = 6.8,
            batteryPercent = battery,
            gpsStatus = GpsStatus.RTK_FIXED,
            rtk = RtkSnapshot(RtkStatus.RTK_FIXED),
            isArmed = true,
            mode = "AUTO",
        )

    private fun sessionId() = ByteArray(16) { it.toByte() }
    private fun lineageId() = ByteArray(16) { (it + 16).toByte() }
    private fun sha() = ByteArray(32) { (it + 32).toByte() }

    @Test
    fun writeAndReadRoundTrip() {
        val writer = M2dLogWriter(sessionId(), lineageId(), missionVersion = 1, payloadSha256 = sha(), startedAtMs = 1000, samplePeriodMs = 250)
        writer.writeTelemetry(telemetry(), 250)
        writer.writeWaypointEntered(0, 500)
        writer.writePhoto(0, true, 750)
        writer.writeState(MissionPhase.ACTIVE, SafetyState.NOMINAL, GpsStatus.RTK_FIXED, RtkStatus.RTK_FIXED, armed = true, dtMs = 1000)
        writer.writeCommand(FlightCommand.Aircraft(AircraftCommand.Goto(37.1, -3.6, 100.0, 90.0)), success = true, dtMs = 1250)
        writer.writeEvent(0x1001, "warning: low battery", 1500)

        val bytes = writer.finish()
        val result = M2dLogReader.read(bytes)
        assertIs<M2dLogResult.Success>(result)
        val log = result.log

        assertEquals(1, log.missionVersion)
        assertEquals(250, log.samplePeriodMs)
        assertTrue(log.sessionId.contentEquals(sessionId()))
        assertTrue(log.lineageId.contentEquals(lineageId()))
        assertEquals(6, log.recordCount)
        assertIs<FlightRecord.Telemetry>(log.records[0])
        assertEquals(37.10, (log.records[0] as FlightRecord.Telemetry).snapshot.latitude, 1e-9)
        assertEquals(0, (log.records[1] as FlightRecord.WaypointEntered).index)
        assertTrue((log.records[2] as FlightRecord.Photo).success)
        assertEquals(M2dLogCodes.CMD_GOTO, (log.records[4] as FlightRecord.Command).code)
        assertEquals("warning: low battery", (log.records[5] as FlightRecord.Event).message)
    }

    @Test
    fun writeAndReadPlatformRecord() {
        val writer = M2dLogWriter(sessionId(), lineageId(), missionVersion = 1, payloadSha256 = sha(), startedAtMs = 1000, samplePeriodMs = 250)
        writer.writePlatform(PlatformMetadata(generation = "MSDK V4", model = "MAVIC_AIR_2S", firmwareVersion = "04.18.00.18"), 0)
        writer.writeTelemetry(telemetry(), 250)

        val bytes = writer.finish()
        val result = M2dLogReader.read(bytes)
        assertIs<M2dLogResult.Success>(result)
        val log = result.log

        assertEquals(2, log.recordCount)
        val platform = log.records[0] as FlightRecord.Platform
        assertEquals("MSDK V4", platform.generation)
        assertEquals("MAVIC_AIR_2S", platform.model)
        assertEquals("04.18.00.18", platform.firmwareVersion)
        assertEquals(0, platform.dtMs)
    }

    @Test
    fun platformRecordWithNullsRoundTrips() {
        val writer = M2dLogWriter(sessionId(), lineageId(), 1, sha(), 1000, 250)
        writer.writePlatform(PlatformMetadata(generation = "MSDK V4"), 0)
        val bytes = writer.finish()
        val result = M2dLogReader.read(bytes)
        assertIs<M2dLogResult.Success>(result)
        val platform = result.log.records[0] as FlightRecord.Platform
        assertEquals("MSDK V4", platform.generation)
        assertEquals(null, platform.model)
        assertEquals(null, platform.firmwareVersion)
    }

    @Test
    fun tamperedBodyFailsChecksum() {
        val writer = M2dLogWriter(sessionId(), lineageId(), 1, sha(), 1000, 250)
        writer.writeTelemetry(telemetry(), 250)
        val bytes = writer.finish()
        bytes[32] = (bytes[32].toInt() xor 0xFF).toByte() // corrupt a header byte
        val result = M2dLogReader.read(bytes)
        assertIs<M2dLogResult.Invalid>(result)
    }

    @Test
    fun tamperedRecordCountFails() {
        val writer = M2dLogWriter(sessionId(), lineageId(), 1, sha(), 1000, 250)
        writer.writeTelemetry(telemetry(), 250)
        val bytes = writer.finish()
        // Footer record_count is the last 36 bytes; corrupt the first footer byte.
        val footerStart = bytes.size - 36
        bytes[footerStart] = 99
        val result = M2dLogReader.read(bytes)
        assertIs<M2dLogResult.Invalid>(result)
    }

    @Test
    fun invalidPayloadShaLengthRejectedAtConstruction() {
        val invalidSha = ByteArray(16)
        try {
            M2dLogWriter(sessionId(), lineageId(), 1, invalidSha, 1000, 250)
            assertTrue(false, "expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("payload_sha256"))
        }
    }
}