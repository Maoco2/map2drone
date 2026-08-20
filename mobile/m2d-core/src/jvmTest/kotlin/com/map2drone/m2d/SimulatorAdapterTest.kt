package com.map2drone.m2d

import com.map2drone.m2d.flight.AircraftCommand
import com.map2drone.m2d.geometry.Coordinate
import com.map2drone.m2d.geometry.Geodesy
import com.map2drone.m2d.rtk.RtkStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SimulatorAdapterTest {

    @Test
    fun fliesAlongTheMissionRoute() = runTest {
        val doc = Fixtures.missionDocument(waypointCount = 4, spacingDeg = 0.001)
        val sim = com.map2drone.m2d.sim.SimulatorAdapter(doc, samplePeriodMs = 100, speedOverrideMps = 10.0)

        sim.connect()
        sim.command(AircraftCommand.TakeOff(doc.waypoints[0].altitudeMslMeters))
        sim.command(AircraftCommand.Goto(doc.waypoints[1].latitude, doc.waypoints[1].longitude, 100.0, 90.0))

        var guard = 0
        var telemetry = sim.advance()
        while (Geodesy.haversineMeters(Coordinate(telemetry.latitude, telemetry.longitude), doc.waypoints[1].toCoordinate()) > 3.0 && guard++ < 1000) {
            telemetry = sim.advance()
        }
        assertTrue(guard < 1000, "simulator never reached waypoint 1")
        val distance = Geodesy.haversineMeters(Coordinate(telemetry.latitude, telemetry.longitude), doc.waypoints[1].toCoordinate())
        assertTrue(distance < 3.0)
        assertEquals(true, telemetry.isArmed)
    }

    @Test
    fun intervalCaptureEmitsPhotos() = runTest {
        val doc = Fixtures.missionDocument(waypointCount = 4)
        val sim = com.map2drone.m2d.sim.SimulatorAdapter(doc, samplePeriodMs = 100, speedOverrideMps = 10.0)
        sim.connect()
        sim.command(AircraftCommand.TakeOff(doc.waypoints[0].altitudeMslMeters))
        sim.camera.startIntervalCapture(0.5) // 500 ms interval

        val photos = mutableListOf<com.map2drone.m2d.camera.CaptureEvent>()
        val job = launch { sim.camera.captures.collect { photos += it } }
        yield()

        repeat(40) { sim.advance() } // 4 s of simulated time
        kotlinx.coroutines.yield()

        assertTrue(photos.size >= 4, "expected interval photos, got ${photos.size}")
        assertTrue(photos.all { it.success })
        job.cancel()
    }

    @Test
    fun implementsTheFourAdapterContracts() = runTest {
        val doc = Fixtures.missionDocument(waypointCount = 2)
        val sim = com.map2drone.m2d.sim.SimulatorAdapter(doc)
        assertTrue(sim is com.map2drone.m2d.aircraft.AircraftAdapter)
        assertTrue(sim.camera is com.map2drone.m2d.camera.CameraAdapter)
        assertTrue(sim.gimbal is com.map2drone.m2d.gimbal.GimbalAdapter)
        assertTrue(sim is com.map2drone.m2d.rtk.RtkAdapter)
        assertEquals(RtkStatus.RTK_FIXED, sim.status.first().status)
    }
}