package com.map2drone.dji

import com.map2drone.dji.bridge.DjiStubGpsStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Fase 13C-D (D-0) — the movement guard is a pure, deterministic function that
 * must abort (never continue silently) on any violation of radius, altitude,
 * ground speed, GNSS, home point or telemetry freshness. Tested on the JVM with
 * no DJI classes.
 */
class DjiVirtualStickMovementGuardTest {

    private val config = DjiVirtualStickMovementConfig()

    private fun state(
        latitude: Double = 41.39,
        longitude: Double = 2.16,
        altitudeMsl: Double = 101.5,
        groundSpeed: Double = 0.1,
        gps: DjiStubGpsStatus = DjiStubGpsStatus.FIXED,
        satellites: Int? = 12,
        homeLat: Double? = 41.39,
        homeLon: Double? = 2.16,
        homeAltMsl: Double? = 100.0,
        receivedAt: Long = 0L,
    ) = DjiStubMovementState(
        latitude = latitude,
        longitude = longitude,
        altitudeMslMeters = altitudeMsl,
        groundSpeedMps = groundSpeed,
        gpsStatus = gps,
        satelliteCount = satellites,
        homeLatitude = homeLat,
        homeLongitude = homeLon,
        homeAltitudeMslMeters = homeAltMsl,
        receivedAtMs = receivedAt,
    )

    @Test
    fun `within bounds is allowed`() {
        val verdict = DjiVirtualStickMovementGuard.evaluate(config, state(), nowMs = 0)
        assertIs<DjiVirtualStickMovementVerdict.Allow>(verdict)
    }

    @Test
    fun `null telemetry aborts with telemetry gap`() {
        val verdict = DjiVirtualStickMovementGuard.evaluate(config, null, nowMs = 0)
        assertEquals(DjiVirtualStickMovementAbort.TELEMETRY_GAP, abortReason(verdict))
    }

    @Test
    fun `stale telemetry aborts with telemetry gap`() {
        val verdict = DjiVirtualStickMovementGuard.evaluate(config, state(receivedAt = 0L), nowMs = 2_000)
        assertEquals(DjiVirtualStickMovementAbort.TELEMETRY_GAP, abortReason(verdict))
    }

    @Test
    fun `degraded gps aborts`() {
        val verdict = DjiVirtualStickMovementGuard.evaluate(
            config,
            state(gps = DjiStubGpsStatus.NOT_FIXED),
            nowMs = 0,
        )
        assertEquals(DjiVirtualStickMovementAbort.GNSS_DEGRADED, abortReason(verdict))
    }

    @Test
    fun `too few satellites aborts`() {
        val verdict = DjiVirtualStickMovementGuard.evaluate(config, state(satellites = 5), nowMs = 0)
        assertEquals(DjiVirtualStickMovementAbort.GNSS_DEGRADED, abortReason(verdict))
    }

    @Test
    fun `missing home point aborts`() {
        val verdict = DjiVirtualStickMovementGuard.evaluate(
            config,
            state(homeLat = null, homeLon = null),
            nowMs = 0,
        )
        assertEquals(DjiVirtualStickMovementAbort.NO_HOME_POINT, abortReason(verdict))
    }

    @Test
    fun `radius exceeded aborts`() {
        // ~11 m north of home (0.0001 deg latitude ≈ 11.1 m), beyond the 3 m radius.
        val verdict = DjiVirtualStickMovementGuard.evaluate(config, state(latitude = 41.3901), nowMs = 0)
        assertEquals(DjiVirtualStickMovementAbort.RADIUS_EXCEEDED, abortReason(verdict))
    }

    @Test
    fun `altitude below band aborts`() {
        // relative altitude 0.5 m < min 1.0 m.
        val verdict = DjiVirtualStickMovementGuard.evaluate(config, state(altitudeMsl = 100.5), nowMs = 0)
        assertEquals(DjiVirtualStickMovementAbort.ALTITUDE_OUT_OF_BAND, abortReason(verdict))
    }

    @Test
    fun `altitude above band aborts`() {
        // relative altitude 4.5 m > max 3.0 m.
        val verdict = DjiVirtualStickMovementGuard.evaluate(config, state(altitudeMsl = 104.5), nowMs = 0)
        assertEquals(DjiVirtualStickMovementAbort.ALTITUDE_OUT_OF_BAND, abortReason(verdict))
    }

    @Test
    fun `excessive ground speed aborts`() {
        val verdict = DjiVirtualStickMovementGuard.evaluate(config, state(groundSpeed = 2.0), nowMs = 0)
        assertEquals(DjiVirtualStickMovementAbort.GROUND_SPEED_EXCEEDED, abortReason(verdict))
    }

    @Test
    fun `altitude check is skipped when home altitude is unknown`() {
        // Radius/ground-speed are fine; home altitude null → altitude check skipped → Allow.
        val verdict = DjiVirtualStickMovementGuard.evaluate(config, state(homeAltMsl = null), nowMs = 0)
        assertIs<DjiVirtualStickMovementVerdict.Allow>(verdict)
    }

    @Test
    fun `haversine distance is sane`() {
        assertEquals(0.0, DjiVirtualStickMovementGuard.haversineMeters(0.0, 0.0, 0.0, 0.0), absoluteTolerance = 1e-6)
        // 0.001 degree of latitude ≈ 111.2 m.
        val d = DjiVirtualStickMovementGuard.haversineMeters(0.0, 0.0, 0.001, 0.0)
        assertTrue(d > 110.0 && d < 113.0, "expected ~111.2 m, got $d")
    }

    @Test
    fun `hover script returns to zero between every axis and fits the movement envelope`() {
        val commands = DjiVirtualStickScripts.HOVER_MOVEMENT_MINIMAL.map { it.command }
        val config = DjiVirtualStickCommandConfig.MOVEMENT
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, commands.first())
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, commands.last())
        commands.forEach { command ->
            assertEquals(command, DjiVirtualStickEnvelope.clamp(config, command), "script fits the reduced envelope")
        }
        // Non-zero segments appear only at odd indices; ZERO between every one of them.
        commands.forEachIndexed { index, command ->
            if (index % 2 == 0) {
                assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, command, "even segment $index is ZERO")
            }
        }
    }

    private fun abortReason(verdict: DjiVirtualStickMovementVerdict): String =
        (verdict as DjiVirtualStickMovementVerdict.Abort).reason
}
