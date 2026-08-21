package com.map2drone.flight

import com.map2drone.dji.DjiVirtualStick
import com.map2drone.dji.bridge.DjiStubGpsStatus
import com.map2drone.dji.bridge.DjiStubVirtualStickResult
import com.map2drone.dji.bridge.DjiStubVirtualStickState
import com.map2drone.flight.platform.ConnectionTestUiState
import com.map2drone.flight.platform.mapVirtualStickResult
import com.map2drone.flight.ui.virtualStickRows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Fase 13C-B — the connection-test UI state must carry the virtual-stick state
 * and the pure mapper/row renderer must surface the normalized outcome including
 * the exact DJI error and the internal anomaly markers.
 */
class VirtualStickUiTest {

    private fun snapshot(enabled: Boolean = false, available: Boolean = false) = DjiStubVirtualStickState(
        rcConnected = true,
        flightMode = "P-GPS",
        isArmed = false,
        isFlying = false,
        gpsStatus = DjiStubGpsStatus.FIXED,
        satelliteCount = 14,
        homePointSet = true,
        available = available,
        enabled = enabled,
        advancedEnabled = false,
        rollPitchControlMode = "VELOCITY",
        yawControlMode = "ANGULAR_VELOCITY",
        verticalControlMode = "VELOCITY",
        coordinateSystem = "GROUND",
    )

    @Test
    fun `default ui state has empty virtual stick section`() {
        val vs = ConnectionTestUiState().virtualStick
        assertNull(vs.available)
        assertNull(vs.lastAction)
        assertEquals(7, virtualStickRows(vs).size)
    }

    @Test
    fun `mapper success surfaces enabled after and outcome`() {
        val mapped = mapVirtualStickResult(
            DjiStubVirtualStickResult(
                stateBefore = snapshot(enabled = false),
                stateAfter = snapshot(enabled = true, available = true),
            ),
            action = "ENABLE",
        )
        assertEquals("SUCCESS", mapped.lastOutcome)
        assertEquals("ENABLE", mapped.lastAction)
        assertEquals(true, mapped.enabled)
        assertEquals(true, mapped.available)
        assertNull(mapped.lastErrorCode)
        assertNull(mapped.lastErrorDescription)
        assertFalse(mapped.rollbackPerformed)
    }

    @Test
    fun `mapper blocked flying keeps the guard marker`() {
        val mapped = mapVirtualStickResult(
            DjiStubVirtualStickResult(
                djiErrorDescription = DjiVirtualStick.ERROR_BLOCKED_FLYING,
                stateBefore = snapshot(),
                stateAfter = snapshot(),
                anomaly = "enable refused: flying=true, armed=true",
            ),
            action = "ENABLE",
        )
        assertEquals("BLOCKED", mapped.lastOutcome)
        assertEquals(DjiVirtualStick.ERROR_BLOCKED_FLYING, mapped.lastErrorDescription)
        assertTrue(mapped.anomaly!!.contains("flying=true"))
    }

    @Test
    fun `mapper unconfirmed surfaces rollback`() {
        val mapped = mapVirtualStickResult(
            DjiStubVirtualStickResult(
                djiErrorDescription = DjiVirtualStick.ERROR_ENABLE_UNCONFIRMED,
                stateBefore = snapshot(),
                stateAfter = snapshot(enabled = false),
                rollbackPerformed = true,
                anomaly = "enable callback OK but post-check enabled!=true",
            ),
            action = "ENABLE",
        )
        assertEquals("UNCONFIRMED", mapped.lastOutcome)
        assertTrue(mapped.rollbackPerformed)
        assertEquals(false, mapped.enabled)
    }

    @Test
    fun `mapper dji error keeps exact code and description`() {
        val mapped = mapVirtualStickResult(
            DjiStubVirtualStickResult(
                djiErrorCode = 2002,
                djiErrorDescription = "Command failed: timeout",
                stateBefore = snapshot(),
            ),
            action = "ENABLE",
        )
        assertEquals("ERROR", mapped.lastOutcome)
        assertEquals(2002, mapped.lastErrorCode)
        assertEquals("Command failed: timeout", mapped.lastErrorDescription)
    }

    @Test
    fun `rows render live state and last operation`() {
        val mapped = mapVirtualStickResult(
            DjiStubVirtualStickResult(
                djiErrorCode = 1200,
                djiErrorDescription = "Unknown command",
                stateBefore = snapshot(),
                stateAfter = snapshot(),
            ),
            action = "DISABLE",
        )
        val rows = virtualStickRows(mapped).toMap()
        assertEquals("NO", rows["Available"])
        assertEquals("NO", rows["Enabled"])
        assertEquals("DISABLE", rows["Last action"])
        assertEquals("ERROR", rows["Outcome"])
        assertEquals("1200", rows["Error code"])
        assertEquals("Unknown command", rows["Error detail"])
    }
}