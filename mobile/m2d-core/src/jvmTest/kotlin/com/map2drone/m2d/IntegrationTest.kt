package com.map2drone.m2d

import com.map2drone.m2d.flight.CommandOutcome
import com.map2drone.m2d.flight.FlightController
import com.map2drone.m2d.geometry.Coordinate
import com.map2drone.m2d.geometry.Geodesy
import com.map2drone.m2d.mission.MissionCommand
import com.map2drone.m2d.mission.MissionEngine
import com.map2drone.m2d.mission.MissionEvent
import com.map2drone.m2d.mission.MissionPhase
import com.map2drone.m2d.safety.SafetyAction
import com.map2drone.m2d.safety.SafetyContext
import com.map2drone.m2d.safety.SafetyEngine
import com.map2drone.m2d.sim.SimulatorAdapter
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * End-to-end pipeline (Fase 11): a ``.m2d`` mission is opened, validated,
 * interpreted by the MissionEngine, translated and gated by the FlightController
 * and flown by the SimulatorAdapter — the same logical flow a DJI adapter will
 * use. Warnings from the SafetyEngine override the mission when they fire.
 */
class IntegrationTest {

    @Test
    fun openInterpretGateAndFlyToCompletion() = runTest {
        val doc = Fixtures.missionDocument(waypointCount = 5, spacingDeg = 0.001, speed = 10.0)
        val sim = SimulatorAdapter(doc, samplePeriodMs = 100, speedOverrideMps = 10.0)
        val safety = SafetyEngine(
            SafetyContext(home = Coordinate(doc.waypoints[0].latitude, doc.waypoints[0].longitude)),
        ).addDefaultRules()
        val controller = FlightController(sim, sim.camera, sim.gimbal, safety, doc)
        val engine = MissionEngine(doc)

        val outcomes = mutableListOf<CommandOutcome>()
        val events = mutableListOf<MissionEvent>()
        val commandJob = launch { engine.commands.collect { outcomes += controller.onMissionCommand(it) } }
        val eventJob = launch { engine.events.collect { events += it } }
        yield()

        sim.connect()
        engine.start()
        yield()

        var guard = 0
        while (engine.state.value.phase != MissionPhase.COMPLETE &&
            engine.state.value.phase != MissionPhase.ABORTED &&
            guard++ < 100_000
        ) {
            val telemetry = sim.advance()
            engine.updateTelemetry(telemetry)
            safety.evaluate(telemetry)
            controller.syncSafety()
            yield()
        }
        commandJob.cancel()
        eventJob.cancel()

        assertEquals(MissionPhase.COMPLETE, engine.state.value.phase, "mission must complete")
        val entered = events.filterIsInstance<MissionEvent.WaypointEntered>()
        assertEquals(5, entered.size)
        assertEquals(0, entered.first().waypointIndex)
        assertEquals(4, entered.last().waypointIndex)
        assertEquals(100.0, engine.state.value.progressPercent, 1.0)
        assertTrue(outcomes.contains(CommandOutcome.ACCEPTED))
        assertTrue(outcomes.none { it == CommandOutcome.REJECTED || it == CommandOutcome.FAILED })
        // Simulator flew: the last commanded Goto (waypoint 4) was reached.
        val finalDistance = Geodesy.haversineMeters(sim.currentPosition(), doc.waypoints[4].toCoordinate())
        assertTrue(finalDistance < 10.0, "simulator must reach waypoint 4, distance=$finalDistance m")
    }

    @Test
    fun safetyOverrideHaltsMissionMidFlight() = runTest {
        val doc = Fixtures.missionDocument(waypointCount = 5, spacingDeg = 0.001, speed = 10.0)
        val sim = SimulatorAdapter(doc, samplePeriodMs = 100, speedOverrideMps = 10.0)
        val safety = SafetyEngine(
            SafetyContext(home = Coordinate(doc.waypoints[0].latitude, doc.waypoints[0].longitude)),
        ).addDefaultRules()
        val controller = FlightController(sim, sim.camera, sim.gimbal, safety, doc)
        val engine = MissionEngine(doc)

        val outcomes = mutableListOf<CommandOutcome>()
        val commandJob = launch { engine.commands.collect { outcomes += controller.onMissionCommand(it) } }
        yield()

        sim.connect()
        engine.start()
        yield()

        // Fly a bit, then force an ABORT safety condition.
        var guard = 0
        while (engine.state.value.phase != MissionPhase.COMPLETE &&
            engine.state.value.phase != MissionPhase.ABORTED &&
            guard++ < 100_000
        ) {
            val telemetry = sim.advance()
            engine.updateTelemetry(telemetry)
            // Simulated catastrophic battery failure mid-flight.
            val critical = telemetry.copy(batteryPercent = 0.0)
            safety.evaluate(critical)
            controller.syncSafety()
            if (safety.currentAction() == SafetyAction.ABORT) {
                // Safety now overrides the next mission command.
                val overridden = controller.onMissionCommand(MissionCommand.GoToWaypoint(0))
                assertEquals(CommandOutcome.SAFETY_OVERRIDE, overridden)
                engine.abort("safety abort")
                break
            }
            yield()
        }
        commandJob.cancel()

        assertEquals(MissionPhase.ABORTED, engine.state.value.phase)
        assertEquals(SafetyAction.ABORT, controller.state.value.lastSafetyAction)
    }
}