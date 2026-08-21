package com.map2drone.dji

import com.map2drone.dji.bridge.DjiStubGpsStatus
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Fase 13C-D (D-0) — the SAME [DjiVirtualStickCommandSession] controller that
 * will run on real hardware in D-1, driven against [TestFakeBridge] (no DJI).
 * Every safety event must produce an explicit abort/stop transition and a final
 * ZERO hold + Disable VS; it must never continue silently.
 */
class DjiVirtualStickMovementSessionTest {

    private fun airborneBridge(): TestFakeBridge = TestFakeBridge().also {
        it.connected = true
        it.virtualStickEnabled = true
        it.virtualStickAvailable = true
        it.virtualStickArmed = true
        it.virtualStickFlying = true
        it.virtualStickRcConnected = true
    }

    private fun movementState(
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

    private fun session(
        bridge: TestFakeBridge,
        movement: () -> DjiStubMovementState?,
        now: () -> Long,
    ) = DjiVirtualStickCommandSession(
        bridge = bridge,
        config = DjiVirtualStickCommandConfig.MOVEMENT,
        movementConfig = DjiVirtualStickMovementConfig(),
        movementState = movement,
        now = now,
    )

    @Test
    fun `movement stream clamps and interleaves zero between setpoints`() = runTest {
        var now = 0L
        val bridge = airborneBridge()
        val s = session(bridge, movement = { movementState() }, now = { now })
        val sourceCommands = listOf(
            DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND,
            DjiVirtualStickCommand(2.0f, 0f, 0f, 0f), // clamp to 0.5 under MOVEMENT envelope
            DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND,
        )
        var i = 0
        val source = DjiVirtualStickCommandSource { if (i < sourceCommands.size) sourceCommands[i++] else null }
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = s.start(source) }
        runCurrent()
        advanceTimeBy(1_000)
        job.join()

        assertNotNull(result)
        assertEquals(DjiVirtualStickCommandSession.REASON_SOURCE_EXHAUSTED, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.IDLE, result!!.finalState)
        assertEquals(true, result!!.disableConfirmed)
        val sent = bridge.vsCommandCalls
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, sent[0])
        assertEquals(DjiVirtualStickCommand(0.5f, 0f, 0f, 0f), sent[1], "envelope clamps 2.0 → 0.5")
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, sent[2])
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, sent.last(), "final ZERO hold before disable")
        assertEquals(false, bridge.vsSetCalls.last(), "VS disabled at the end")
    }

    @Test
    fun `radius exceeded aborts with explicit reason`() = runTest {
        var now = 0L
        val bridge = airborneBridge()
        var movement: DjiStubMovementState? = movementState()
        val s = session(bridge, movement = { movement }, now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = s.start(HeartbeatSource) }
        runCurrent()
        movement = movementState(latitude = 41.3901) // ~11 m away
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickMovementAbort.RADIUS_EXCEEDED, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.EMERGENCY, result!!.finalState)
        assertEquals(true, result!!.disableConfirmed)
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, bridge.vsCommandCalls.last())
    }

    @Test
    fun `altitude out of band aborts`() = runTest {
        var now = 0L
        val bridge = airborneBridge()
        var movement: DjiStubMovementState? = movementState()
        val s = session(bridge, movement = { movement }, now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = s.start(HeartbeatSource) }
        runCurrent()
        movement = movementState(altitudeMsl = 104.5) // relative 4.5 m > 3 m
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickMovementAbort.ALTITUDE_OUT_OF_BAND, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.EMERGENCY, result!!.finalState)
        assertEquals(true, result!!.disableConfirmed)
    }

    @Test
    fun `excessive ground speed aborts`() = runTest {
        var now = 0L
        val bridge = airborneBridge()
        var movement: DjiStubMovementState? = movementState()
        val s = session(bridge, movement = { movement }, now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = s.start(HeartbeatSource) }
        runCurrent()
        movement = movementState(groundSpeed = 2.0)
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickMovementAbort.GROUND_SPEED_EXCEEDED, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.EMERGENCY, result!!.finalState)
    }

    @Test
    fun `degraded gnss aborts`() = runTest {
        var now = 0L
        val bridge = airborneBridge()
        var movement: DjiStubMovementState? = movementState()
        val s = session(bridge, movement = { movement }, now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = s.start(HeartbeatSource) }
        runCurrent()
        movement = movementState(gps = DjiStubGpsStatus.NOT_FIXED)
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickMovementAbort.GNSS_DEGRADED, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.EMERGENCY, result!!.finalState)
    }

    @Test
    fun `telemetry gap aborts`() = runTest {
        var now = 0L
        val bridge = airborneBridge()
        var movement: DjiStubMovementState? = movementState()
        val s = session(bridge, movement = { movement }, now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = s.start(HeartbeatSource) }
        runCurrent()
        movement = null // telemetry stops
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickMovementAbort.TELEMETRY_GAP, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.EMERGENCY, result!!.finalState)
    }

    @Test
    fun `rc disconnect aborts`() = runTest {
        var now = 0L
        val bridge = airborneBridge()
        val s = session(bridge, movement = { movementState() }, now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = s.start(HeartbeatSource) }
        runCurrent()
        bridge.virtualStickRcConnected = false
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickMovementAbort.RC_DISCONNECTED, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.EMERGENCY, result!!.finalState)
        assertEquals(true, result!!.disableConfirmed)
    }

    @Test
    fun `command timeout trips the watchdog in movement mode`() = runTest {
        var now = 0L
        val bridge = airborneBridge()
        bridge.vsCommandStall = true
        val s = session(bridge, movement = { movementState() }, now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = s.start(HeartbeatSource) }
        runCurrent()
        now = 500
        advanceTimeBy(500) // timeout 1
        now = 600
        advanceTimeBy(500) // timeout 2 → heartbeat exceeded
        now = 1_600
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickCommandSession.REASON_WATCHDOG_TIMEOUT, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.EMERGENCY, result!!.finalState)
    }

    @Test
    fun `two consecutive failures trigger emergency`() = runTest {
        var now = 0L
        val bridge = airborneBridge()
        bridge.vsCommandResult = {
            DjiStubVirtualStickCommandResult(accepted = false, djiErrorCode = 1200, djiErrorDescription = "Unknown command")
        }
        val s = session(bridge, movement = { movementState() }, now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = s.start(HeartbeatSource) }
        runCurrent()
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickCommandSession.REASON_DJI_REJECTION, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.EMERGENCY, result!!.finalState)
        assertEquals(2, result!!.consecutiveFailures)
        assertEquals(true, result!!.disableConfirmed)
    }

    @Test
    fun `pilot override stops without further commands`() = runTest {
        var now = 0L
        val bridge = airborneBridge()
        val s = session(bridge, movement = { movementState() }, now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = s.start(HeartbeatSource) }
        runCurrent()
        advanceTimeBy(200)
        val commandsBefore = bridge.vsCommandCalls.size
        bridge.virtualStickEnabled = false
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickCommandSession.REASON_PILOT_OVERRIDE, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.IDLE, result!!.finalState)
        assertEquals(commandsBefore, bridge.vsCommandCalls.size, "no additional commands after pilot override")
    }

    @Test
    fun `emergency disable stops the stream and disables vs`() = runTest {
        var now = 0L
        val bridge = airborneBridge()
        val s = session(bridge, movement = { movementState() }, now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = s.start(HeartbeatSource) }
        runCurrent()
        advanceTimeBy(200)
        s.requestEmergency()
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickCommandSession.REASON_EMERGENCY, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.EMERGENCY, result!!.finalState)
        assertEquals(true, result!!.disableConfirmed)
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, bridge.vsCommandCalls.last())
    }

    @Test
    fun `movement mode refuses when vs is not enabled`() = runTest {
        var now = 0L
        val bridge = airborneBridge().also { it.virtualStickEnabled = false }
        val s = session(bridge, movement = { movementState() }, now = { now })
        val result = s.start(HeartbeatSource)
        assertEquals(DjiVirtualStickCommandSession.ERROR_NOT_ENABLED, result.reason)
        assertTrue(bridge.vsCommandCalls.isEmpty())
    }

    @Test
    fun `movement mode allows armed and flying aircraft`() = runTest {
        var now = 0L
        val bridge = airborneBridge() // armed + flying
        val s = session(bridge, movement = { movementState() }, now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = s.start(HeartbeatSource) }
        runCurrent()
        advanceTimeBy(300)
        s.requestStop()
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickCommandSession.REASON_OPERATOR_STOP, result!!.reason)
        assertEquals(true, result!!.disableConfirmed)
        assertTrue(bridge.vsCommandCalls.isNotEmpty())
    }
}
