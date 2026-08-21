package com.map2drone.dji

import com.map2drone.dji.bridge.DjiStubError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DjiErrorMappingTest {

    @Test
    fun `NONE maps to no error`() {
        assertNull(DjiMapping.mapError(DjiStubError.NONE))
    }

    @Test
    fun `registration required maps to the typed error`() {
        assertEquals(AircraftError.REGISTRATION_REQUIRED, DjiMapping.mapError(DjiStubError.REGISTRATION_REQUIRED))
    }

    @Test
    fun `sdk not initialized maps to sdk unavailable`() {
        assertEquals(AircraftError.SDK_UNAVAILABLE, DjiMapping.mapError(DjiStubError.SDK_NOT_INITIALIZED))
    }

    @Test
    fun `product disconnected maps to the typed error`() {
        assertEquals(AircraftError.PRODUCT_DISCONNECTED, DjiMapping.mapError(DjiStubError.PRODUCT_DISCONNECTED))
    }

    @Test
    fun `command timeout maps to timeout`() {
        assertEquals(AircraftError.TIMEOUT, DjiMapping.mapError(DjiStubError.COMMAND_TIMEOUT))
    }

    @Test
    fun `unknown error maps to a generic error carrying the code`() {
        val err = DjiMapping.mapError(DjiStubError.UNKNOWN)
        assertEquals(AircraftError.Generic("UNKNOWN", "Unknown DJI error"), err)
    }

    @Test
    fun `every mapped error carries a non-blank code`() {
        val codes = listOf(
            DjiStubError.REGISTRATION_REQUIRED,
            DjiStubError.SDK_NOT_INITIALIZED,
            DjiStubError.PRODUCT_DISCONNECTED,
            DjiStubError.COMMAND_TIMEOUT,
            DjiStubError.UNKNOWN,
        ).mapNotNull { DjiMapping.mapError(it) }
        codes.forEach { error ->
            assertEquals(false, error.code.isBlank(), "code must be present for $error")
        }
    }
}