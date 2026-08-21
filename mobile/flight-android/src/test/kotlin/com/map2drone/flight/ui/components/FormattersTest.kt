package com.map2drone.flight.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals

/** Fase 14B.2 — mission type labels and metric formatting (operator UI). */
class FormattersTest {

    @Test
    fun `mission type maps to friendly spanish labels`() {
        assertEquals("Área", missionTypeLabel("grid"))
        assertEquals("Área", missionTypeLabel("area"))
        assertEquals("Corredor", missionTypeLabel("linear_corridor"))
        assertEquals("Corredor", missionTypeLabel("corridor"))
        assertEquals("Lineal", missionTypeLabel("linear"))
        assertEquals("Custom", missionTypeLabel("Custom"))
        assertEquals("Misión", missionTypeLabel(null))
    }

    @Test
    fun `distance formats in km or meters`() {
        assertEquals("2.45 km", formatDistance(2450.0))
        assertEquals("987 m", formatDistance(987.0))
    }

    @Test
    fun `duration formats in seconds or minutes`() {
        assertEquals("45 s", formatDuration(45.0))
        assertEquals("18 min", formatDuration(1080.0))
    }

    @Test
    fun `gsd formats with one decimal`() {
        assertEquals("2.3 cm/px", formatGsd(2.3))
    }

    @Test
    fun `altitude formats whole meters`() {
        assertEquals("100 m", formatAltitude(100.0))
    }

    @Test
    fun `null-safe metric formatters render a dash for missing data`() {
        assertEquals("—", formatSpeedOrDash(null))
        assertEquals("—", formatAltitudeOrDash(null))
        assertEquals("—", formatGsdOrDash(null))
        assertEquals("—", formatHeadingOrDash(null))
    }

    @Test
    fun `null-safe metric formatters render real values`() {
        assertEquals("6.8 m/s", formatSpeedOrDash(6.8))
        assertEquals("100 m", formatAltitudeOrDash(100.0))
        assertEquals("2.3 cm/px", formatGsdOrDash(2.3))
        assertEquals("90°", formatHeadingOrDash(90.0))
    }
}
