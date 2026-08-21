package com.map2drone.dji

import com.map2drone.dji.bridge.DjiStubVirtualStickResult
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Fase 13C-C — the pure [DjiVirtualStickCommandSession] must enforce the 13C-C
 * invariants over [TestFakeBridge]: velocity-only config with read-back, ZERO
 * hold as the default source, envelope clamp before the bridge, watchdog +
 * per-command timeout, DJI rejection counting, pilot override, disconnect and
 * emergency shutdown (neutral hold + disable). Uses virtual time + an injected
 * monotonic clock.
 */
class DjiVirtualStickCommandSessionTest {

    private fun connectedBridge(): TestFakeBridge = TestFakeBridge().also {
        it.connected = true
        it.virtualStickEnabled = true
        it.virtualStickAvailable = true
    }

    private fun config() = DjiVirtualStickCommandConfig()

    @Test
    fun `refuses when virtual stick is not enabled`() = runTest {
        var now = 0L
        val bridge = connectedBridge().also { it.virtualStickEnabled = false }
        val session = DjiVirtualStickCommandSession(bridge, config(), now = { now })
        val result = session.start(HeartbeatSource)
        assertEquals(DjiVirtualStickCommandSession.ERROR_NOT_ENABLED, result.reason)
        assertTrue(bridge.vsConfigureCalls.isEmpty())
        assertTrue(bridge.vsCommandCalls.isEmpty())
    }

    @Test
    fun `refuses with no product connected`() = runTest {
        var now = 0L
        val bridge = TestFakeBridge() // disconnected
        val session = DjiVirtualStickCommandSession(bridge, config(), now = { now })
        val result = session.start(HeartbeatSource)
        assertEquals(DjiVirtualStickCommandSession.ERROR_NO_PRODUCT, result.reason)
    }

    @Test
    fun `refuses while flying or armed`() = runTest {
        var now = 0L
        val bridge = connectedBridge().also { it.virtualStickArmed = true }
        val session = DjiVirtualStickCommandSession(bridge, config(), now = { now })
        val result = session.start(HeartbeatSource)
        assertEquals(DjiVirtualStickCommandSession.ERROR_BLOCKED_FLYING, result.reason)
        assertTrue(bridge.vsCommandCalls.isEmpty())
    }

    @Test
    fun `config read-back mismatch blocks the stream`() = runTest {
        var now = 0L
        val bridge = connectedBridge()
        bridge.vsConfigureResult = {
            DjiStubVirtualStickResult(
                djiErrorDescription = DjiVirtualStickCommandSession.CONFIG_MISMATCH,
                stateBefore = bridge.vsSnapshot(),
                stateAfter = bridge.vsSnapshot(),
                anomaly = "read-back mismatch",
            )
        }
        val session = DjiVirtualStickCommandSession(bridge, config(), now = { now })
        val result = session.start(HeartbeatSource)
        assertEquals(DjiVirtualStickCommandSession.REASON_CONFIG_MISMATCH, result.reason)
        assertEquals(0, result.commandsSent)
        assertTrue(bridge.vsCommandCalls.isEmpty(), "no commands after config mismatch")
        assertNull(result.disableConfirmed)
    }

    @Test
    fun `heartbeat stream sends only zero velocity until operator stop`() = runTest {
        var now = 0L
        val bridge = connectedBridge()
        val session = DjiVirtualStickCommandSession(bridge, config(), now = { now })
        val commands = mutableListOf<DjiStubVirtualStickCommandResult>()
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = session.start(HeartbeatSource) { commands += it } }
        runCurrent()
        advanceTimeBy(300)
        session.requestStop()
        advanceTimeBy(1_000)
        job.join()

        assertNotNull(result)
        assertEquals(DjiVirtualStickCommandSession.REASON_OPERATOR_STOP, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.IDLE, result!!.finalState)
        assertEquals(true, result!!.disableConfirmed)
        assertEquals(1, bridge.vsConfigureCalls.size)
        assertTrue(commands.isNotEmpty())
        assertTrue(
            bridge.vsCommandCalls.all { it == DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND },
            "heartbeat emits ZERO-VELOCITY only",
        )
    }

    @Test
    fun `three consecutive rejections trigger emergency disable`() = runTest {
        var now = 0L
        val bridge = connectedBridge()
        bridge.vsCommandResult = {
            DjiStubVirtualStickCommandResult(accepted = false, djiErrorCode = 1200, djiErrorDescription = "Unknown command")
        }
        val session = DjiVirtualStickCommandSession(bridge, config(), now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = session.start(HeartbeatSource) }
        runCurrent()
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickCommandSession.REASON_DJI_REJECTION, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.EMERGENCY, result!!.finalState)
        assertEquals(true, result!!.disableConfirmed)
        assertEquals(3, result!!.consecutiveFailures)
        assertEquals(1200, result!!.lastErrorCode)
    }

    @Test
    fun `command timeout trips the watchdog`() = runTest {
        var now = 0L
        val bridge = connectedBridge()
        bridge.vsCommandStall = true
        val session = DjiVirtualStickCommandSession(bridge, config(), now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = session.start(HeartbeatSource) }
        runCurrent()
        now = 500
        advanceTimeBy(500) // timeout 1
        now = 600
        advanceTimeBy(500) // timeout 2 -> heartbeat exceeded -> watchdog
        now = 1_600
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickCommandSession.REASON_WATCHDOG_TIMEOUT, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.EMERGENCY, result!!.finalState)
    }

    @Test
    fun `simulate heartbeat loss trips the watchdog`() = runTest {
        var now = 0L
        val bridge = connectedBridge()
        val session = DjiVirtualStickCommandSession(bridge, config(), now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = session.start(HeartbeatSource) }
        runCurrent()
        session.simulateHeartbeatLoss(5_000)
        now = 5_100
        advanceTimeBy(5_200)
        now = 6_000
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickCommandSession.REASON_WATCHDOG_TIMEOUT, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.EMERGENCY, result!!.finalState)
    }

    @Test
    fun `pilot disabling vs mid-stream stops without further commands`() = runTest {
        var now = 0L
        val bridge = connectedBridge()
        val session = DjiVirtualStickCommandSession(bridge, config(), now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = session.start(HeartbeatSource) }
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
    fun `disconnect mid-stream stops with connection lost`() = runTest {
        var now = 0L
        val bridge = connectedBridge()
        val session = DjiVirtualStickCommandSession(bridge, config(), now = { now })
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = session.start(HeartbeatSource) }
        runCurrent()
        advanceTimeBy(200)
        bridge.connected = false
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickCommandSession.REASON_CONNECTION_LOST, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.EMERGENCY, result!!.finalState)
    }

    @Test
    fun `envelope clamp is applied before the bridge sees the command`() = runTest {
        var now = 0L
        val bridge = connectedBridge()
        val session = DjiVirtualStickCommandSession(bridge, config(), now = { now })
        val source = DjiVirtualStickCommandSource { DjiVirtualStickCommand(100f, 100f, 100f, 100f) }
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = session.start(source) }
        runCurrent()
        advanceTimeBy(200)
        session.requestStop()
        advanceTimeBy(1_000)
        job.join()

        val sent = bridge.vsCommandCalls.first()
        assertEquals(3f, sent.pitch)
        assertEquals(3f, sent.roll)
        assertEquals(30f, sent.yaw)
        assertEquals(1f, sent.verticalThrottle)
        assertEquals(DjiVirtualStickCommandSession.REASON_OPERATOR_STOP, result!!.reason)
    }

    @Test
    fun `source exhaustion ends the stream gracefully`() = runTest {
        var now = 0L
        val bridge = connectedBridge()
        val session = DjiVirtualStickCommandSession(bridge, config(), now = { now })
        val source = DjiVirtualStickCommandSource { seq ->
            if (seq < 3) DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND else null
        }
        var result: DjiVirtualStickStreamResult? = null
        val job = launch { result = session.start(source) }
        runCurrent()
        advanceTimeBy(1_000)
        job.join()

        assertEquals(DjiVirtualStickCommandSession.REASON_SOURCE_EXHAUSTED, result!!.reason)
        assertEquals(DjiVirtualStickSessionState.IDLE, result!!.finalState)
        assertEquals(3, result!!.acceptedCount)
    }
}
