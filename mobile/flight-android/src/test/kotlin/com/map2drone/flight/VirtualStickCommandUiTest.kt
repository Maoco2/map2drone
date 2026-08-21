package com.map2drone.flight

import com.map2drone.dji.DjiStubVirtualStickCommandResult
import com.map2drone.dji.DjiVirtualStickCommandConfig
import com.map2drone.dji.DjiVirtualStickSessionState
import com.map2drone.dji.DjiVirtualStickStreamResult
import com.map2drone.flight.platform.VirtualStickCommandUiState
import com.map2drone.flight.platform.mapVirtualStickCommandResult
import com.map2drone.flight.platform.mapVirtualStickStreamResult
import com.map2drone.flight.platform.modesLabel
import com.map2drone.flight.ui.virtualStickCommandRows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Fase 13C-C — the connection-test UI state must carry the command stream state
 * and the pure mappers/renderers must surface the normalized per-command result
 * and the stream end result (reason, disable confirmation, anomaly).
 */
class VirtualStickCommandUiTest {

    @Test
    fun `default ui state starts idle`() {
        val vc = VirtualStickCommandUiState()
        assertEquals("IDLE", vc.status)
        assertEquals("IDLE", virtualStickCommandRows(vc).toMap()["Status"])
    }

    @Test
    fun `command result mapper surfaces accepted with values`() {
        val mapped = mapVirtualStickCommandResult(
            VirtualStickCommandUiState(),
            DjiStubVirtualStickCommandResult(
                sequence = 4,
                accepted = true,
                pitch = 0f,
                roll = 0f,
                yaw = 0f,
                verticalThrottle = 0f,
            ),
        )
        assertEquals(4, mapped.sequence)
        assertEquals("SUCCESS", mapped.lastOutcome)
        assertEquals(true, mapped.lastAccepted)
        assertEquals(false, mapped.lastClamped)
    }

    @Test
    fun `command result mapper surfaces timeout`() {
        val mapped = mapVirtualStickCommandResult(
            VirtualStickCommandUiState(),
            DjiStubVirtualStickCommandResult(accepted = false, djiErrorDescription = "VS_COMMAND_TIMEOUT"),
        )
        assertEquals("TIMEOUT", mapped.lastOutcome)
    }

    @Test
    fun `command result mapper surfaces rejection with exact code`() {
        val mapped = mapVirtualStickCommandResult(
            VirtualStickCommandUiState(),
            DjiStubVirtualStickCommandResult(accepted = false, djiErrorCode = 1200, djiErrorDescription = "Unknown command"),
        )
        assertEquals("REJECTED", mapped.lastOutcome)
        assertEquals(1200, mapped.lastErrorCode)
    }

    @Test
    fun `stream result mapper surfaces emergency with disable confirmed`() {
        val mapped = mapVirtualStickStreamResult(
            VirtualStickCommandUiState(),
            DjiVirtualStickStreamResult(
                reason = "WATCHDOG_TIMEOUT",
                finalState = DjiVirtualStickSessionState.EMERGENCY,
                commandsSent = 5,
                acceptedCount = 4,
                consecutiveFailures = 2,
                disableRequested = true,
                disableConfirmed = true,
                anomaly = "heartbeat exceeded",
            ),
            DjiVirtualStickCommandConfig(),
        )
        assertEquals("EMERGENCY", mapped.status)
        assertEquals("WATCHDOG_TIMEOUT", mapped.lastReason)
        assertEquals(true, mapped.disableConfirmed)
        assertEquals("heartbeat exceeded", mapped.anomaly)
        assertEquals(5, mapped.commandsSent)
    }

    @Test
    fun `modes label renders the four configured modes`() {
        assertEquals(
            "VELOCITY/ANGULAR_VELOCITY/VELOCITY/GROUND",
            modesLabel(DjiVirtualStickCommandConfig()),
        )
    }

    @Test
    fun `rows render stream state and last result`() {
        val vc = mapVirtualStickStreamResult(
            VirtualStickCommandUiState(
                status = "STREAMING",
                modes = "VELOCITY/ANGULAR_VELOCITY/VELOCITY/GROUND",
                sequence = 3,
                lastOutcome = "SUCCESS",
                lastAccepted = true,
                lastPitch = 0f,
            ),
            DjiVirtualStickStreamResult(
                reason = "PILOT_OVERRIDE",
                finalState = DjiVirtualStickSessionState.IDLE,
                commandsSent = 3,
                acceptedCount = 3,
                consecutiveFailures = 0,
                disableRequested = true,
                disableConfirmed = true,
            ),
            DjiVirtualStickCommandConfig(),
        )
        val rows = virtualStickCommandRows(vc).toMap()
        assertEquals("IDLE", rows["Status"])
        assertEquals("PILOT_OVERRIDE", rows["End reason"])
        assertEquals("YES", rows["Disable confirmed"])
        assertTrue(rows.containsKey("Last setpoint"))
    }
}
