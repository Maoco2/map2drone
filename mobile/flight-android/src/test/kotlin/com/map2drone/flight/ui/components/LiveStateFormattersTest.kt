package com.map2drone.flight.ui.components

import com.map2drone.flight.live.AircraftLiveState
import com.map2drone.m2d.aircraft.GpsStatus
import kotlin.test.Test
import kotlin.test.assertEquals

/** Fase 14E — live-state display mapping (empty → "—", never invented). */
class LiveStateFormattersTest {

    @Test
    fun `empty live state produces dash metrics with neutral tone`() {
        val metrics = AircraftLiveState().toSystemMetrics()
        assertEquals(4, metrics.size)
        metrics.forEach {
            assertEquals("—", it.value)
            assertEquals(StatusTone.NEUTRAL, it.tone)
        }
    }

    @Test
    fun `full live state populates the metrics`() {
        val live = AircraftLiveState(
            connected = true,
            aircraftName = "DJI Air 2S",
            rcConnected = true,
            batteryPercent = 78.0,
            gnssStatus = GpsStatus.FIXED,
            satellites = 12,
        )
        val metrics = live.toSystemMetrics().associateBy { it.label }
        assertEquals("Fijo", metrics["GNSS"]!!.value)
        assertEquals(StatusTone.SUCCESS, metrics["GNSS"]!!.tone)
        assertEquals("OK", metrics["RC"]!!.value)
        assertEquals("78%", metrics["Batería"]!!.value)
        assertEquals("Conectado", metrics["Estado"]!!.value)
    }

    @Test
    fun `partial live state keeps unknown fields as dash`() {
        val live = AircraftLiveState(batteryPercent = 30.0)
        val metrics = live.toSystemMetrics().associateBy { it.label }
        assertEquals("—", metrics["GNSS"]!!.value)
        assertEquals("30%", metrics["Batería"]!!.value)
        assertEquals("—", metrics["RC"]!!.value)
        assertEquals("—", metrics["Estado"]!!.value)
    }

    @Test
    fun `gnss label and tone cover every status`() {
        assertEquals("RTK", gnssLabel(GpsStatus.RTK_FIXED))
        assertEquals("Fijo", gnssLabel(GpsStatus.FIXED))
        assertEquals("Buscando", gnssLabel(GpsStatus.SEARCH))
        assertEquals("Sin señal", gnssLabel(GpsStatus.NONE))
        assertEquals(null, gnssLabel(null))
        assertEquals(StatusTone.WARNING, gnssTone(GpsStatus.SEARCH))
        assertEquals(StatusTone.CRITICAL, gnssTone(GpsStatus.NONE))
    }

    @Test
    fun `battery tone warns then blocks`() {
        assertEquals(StatusTone.SUCCESS, batteryTone(80.0))
        assertEquals(StatusTone.WARNING, batteryTone(15.0))
        assertEquals(StatusTone.CRITICAL, batteryTone(5.0))
        assertEquals(StatusTone.NEUTRAL, batteryTone(null))
    }
}
