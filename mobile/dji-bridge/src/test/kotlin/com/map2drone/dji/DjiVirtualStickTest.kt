package com.map2drone.dji

import com.map2drone.dji.bridge.DjiStubVirtualStickResult
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Fase 13C-B — the pure [DjiVirtualStick] orchestrator must enforce the 13C-B
 * invariants over the low-level bridge primitives: flight-safety guard, exact
 * DJI callback, post-check via `getVirtualStickModeEnabled()` and immediate
 * rollback when the callback succeeded but the state did not confirm. Uses
 * [TestFakeBridge] as the low-level seam (no DJI classes, no hardware).
 */
class DjiVirtualStickTest {

    private fun connectedBridge(): TestFakeBridge = TestFakeBridge().also { it.connected = true }

    @Test
    fun `enable success confirms enabled after callback`() = runTest {
        val bridge = connectedBridge()
        val result = bridge.setVirtualStickEnabled(true)
        assertNull(result.djiErrorCode)
        assertNull(result.djiErrorDescription)
        assertNull(result.anomaly)
        assertFalse(result.rollbackPerformed)
        assertEquals(listOf(true), bridge.vsSetCalls)
        assertEquals(true, result.stateAfter?.enabled)
        assertEquals(false, result.stateBefore?.enabled)
    }

    @Test
    fun `enable propagates exact DJI error without rollback`() = runTest {
        val bridge = connectedBridge()
        bridge.vsLowLevelResult = {
            DjiStubVirtualStickResult(djiErrorCode = 2002, djiErrorDescription = "Command failed: timeout")
        }
        val result = bridge.setVirtualStickEnabled(true)
        assertEquals(2002, result.djiErrorCode)
        assertEquals("Command failed: timeout", result.djiErrorDescription)
        assertNull(result.anomaly)
        assertFalse(result.rollbackPerformed)
        assertEquals(listOf(true), bridge.vsSetCalls)
    }

    @Test
    fun `enable is blocked while flying and never calls the sdk`() = runTest {
        val bridge = connectedBridge()
        bridge.virtualStickArmed = true
        bridge.virtualStickFlying = true
        val result = bridge.setVirtualStickEnabled(true)
        assertEquals(DjiVirtualStick.ERROR_BLOCKED_FLYING, result.djiErrorDescription)
        assertTrue(result.anomaly!!.contains("flying=true"))
        assertTrue(bridge.vsSetCalls.isEmpty(), "no SDK call when blocked")
    }

    @Test
    fun `enable blocked while only motors are armed`() = runTest {
        val bridge = connectedBridge()
        bridge.virtualStickArmed = true
        val result = bridge.setVirtualStickEnabled(true)
        assertEquals(DjiVirtualStick.ERROR_BLOCKED_FLYING, result.djiErrorDescription)
        assertTrue(bridge.vsSetCalls.isEmpty())
    }

    @Test
    fun `callback success but post-check not enabled triggers rollback`() = runTest {
        val bridge = connectedBridge()
        bridge.vsLowLevelResult = { enabled ->
            // The DJI API reports success but the enabled flag never flips.
            if (enabled) DjiStubVirtualStickResult(stateAfter = bridge.vsSnapshot())
            else {
                bridge.virtualStickEnabled = false
                DjiStubVirtualStickResult(stateAfter = bridge.vsSnapshot())
            }
        }
        val result = bridge.setVirtualStickEnabled(true)
        assertEquals(DjiVirtualStick.ERROR_ENABLE_UNCONFIRMED, result.djiErrorDescription)
        assertTrue(result.anomaly!!.contains("post-check enabled!=true"))
        assertTrue(result.rollbackPerformed)
        assertEquals(listOf(true, false), bridge.vsSetCalls, "enable then immediate rollback to false")
        assertEquals(false, result.stateAfter?.enabled)
    }

    @Test
    fun `disable success confirms disabled after callback`() = runTest {
        val bridge = connectedBridge()
        bridge.virtualStickEnabled = true
        val result = bridge.setVirtualStickEnabled(false)
        assertNull(result.djiErrorCode)
        assertNull(result.djiErrorDescription)
        assertNull(result.anomaly)
        assertFalse(result.rollbackPerformed)
        assertEquals(listOf(false), bridge.vsSetCalls)
        assertEquals(false, result.stateAfter?.enabled)
        assertEquals(true, result.stateBefore?.enabled)
    }

    @Test
    fun `disable propagates exact DJI error`() = runTest {
        val bridge = connectedBridge()
        bridge.vsLowLevelResult = {
            DjiStubVirtualStickResult(djiErrorCode = 1200, djiErrorDescription = "Unknown command")
        }
        val result = bridge.setVirtualStickEnabled(false)
        assertEquals(1200, result.djiErrorCode)
        assertEquals("Unknown command", result.djiErrorDescription)
        assertNull(result.anomaly)
    }

    @Test
    fun `availability check reports false available flag read-only`() = runTest {
        val bridge = connectedBridge()
        bridge.virtualStickAvailable = false
        val result = bridge.checkVirtualStick()
        assertNull(result.djiErrorCode)
        assertNull(result.djiErrorDescription)
        assertEquals(false, result.stateBefore?.available)
        assertEquals(false, result.stateAfter?.available)
        assertTrue(bridge.vsSetCalls.isEmpty(), "check never sends a command")
    }

    @Test
    fun `availability check reports true after preconditions are met`() = runTest {
        val bridge = connectedBridge()
        bridge.virtualStickAvailable = true
        bridge.virtualStickEnabled = true
        val result = bridge.checkVirtualStick()
        assertEquals(true, result.stateAfter?.available)
        assertEquals(true, result.stateAfter?.enabled)
        assertEquals("P-GPS", result.stateAfter?.flightMode)
    }

    @Test
    fun `disconnect during transition fails the operation`() = runTest {
        val bridge = connectedBridge()
        bridge.vsLowLevelResult = {
            DjiStubVirtualStickResult(djiErrorDescription = "PRODUCT_DISCONNECTED_DURING_OPERATION")
        }
        val result = bridge.setVirtualStickEnabled(true)
        assertTrue(result.djiErrorDescription!!.contains("DISCONNECTED"))
        assertNull(result.stateAfter)
        assertFalse(result.rollbackPerformed)
    }

    @Test
    fun `enable with no product connected reports no product`() = runTest {
        val bridge = TestFakeBridge() // connected = false
        val result = bridge.setVirtualStickEnabled(true)
        assertEquals(DjiVirtualStick.ERROR_NO_PRODUCT, result.djiErrorDescription)
        assertTrue(bridge.vsSetCalls.isEmpty())
    }
}