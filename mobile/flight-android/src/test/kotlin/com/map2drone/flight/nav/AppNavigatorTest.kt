package com.map2drone.flight.nav

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Fase 14B — the bottom-navigation navigator must preserve each tab's detail
 * back stack across destination switches and expose a consistent back().
 */
class AppNavigatorTest {

    @Test
    fun `initial state is home with no detail`() {
        val nav = AppNavigator()
        assertEquals(TopLevelDestination.HOME, nav.selectedTab.value)
        assertNull(nav.detail.value)
        assertFalse(nav.canGoBack())
    }

    @Test
    fun `push adds a detail and back pops it`() {
        val nav = AppNavigator()
        nav.push(DetailDestination.MissionDetail("m1"))
        assertEquals(DetailDestination.MissionDetail("m1"), nav.detail.value)
        assertTrue(nav.canGoBack())
        assertTrue(nav.back())
        assertNull(nav.detail.value)
        assertFalse(nav.back(), "back on an empty stack is a no-op")
    }

    @Test
    fun `per-tab detail stacks are preserved across tab switches`() {
        val nav = AppNavigator()
        nav.selectTab(TopLevelDestination.MISSIONS)
        nav.push(DetailDestination.MissionDetail("m1"))
        nav.push(DetailDestination.Preflight("m1"))

        nav.selectTab(TopLevelDestination.HOME)
        assertNull(nav.detail.value, "home tab has no detail")

        nav.selectTab(TopLevelDestination.MISSIONS)
        assertEquals(DetailDestination.Preflight("m1"), nav.detail.value, "missions detail restored")
        assertTrue(nav.canGoBack())
    }

    @Test
    fun `re-selecting the current tab clears its detail stack`() {
        val nav = AppNavigator()
        nav.selectTab(TopLevelDestination.MISSIONS)
        nav.push(DetailDestination.MissionDetail("m1"))
        nav.selectTab(TopLevelDestination.MISSIONS)
        assertNull(nav.detail.value)
        assertFalse(nav.canGoBack())
    }

    @Test
    fun `clearDetail pops to the tab root`() {
        val nav = AppNavigator()
        nav.selectTab(TopLevelDestination.MISSIONS)
        nav.push(DetailDestination.MissionDetail("m1"))
        nav.push(DetailDestination.Preflight("m1"))
        nav.clearDetail()
        assertNull(nav.detail.value)
        assertFalse(nav.canGoBack())
    }

    @Test
    fun `preflight continue opens fly tab and clears the detail stack`() {
        val nav = AppNavigator()
        nav.selectTab(TopLevelDestination.MISSIONS)
        nav.push(DetailDestination.MissionDetail("m1"))
        nav.push(DetailDestination.Preflight("m1"))

        // "Continuar a vuelo" from Preflight.
        nav.clearDetail()
        nav.selectTab(TopLevelDestination.FLY)

        assertEquals(TopLevelDestination.FLY, nav.selectedTab.value)
        assertNull(nav.detail.value, "Fly is a tab root")
        assertFalse(nav.canGoBack(), "back from the Fly tab root is a no-op")
    }
}
