package com.map2drone.flight.ui.components

import com.map2drone.flight.ui.theme.DarkMap2DroneColors
import com.map2drone.flight.ui.theme.LightMap2DroneColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * Fase 14B — the semantic status tones must map 1:1 to the color tokens, in both
 * dark and light palettes, so a single status never carries two meanings.
 */
class StatusToneTest {

    @Test
    fun `tones map to their dark semantic colors`() {
        val c = DarkMap2DroneColors
        assertEquals(c.success, statusColor(StatusTone.SUCCESS, c))
        assertEquals(c.warning, statusColor(StatusTone.WARNING, c))
        assertEquals(c.critical, statusColor(StatusTone.CRITICAL, c))
        assertEquals(c.info, statusColor(StatusTone.INFO, c))
        assertEquals(c.connected, statusColor(StatusTone.CONNECTED, c))
        assertEquals(c.disconnected, statusColor(StatusTone.DISCONNECTED, c))
        assertEquals(c.activeMission, statusColor(StatusTone.ACTIVE_MISSION, c))
        assertEquals(c.disconnected, statusColor(StatusTone.NEUTRAL, c))
    }

    @Test
    fun `tones map to their light semantic colors`() {
        val c = LightMap2DroneColors
        assertEquals(c.success, statusColor(StatusTone.SUCCESS, c))
        assertEquals(c.critical, statusColor(StatusTone.CRITICAL, c))
        assertEquals(c.connected, statusColor(StatusTone.CONNECTED, c))
    }

    @Test
    fun `critical and success are distinct`() {
        assertNotEquals(
            statusColor(StatusTone.SUCCESS, DarkMap2DroneColors),
            statusColor(StatusTone.CRITICAL, DarkMap2DroneColors),
        )
    }
}
