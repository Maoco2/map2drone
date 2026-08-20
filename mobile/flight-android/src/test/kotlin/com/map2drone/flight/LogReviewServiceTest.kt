package com.map2drone.flight

import com.map2drone.flight.review.LogIntegrity
import com.map2drone.flight.review.LogReviewService
import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.log.M2dLogWriter
import com.map2drone.m2d.mission.MissionPhase
import com.map2drone.m2d.rtk.RtkSnapshot
import com.map2drone.m2d.rtk.RtkStatus
import com.map2drone.m2d.safety.SafetyState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LogReviewServiceTest {

    private fun writer(): M2dLogWriter = M2dLogWriter(
        sessionId = ByteArray(16) { (it + 1).toByte() },
        lineageId = ByteArray(16) { (it + 11).toByte() },
        missionVersion = 2,
        payloadSha256 = ByteArray(32) { (it + 21).toByte() },
        startedAtMs = 0,
        samplePeriodMs = 100,
    )

    private fun buildValidLog(): ByteArray {
        val w = writer()
        w.writeState(MissionPhase.READY, SafetyState.NOMINAL, GpsStatus.RTK_FIXED, RtkStatus.RTK_FIXED, false, 0)
        w.writeTelemetry(
            TelemetrySnapshot(
                timestampMs = 100, latitude = 37.10, longitude = -3.60, altitudeMslMeters = 100.0,
                headingDeg = 90.0, groundSpeedMps = 10.0, batteryPercent = 100.0,
                gpsStatus = GpsStatus.RTK_FIXED, rtk = RtkSnapshot(RtkStatus.RTK_FIXED),
                isArmed = true, mode = "FLYING",
            ),
            100,
        )
        w.writeWaypointEntered(0, 200)
        w.writePhoto(0, true, 300)
        w.writePhoto(1, true, 400)
        w.writeCommand(
            com.map2drone.m2d.flight.FlightCommand.Aircraft(com.map2drone.m2d.flight.AircraftCommand.TakeOff(100.0)),
            true,
            500,
        )
        return w.finish()
    }

    @Test
    fun validLogSummarizesTimeline() {
        val summary = LogReviewService.review(buildValidLog())
        assertEquals(LogIntegrity.VALID, summary.integrity)
        assertEquals(6, summary.log?.recordCount)
        assertEquals(1, summary.waypointsEntered)
        assertEquals(2, summary.photosCaptured)
        assertTrue(summary.commands >= 1)
        assertTrue(summary.stateEvents >= 1)
        assertTrue(summary.timeline.any { it.label == "State" })
        assertTrue(summary.timeline.any { it.label == "Command" })
    }

    @Test
    fun tamperedBodyIsChecksumError() {
        val bytes = buildValidLog()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 0xFF).toByte()
        val summary = LogReviewService.review(bytes)
        assertEquals(LogIntegrity.CHECKSUM_ERROR, summary.integrity)
        assertTrue(summary.error != null)
    }

    @Test
    fun unsupportedFormatVersionIsUnsupported() {
        val bytes = buildValidLog()
        // MAGIC(4) + format_version(u16) → offsets 4..5.
        bytes[4] = 0
        bytes[5] = 99
        val summary = LogReviewService.review(bytes)
        assertEquals(LogIntegrity.UNSUPPORTED_VERSION, summary.integrity)
    }

    @Test
    fun emptyBytesIsReadError() {
        val summary = LogReviewService.review(ByteArray(0))
        assertEquals(LogIntegrity.READ_ERROR, summary.integrity)
    }
}