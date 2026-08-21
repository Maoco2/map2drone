package com.map2drone.flight.ui.responsive

import kotlin.test.Test
import kotlin.test.assertEquals

/** Fase 14E — responsive breakpoints. */
class WindowClassTest {

    @Test
    fun `below 600dp is compact`() {
        assertEquals(WindowClass.COMPACT, windowClass(360f))
        assertEquals(WindowClass.COMPACT, windowClass(599f))
    }

    @Test
    fun `600 to 840dp is medium`() {
        assertEquals(WindowClass.MEDIUM, windowClass(600f))
        assertEquals(WindowClass.MEDIUM, windowClass(839f))
    }

    @Test
    fun `840dp and above is expanded`() {
        assertEquals(WindowClass.EXPANDED, windowClass(840f))
        assertEquals(WindowClass.EXPANDED, windowClass(1280f))
    }
}
