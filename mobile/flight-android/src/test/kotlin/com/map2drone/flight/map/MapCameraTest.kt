package com.map2drone.flight.map

import kotlin.test.Test
import kotlin.test.assertEquals

/** Fase 14E — local map camera (zoom / fit / center). */
class MapCameraTest {

    @Test
    fun `zoom in increases scale`() {
        assertEquals(1.25f, MapCamera().zoomIn().scale, 0.001f)
    }

    @Test
    fun `zoom out at fit stays at one`() {
        assertEquals(1f, MapCamera().zoomOut().scale, 0.001f)
    }

    @Test
    fun `zoom is clamped`() {
        var camera = MapCamera()
        repeat(20) { camera = camera.zoomIn() }
        assertEquals(8f, camera.scale, 0.001f)
    }

    @Test
    fun `fit resets the camera`() {
        assertEquals(MapCamera(), MapCamera(scale = 2f, offsetX = 0.1f, offsetY = -0.2f).fit())
    }

    @Test
    fun `transform at fit is identity for the center`() {
        assertEquals(0.5f to 0.5f, MapCamera().transform(0.5f, 0.5f))
    }

    @Test
    fun `center on a point centers it`() {
        val camera = MapCamera().centerOn(0.75f, 0.25f)
        val (tx, ty) = camera.transform(0.75f, 0.25f)
        assertEquals(0.5f, tx, 0.001f)
        assertEquals(0.5f, ty, 0.001f)
    }
}
