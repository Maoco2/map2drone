package com.map2drone.m2d

import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.mission.MissionCommand
import com.map2drone.m2d.mission.MissionEngine
import com.map2drone.m2d.mission.MissionEvent
import com.map2drone.m2d.mission.MissionPhase
import com.map2drone.m2d.rtk.RtkSnapshot
import com.map2drone.m2d.rtk.RtkStatus
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MissionEngineTest {

    private fun telemetry(lat: Double, lon: Double, battery: Double = 95.0): TelemetrySnapshot =
        TelemetrySnapshot(
            timestampMs = 0,
            latitude = lat,
            longitude = lon,
            altitudeMslMeters = 100.0,
            headingDeg = 90.0,
            groundSpeedMps = 6.8,
            batteryPercent = battery,
            gpsStatus = GpsStatus.RTK_FIXED,
            rtk = RtkSnapshot(RtkStatus.RTK_FIXED),
            isArmed = true,
            mode = "AUTO",
        )

    @Test
    fun startEmitsTakeoffCaptureAndFirstWaypoint() = runTest {
        val doc = Fixtures.missionDocument(waypointCount = 3)
        val engine = MissionEngine(doc)
        val commands = mutableListOf<MissionCommand>()
        val job = launch { engine.commands.collect { commands += it } }
        kotlinx.coroutines.yield()
        engine.start()
        kotlinx.coroutines.yield()

        assertEquals(MissionPhase.ACTIVE, engine.state.value.phase)
        assertTrue(commands.any { it is MissionCommand.TakeOff })
        assertTrue(commands.any { it is MissionCommand.StartPhotoTime })
        assertEquals(
            MissionCommand.GoToWaypoint(0),
            commands.first { it is MissionCommand.GoToWaypoint },
        )
        job.cancel()
    }

    @Test
    fun advancingThroughWaypointsCompletes() = runTest {
        val doc = Fixtures.missionDocument(waypointCount = 3, spacingDeg = 0.001)
        val engine = MissionEngine(doc)
        val commands = mutableListOf<MissionCommand>()
        val waypoints = mutableListOf<MissionEvent.WaypointEntered>()
        val events = mutableListOf<MissionEvent>()
        val jobCommands = launch { engine.commands.collect { commands += it } }
        val jobEvents = launch { engine.events.collect { events += it } }
        kotlinx.coroutines.yield()

        engine.start()
        kotlinx.coroutines.yield()
        // Fly to each waypoint.
        for (i in 0..2) {
            val wp = doc.waypoints[i]
            kotlinx.coroutines.yield()
            engine.updateTelemetry(telemetry(wp.latitude, wp.longitude))
        }
        kotlinx.coroutines.yield()

        assertEquals(MissionPhase.COMPLETE, engine.state.value.phase)
        assertEquals(3, events.filterIsInstance<MissionEvent.WaypointEntered>().size)
        assertTrue(commands.any { it is MissionCommand.Land })
        jobCommands.cancel()
        jobEvents.cancel()
    }

    @Test
    fun abortEmitsRthAndAborted() = runTest {
        val doc = Fixtures.missionDocument(waypointCount = 3)
        val engine = MissionEngine(doc)
        val commands = mutableListOf<MissionCommand>()
        val events = mutableListOf<MissionEvent>()
        val jobCommands = launch { engine.commands.collect { commands += it } }
        val jobEvents = launch { engine.events.collect { events += it } }
        kotlinx.coroutines.yield()

        engine.start()
        kotlinx.coroutines.yield()
        engine.abort("operator abort")
        kotlinx.coroutines.yield()

        assertEquals(MissionPhase.ABORTED, engine.state.value.phase)
        assertTrue(commands.any { it is MissionCommand.RTH })
        assertTrue(events.any { it is MissionEvent.Aborted && it.reason == "operator abort" })
        // No further navigation after abort.
        val nextCommands = commands.size
        engine.updateTelemetry(telemetry(doc.waypoints[1].latitude, doc.waypoints[1].longitude))
        assertEquals(nextCommands, commands.size)
        jobCommands.cancel()
        jobEvents.cancel()
    }

    @Test
    fun pauseAndResumeTogglePhase() = runTest {
        val doc = Fixtures.missionDocument(waypointCount = 3)
        val engine = MissionEngine(doc)
        val commands = mutableListOf<MissionCommand>()
        val job = launch { engine.commands.collect { commands += it } }
        kotlinx.coroutines.yield()

        engine.start()
        kotlinx.coroutines.yield()
        engine.pause()
        kotlinx.coroutines.yield()
        assertEquals(MissionPhase.PAUSE, engine.state.value.phase)
        assertTrue(commands.any { it is MissionCommand.Pause })
        engine.resume()
        kotlinx.coroutines.yield()
        assertEquals(MissionPhase.ACTIVE, engine.state.value.phase)
        assertTrue(commands.any { it is MissionCommand.Resume })
        job.cancel()
    }
}