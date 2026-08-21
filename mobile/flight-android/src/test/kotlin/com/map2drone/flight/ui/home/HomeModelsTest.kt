package com.map2drone.flight.ui.home

import com.map2drone.flight.live.AircraftLiveState
import com.map2drone.flight.ui.components.MissionCardModel
import com.map2drone.flight.ui.components.StatusTone
import com.map2drone.m2d.aircraft.GpsStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Fase 14E — home state derives from the same live representation as Fly. */
class HomeModelsTest {

    private fun missionCard() = MissionCardModel(id = "m1", name = "North Quarry", type = "Área")

    @Test
    fun `empty live state keeps home neutral`() {
        val state = combineHomeState(null, AircraftLiveState())
        assertNull(state.aircraftName)
        assertNull(state.connected)
        assertEquals(4, state.metrics.size)
        state.metrics.forEach {
            assertEquals("—", it.value)
            assertEquals(StatusTone.NEUTRAL, it.tone)
        }
    }

    @Test
    fun `full live state populates the home header`() {
        val live = AircraftLiveState(
            connected = true,
            aircraftName = "DJI Air 2S",
            rcConnected = true,
            batteryPercent = 78.0,
            gnssStatus = GpsStatus.FIXED,
        )
        val state = combineHomeState(missionCard(), live)
        assertEquals("DJI Air 2S", state.aircraftName)
        assertEquals(true, state.connected)
        assertEquals("m1", state.mission?.id)
        val metrics = state.metrics.associateBy { it.label }
        assertEquals("Fijo", metrics["GNSS"]!!.value)
        assertEquals("Conectado", metrics["Estado"]!!.value)
    }

    @Test
    fun `home and fly consume the same representation`() {
        val live = AircraftLiveState(gnssStatus = GpsStatus.FIXED, batteryPercent = 78.0)
        val homeMetrics = combineHomeState(null, live).metrics.associateBy { it.label }
        val fly = com.map2drone.flight.ui.fly.combineFlyState(null, live)
        assertEquals(homeMetrics["GNSS"]!!.value, fly.gnss)
    }
}
