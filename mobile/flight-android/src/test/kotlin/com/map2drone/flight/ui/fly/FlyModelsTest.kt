package com.map2drone.flight.ui.fly

import com.map2drone.flight.library.LibraryEntry
import com.map2drone.flight.library.MissionIntegrity
import com.map2drone.flight.library.MissionSummary
import com.map2drone.flight.live.AircraftLiveState
import com.map2drone.m2d.aircraft.GpsStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Fase 14D — Fly state derivation and control gating. */
class FlyModelsTest {

    private fun mission() = MissionSummary(
        entry = LibraryEntry(
            id = "m1",
            fileName = "m.m2d",
            name = "North Quarry",
            lineageId = "l",
            missionVersion = 1,
            producer = "map2drone",
            missionType = "grid",
            waypointCount = 3,
            integrity = MissionIntegrity.VALID,
            importedAtEpochMs = 0,
        ),
        distanceMeters = 1000.0,
        durationSeconds = 600.0,
        altitudeMeters = 100.0,
        gsdCm = 2.5,
        droneName = null,
        cameraName = null,
        waypoints = emptyList(),
    )

    @Test
    fun `no mission maps to no mission status`() {
        assertEquals(FlyStatus.NO_MISSION, flyStatus(null))
    }

    @Test
    fun `a selected mission maps to prepared status`() {
        assertEquals(FlyStatus.PREPARED, flyStatus(mission()))
    }

    @Test
    fun `critical controls are disabled under the feature gate`() {
        assertFalse(canControl(FlyStatus.NO_MISSION))
        assertFalse(canControl(FlyStatus.PREPARED))
        assertFalse(canControl(FlyStatus.READY))
        assertFalse(canControl(FlyStatus.COMPLETED))
        assertFalse(canControl(FlyStatus.ABORTED))
    }

    @Test
    fun `controls become actionable only when running or paused`() {
        assertTrue(canControl(FlyStatus.RUNNING))
        assertTrue(canControl(FlyStatus.PAUSED))
    }

    @Test
    fun `status labels are operator friendly`() {
        assertEquals("Sin misión", statusLabel(FlyStatus.NO_MISSION))
        assertEquals("Preparada", statusLabel(FlyStatus.PREPARED))
        assertEquals("En vuelo", statusLabel(FlyStatus.RUNNING))
    }

    @Test
    fun `combine fly state with empty live state has no invented telemetry`() {
        val state = combineFlyState(mission(), AircraftLiveState())
        assertNotNull(state.mission)
        assertNull(state.gnss)
        assertNull(state.rcConnected)
        assertNull(state.batteryPercent)
        assertNull(state.groundSpeedMps)
        assertNull(state.headingDeg)
        assertNull(state.altitudeMeters)
        assertNull(state.aircraftPosition)
    }

    @Test
    fun `combine fly state with full live state populates telemetry`() {
        val live = AircraftLiveState(
            connected = true,
            aircraftName = "DJI Air 2S",
            rcConnected = true,
            latitude = 41.0,
            longitude = 2.0,
            altitudeMeters = 100.0,
            groundSpeedMps = 6.8,
            headingDeg = 90.0,
            batteryPercent = 78.0,
            gnssStatus = GpsStatus.FIXED,
            satellites = 12,
            cameraDetected = true,
            cameraMode = "PHOTO",
            cameraShooting = false,
            storageRemainingPercent = 60.0,
            gimbalPitchDeg = -10.0,
        )
        val state = combineFlyState(mission(), live)
        assertEquals("Fijo", state.gnss)
        assertEquals(true, state.rcConnected)
        assertEquals(78.0, state.batteryPercent)
        assertEquals(6.8, state.groundSpeedMps)
        assertEquals(90.0, state.headingDeg)
        assertEquals(100.0, state.altitudeMeters)
        assertEquals(41.0, state.aircraftPosition?.latitude)
        assertEquals("PHOTO", state.cameraMode)
        assertEquals(60.0, state.storagePercent)
    }
}
