package com.map2drone.dji

import com.map2drone.dji.bridge.DjiStubProductType
import com.map2drone.m2d.aircraft.AircraftCapabilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DjiProductMappingTest {

    @Test
    fun `Air 2S maps to the V4 product`() {
        val product = DjiMapping.mapProduct(DjiStubProductType.MAVIC_AIR_2S)
        assertEquals(DjiProduct.AIR_2S, product)
        assertEquals(DjiSdkGeneration.V4, product.sdkGeneration)
    }

    @Test
    fun `Air 2S capabilities are conservative and do not assume mission execution`() {
        val caps = DjiProduct.AIR_2S.capabilities()
        // Official: DJIWaypointMission is not supported on Air 2S (DJI API reference).
        assertFalse(caps.supportsMissionExecution, "waypoint mission is not supported on Air 2S")
        // Virtual stick is not officially confirmed for Air 2S -> not assumed.
        assertFalse(caps.supportsVirtualStick, "virtual stick support is not assumed")
        assertFalse(caps.supportsRtk, "Air 2S has no RTK module")
        // Officially available features.
        assertTrue(caps.supportsVideo, "O3 live view is documented")
        assertTrue(caps.supportsGimbalControl, "gimbal control is documented")
        assertTrue(caps.supportsTimeIntervalCapture, "interval capture is documented")
    }

    @Test
    fun `modern products map to V5 with mission and virtual stick support`() {
        val e3 = DjiMapping.mapProduct(DjiStubProductType.MAVIC_3E)
        assertEquals(DjiProduct.MAVIC_3E, e3)
        assertEquals(DjiSdkGeneration.V5, e3.sdkGeneration)
        val caps = e3.capabilities()
        assertTrue(caps.supportsMissionExecution, "V5 waypoint missions (KMZ/WPML) are documented")
        assertTrue(caps.supportsVirtualStick, "IVirtualStickManager is documented")
        assertTrue(caps.supportsVideo)
        assertTrue(caps.supportsGimbalControl)
    }

    @Test
    fun `every known product maps to a non-unknown V4-or-V5 product`() {
        for (stub in listOf(
            DjiStubProductType.MAVIC_3T,
            DjiStubProductType.MAVIC_3M,
            DjiStubProductType.MATRICE_30,
            DjiStubProductType.MATRICE_300_RTK,
            DjiStubProductType.MATRICE_350_RTK,
            DjiStubProductType.MINI_3_PRO,
            DjiStubProductType.MINI_4_PRO,
        )) {
            val product = DjiMapping.mapProduct(stub)
            assertTrue(product.sdkGeneration == DjiSdkGeneration.V5, "expected V5 for $stub")
        }
    }

    @Test
    fun `unknown product maps to unknown with no capabilities`() {
        val product = DjiMapping.mapProduct(DjiStubProductType.UNKNOWN)
        assertEquals(DjiProduct.UNKNOWN, product)
        assertEquals(AircraftCapabilities.NONE, DjiMapping.capabilitiesFor(product))
    }
}