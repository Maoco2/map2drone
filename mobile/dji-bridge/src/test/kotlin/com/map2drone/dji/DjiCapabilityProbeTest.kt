package com.map2drone.dji

import com.map2drone.dji.bridge.DjiStubCapability
import com.map2drone.dji.bridge.DjiStubCapabilityProbe
import com.map2drone.dji.bridge.DjiStubCapabilitySource
import com.map2drone.dji.bridge.DjiStubCapabilityStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Fase 13C-A — the pure capability-probe classifier must deterministically map
 * passive SDK observations (flags, state names, component presence) into the
 * 14 SUPPORTED/UNSUPPORTED/REQUIRES_HARDWARE_TEST/REQUIRES_MOVEMENT_TEST/ERROR
 * rows with DOC_CONFIRMED vs HW_CONFIRMED provenance.
 */
class DjiCapabilityProbeTest {

    private fun result(input: DjiProbeInput, capability: DjiStubCapability): DjiStubCapabilityProbe =
        DjiCapabilityProbe.evaluate(input).single { it.capability == capability }

    @Test
    fun `returns all 14 capabilities in enum order`() {
        val results = DjiCapabilityProbe.evaluate(DjiProbeInput(productConnected = false))
        assertEquals(DjiStubCapability.entries.toList(), results.map { it.capability })
        assertEquals(14, results.size)
    }

    @Test
    fun `supported hardware-read capabilities are HW_CONFIRMED`() {
        val input = DjiProbeInput(
            productConnected = true,
            productName = "DJI Air 2S",
            firmwareVersion = "04.18.00.18",
            virtualStickAvailable = true,
            virtualStickEnabled = false,
            cameraPresent = true,
            gimbalPresent = true,
        )
        val vs = result(input, DjiStubCapability.VIRTUAL_STICK_AVAILABLE)
        assertEquals(DjiStubCapabilityStatus.SUPPORTED, vs.status)
        assertEquals(DjiStubCapabilitySource.HW_CONFIRMED, vs.source)
        assertTrue(vs.evidence.contains("DJI Air 2S"))

        val enabled = result(input, DjiStubCapability.VIRTUAL_STICK_ENABLED)
        assertEquals(DjiStubCapabilityStatus.SUPPORTED, enabled.status)
        assertEquals(DjiStubCapabilitySource.HW_CONFIRMED, enabled.source)

        val camera = result(input, DjiStubCapability.CAMERA_COMMAND)
        assertEquals(DjiStubCapabilityStatus.SUPPORTED, camera.status)
        assertEquals(DjiStubCapabilitySource.HW_CONFIRMED, camera.source)

        val gimbal = result(input, DjiStubCapability.GIMBAL_COMMAND)
        assertEquals(DjiStubCapabilityStatus.SUPPORTED, gimbal.status)
        assertEquals(DjiStubCapabilitySource.HW_CONFIRMED, gimbal.source)

        val yaw = result(input, DjiStubCapability.YAW_CONTROL)
        assertEquals(DjiStubCapabilityStatus.SUPPORTED, yaw.status)
        assertEquals(DjiStubCapabilitySource.HW_CONFIRMED, yaw.source)
        assertTrue(yaw.evidence.contains("YawControlMode"))
    }

    @Test
    fun `unsupported capabilities keep evidence and source`() {
        val input = DjiProbeInput(
            productConnected = true,
            waypoint1StateName = "NOT_SUPPORTED",
            waypoint2StateName = "NOT_SUPPORTED",
            cameraPresent = false,
            gimbalPresent = false,
        )
        val w1 = result(input, DjiStubCapability.WAYPOINT_1)
        assertEquals(DjiStubCapabilityStatus.UNSUPPORTED, w1.status)
        assertEquals(DjiStubCapabilitySource.HW_CONFIRMED, w1.source)

        val w2 = result(input, DjiStubCapability.WAYPOINT_2)
        assertEquals(DjiStubCapabilityStatus.UNSUPPORTED, w2.status)
        assertEquals(DjiStubCapabilitySource.HW_CONFIRMED, w2.source)

        val distance = result(input, DjiStubCapability.DISTANCE_INTERVAL_NATIVE)
        assertEquals(DjiStubCapabilityStatus.UNSUPPORTED, distance.status)
        assertEquals(DjiStubCapabilitySource.DOC_CONFIRMED, distance.source)
        assertTrue(distance.evidence.contains("no native distance-interval"))

        val camera = result(input, DjiStubCapability.CAMERA_COMMAND)
        assertEquals(DjiStubCapabilityStatus.UNSUPPORTED, camera.status)
        assertEquals(DjiStubCapabilitySource.HW_CONFIRMED, camera.source)
    }

    @Test
    fun `no product yields requires_hardware unknown for hw reads`() {
        val input = DjiProbeInput(productConnected = false)
        for (cap in listOf(
            DjiStubCapability.VIRTUAL_STICK_AVAILABLE,
            DjiStubCapability.VIRTUAL_STICK_ENABLED,
            DjiStubCapability.WAYPOINT_2,
            DjiStubCapability.YAW_CONTROL,
            DjiStubCapability.HORIZONTAL_CONTROL,
            DjiStubCapability.VERTICAL_CONTROL,
            DjiStubCapability.CAMERA_COMMAND,
            DjiStubCapability.GIMBAL_COMMAND,
        )) {
            val r = result(input, cap)
            assertEquals(
                DjiStubCapabilityStatus.REQUIRES_HARDWARE_TEST,
                r.status,
                "${cap.name} should require hardware",
            )
            assertEquals(DjiStubCapabilitySource.UNKNOWN, r.source, "${cap.name} source unknown")
        }
    }

    @Test
    fun `movement apis are requires_movement_test and doc_confirmed`() {
        val input = DjiProbeInput(productConnected = true)
        for (cap in listOf(
            DjiStubCapability.TAKEOFF,
            DjiStubCapability.LANDING,
            DjiStubCapability.RTH,
        )) {
            val r = result(input, cap)
            assertEquals(DjiStubCapabilityStatus.REQUIRES_MOVEMENT_TEST, r.status, cap.name)
            assertEquals(DjiStubCapabilitySource.DOC_CONFIRMED, r.source, cap.name)
            assertTrue(r.api.startsWith("FlightController."), cap.name)
        }
    }

    @Test
    fun `waypoint1 is doc-confirmed unsupported without hardware`() {
        val r = result(DjiProbeInput(productConnected = false), DjiStubCapability.WAYPOINT_1)
        assertEquals(DjiStubCapabilityStatus.UNSUPPORTED, r.status)
        assertEquals(DjiStubCapabilitySource.DOC_CONFIRMED, r.source)
        assertTrue(r.evidence.contains("issue #509"))
    }

    @Test
    fun `virtual stick flag false requires hardware test with evidence`() {
        val r = result(
            DjiProbeInput(productConnected = true, virtualStickAvailable = false),
            DjiStubCapability.VIRTUAL_STICK_AVAILABLE,
        )
        assertEquals(DjiStubCapabilityStatus.REQUIRES_HARDWARE_TEST, r.status)
        assertEquals(DjiStubCapabilitySource.HW_CONFIRMED, r.source)
        assertTrue(r.evidence.contains("=false"))
    }

    @Test
    fun `failed read maps to error row with api`() {
        val r = result(
            DjiProbeInput(
                productConnected = true,
                failedReads = mapOf(
                    DjiStubCapability.VIRTUAL_STICK_AVAILABLE to "com.dji error",
                    DjiStubCapability.WAYPOINT_2 to "timeout",
                ),
            ),
            DjiStubCapability.VIRTUAL_STICK_AVAILABLE,
        )
        assertEquals(DjiStubCapabilityStatus.ERROR, r.status)
        assertEquals(DjiStubCapabilitySource.UNKNOWN, r.source)
        assertEquals("FlightController.isVirtualStickControlModeAvailable", r.api)
        assertTrue(r.evidence.contains("com.dji error"))

        val w2 = result(
            DjiProbeInput(productConnected = true, failedReads = mapOf(DjiStubCapability.WAYPOINT_2 to "timeout")),
            DjiStubCapability.WAYPOINT_2,
        )
        assertEquals(DjiStubCapabilityStatus.ERROR, w2.status)
        assertEquals("MissionControl.waypointV2MissionOperator.currentState", w2.api)
    }

    @Test
    fun `every row carries an api and non-empty evidence`() {
        val results = DjiCapabilityProbe.evaluate(
            DjiProbeInput(
                productConnected = true,
                virtualStickAvailable = true,
                virtualStickEnabled = true,
                waypoint1StateName = "NOT_SUPPORTED",
                waypoint2StateName = "UNKNOWN",
                cameraPresent = true,
                gimbalPresent = true,
            ),
        )
        results.forEach { r ->
            assertFalse(r.api.isBlank(), "${r.capability.name} api")
            assertFalse(r.evidence.isBlank(), "${r.capability.name} evidence")
        }
    }
}