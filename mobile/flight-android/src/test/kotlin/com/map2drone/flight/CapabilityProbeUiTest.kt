package com.map2drone.flight

import com.map2drone.dji.bridge.DjiStubCapability
import com.map2drone.dji.bridge.DjiStubCapabilityProbe
import com.map2drone.dji.bridge.DjiStubCapabilitySource
import com.map2drone.dji.bridge.DjiStubCapabilityStatus
import com.map2drone.flight.platform.ConnectionTestUiState
import com.map2drone.flight.ui.capabilityProbeRows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Fase 13C-A — the connection-test UI state must carry the read-only capability
 * probe results and the pure row renderer must surface every capability with
 * its status/source.
 */
class CapabilityProbeUiTest {

    private fun probe(
        capability: DjiStubCapability,
        status: DjiStubCapabilityStatus = DjiStubCapabilityStatus.SUPPORTED,
        source: DjiStubCapabilitySource = DjiStubCapabilitySource.HW_CONFIRMED,
        evidence: String = "obs",
    ) = DjiStubCapabilityProbe(capability, status, source, "api", evidence)

    @Test
    fun `default ui state has no probe results`() {
        assertEquals(emptyList(), ConnectionTestUiState().capabilityProbe)
    }

    @Test
    fun `ui state carries probe results`() {
        val probes = listOf(
            probe(DjiStubCapability.VIRTUAL_STICK_AVAILABLE),
            probe(DjiStubCapability.WAYPOINT_1, DjiStubCapabilityStatus.UNSUPPORTED, DjiStubCapabilitySource.DOC_CONFIRMED),
        )
        val state = ConnectionTestUiState(capabilityProbe = probes)
        assertEquals(2, state.capabilityProbe.size)
        assertEquals(DjiStubCapability.WAYPOINT_1, state.capabilityProbe[1].capability)
    }

    @Test
    fun `empty rows render a hint`() {
        val rows = capabilityProbeRows(emptyList())
        assertEquals(1, rows.size)
        assertEquals("Status" to "not probed yet", rows[0])
    }

    @Test
    fun `rows render all capabilities with status and source`() {
        val probes = DjiStubCapability.entries.map { c ->
            probe(c, DjiStubCapabilityStatus.REQUIRES_MOVEMENT_TEST, DjiStubCapabilitySource.DOC_CONFIRMED)
        }
        val rows = capabilityProbeRows(probes)
        assertEquals(14, rows.size)
        assertTrue(rows.any { it.first == "Virtual Stick available" })
        assertTrue(rows.any { it.first == "Distance interval native support" })
        rows.forEach { (label, value) ->
            assertTrue(label.isNotBlank())
            assertTrue(value.contains("REQUIRES_MOVEMENT_TEST"))
            assertTrue(value.contains("DOC_CONFIRMED"))
        }
    }
}