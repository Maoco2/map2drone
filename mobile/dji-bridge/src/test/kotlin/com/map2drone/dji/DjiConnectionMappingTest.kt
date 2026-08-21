package com.map2drone.dji

import com.map2drone.dji.bridge.DjiStubConnectionState
import com.map2drone.dji.bridge.DjiStubGpsStatus
import com.map2drone.dji.bridge.DjiStubTelemetry
import com.map2drone.m2d.aircraft.AircraftState
import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.rtk.RtkStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DjiConnectionMappingTest {

    @Test
    fun `connection states map to internal aircraft states`() {
        assertEquals(AircraftState.DISCONNECTED, DjiMapping.mapConnectionState(DjiStubConnectionState.DISCONNECTED))
        assertEquals(AircraftState.CONNECTING, DjiMapping.mapConnectionState(DjiStubConnectionState.CONNECTING))
        assertEquals(AircraftState.CONNECTED, DjiMapping.mapConnectionState(DjiStubConnectionState.CONNECTED))
    }

    @Test
    fun `gps statuses map to internal gps statuses`() {
        assertEquals(GpsStatus.SEARCH, DjiMapping.mapGps(DjiStubGpsStatus.NOT_FIXED))
        assertEquals(GpsStatus.FIXED, DjiMapping.mapGps(DjiStubGpsStatus.FIXED))
        assertEquals(GpsStatus.RTK_FIXED, DjiMapping.mapGps(DjiStubGpsStatus.RTK_FIXED))
    }

    @Test
    fun `gps statuses derive rtk status`() {
        assertEquals(RtkStatus.NONE, DjiMapping.mapRtkStatus(DjiStubGpsStatus.NOT_FIXED))
        assertEquals(RtkStatus.SINGLE, DjiMapping.mapRtkStatus(DjiStubGpsStatus.FIXED))
        assertEquals(RtkStatus.RTK_FIXED, DjiMapping.mapRtkStatus(DjiStubGpsStatus.RTK_FIXED))
    }

    @Test
    fun `telemetry maps to the internal snapshot`() {
        val t = DjiStubTelemetry(
            latitude = 41.39,
            longitude = 2.16,
            altitudeMslMeters = 120.0,
            headingDeg = 90.0,
            groundSpeedMps = 8.0,
            batteryPercent = 85.0,
            gps = DjiStubGpsStatus.FIXED,
            isArmed = true,
            mode = "AUTO",
        )
        val snap = DjiMapping.mapTelemetry(t, timestampMs = 1234L)
        assertEquals(1234L, snap.timestampMs)
        assertEquals(41.39, snap.latitude)
        assertEquals(2.16, snap.longitude)
        assertEquals(120.0, snap.altitudeMslMeters)
        assertEquals(90.0, snap.headingDeg)
        assertEquals(8.0, snap.groundSpeedMps)
        assertEquals(85.0, snap.batteryPercent)
        assertEquals(GpsStatus.FIXED, snap.gpsStatus)
        assertEquals(RtkStatus.SINGLE, snap.rtk.status)
        assertEquals(true, snap.isArmed)
        assertEquals("AUTO", snap.mode)
        assertNull(snap.altitudeAglMeters)
    }
}