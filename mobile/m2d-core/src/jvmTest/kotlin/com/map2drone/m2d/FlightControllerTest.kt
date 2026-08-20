package com.map2drone.m2d

import com.map2drone.m2d.aircraft.AircraftAdapter
import com.map2drone.m2d.aircraft.AircraftEvent
import com.map2drone.m2d.aircraft.AircraftType
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.camera.CameraAdapter
import com.map2drone.m2d.camera.CameraState
import com.map2drone.m2d.camera.CaptureEvent
import com.map2drone.m2d.flight.AircraftCommand
import com.map2drone.m2d.flight.CommandOutcome
import com.map2drone.m2d.flight.FlightController
import com.map2drone.m2d.gimbal.GimbalAdapter
import com.map2drone.m2d.gimbal.GimbalSnapshot
import com.map2drone.m2d.gimbal.GimbalState
import com.map2drone.m2d.mission.MissionCommand
import com.map2drone.m2d.rtk.RtkAdapter
import com.map2drone.m2d.rtk.RtkSnapshot
import com.map2drone.m2d.safety.SafetyAction
import com.map2drone.m2d.safety.SafetyContext
import com.map2drone.m2d.safety.SafetyEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FlightControllerTest {

    private class FakeAircraft : AircraftAdapter {
        val sent = mutableListOf<AircraftCommand>()
        override val type: AircraftType = AircraftType.FUTURE
        override val telemetry: Flow<TelemetrySnapshot> = emptyFlow()
        override val events: Flow<AircraftEvent> = emptyFlow()
        override suspend fun connect(): Result<Unit> = Result.success(Unit)
        override suspend fun disconnect() {}
        override suspend fun command(cmd: AircraftCommand): Result<Unit> {
            sent += cmd
            return Result.success(Unit)
        }

        override fun supports(cmd: AircraftCommand): Boolean = true
    }

    private class FakeCamera : CameraAdapter {
        var intervalSeconds: Double? = null
        var stopped = false
        var shutterTriggers = 0
        override val state: StateFlow<CameraState> = MutableStateFlow(CameraState.IDLE).asStateFlow()
        override val captures: Flow<CaptureEvent> = emptyFlow()
        override suspend fun triggerShutter(): Result<Unit> {
            shutterTriggers++
            return Result.success(Unit)
        }

        override suspend fun startIntervalCapture(intervalSeconds: Double): Result<Unit> {
            this.intervalSeconds = intervalSeconds
            return Result.success(Unit)
        }

        override suspend fun stopCapture(): Result<Unit> {
            stopped = true
            return Result.success(Unit)
        }
    }

    private class FakeGimbal : GimbalAdapter {
        var pitchDeg: Double? = null
        override val state: Flow<GimbalSnapshot> =
            MutableStateFlow(GimbalSnapshot(GimbalState.IDLE, 0.0, 0.0)).asStateFlow()
        override suspend fun setPitch(deg: Double): Result<Unit> {
            pitchDeg = deg
            return Result.success(Unit)
        }

        override suspend fun setYaw(deg: Double): Result<Unit> = Result.success(Unit)
    }

    private class FakeRtk : RtkAdapter {
        override val status: Flow<RtkSnapshot> =
            MutableStateFlow(RtkSnapshot(com.map2drone.m2d.rtk.RtkStatus.RTK_FIXED)).asStateFlow()
    }

    @Test
    fun goToWaypointRoutesGotoToAircraft() = runTest {
        val doc = Fixtures.missionDocument(waypointCount = 3)
        val aircraft = FakeAircraft()
        val camera = FakeCamera()
        val gimbal = FakeGimbal()
        val safety = SafetyEngine()
        val controller = FlightController(aircraft, camera, gimbal, safety, doc)

        val outcome = controller.onMissionCommand(MissionCommand.GoToWaypoint(1))
        assertEquals(CommandOutcome.ACCEPTED, outcome)
        val goto = aircraft.sent.filterIsInstance<AircraftCommand.Goto>().single()
        assertEquals(doc.waypoints[1].latitude, goto.latitude, 1e-9)
        assertEquals(doc.waypoints[1].longitude, goto.longitude, 1e-9)
    }

    @Test
    fun startPhotoTimeRoutesIntervalToCamera() = runTest {
        val doc = Fixtures.missionDocument(waypointCount = 3)
        val cameraFake = FakeCamera()
        val controller = FlightController(FakeAircraft(), cameraFake, FakeGimbal(), SafetyEngine(), doc)
        val outcome = controller.onMissionCommand(MissionCommand.StartPhotoTime(5.0))
        assertEquals(CommandOutcome.ACCEPTED, outcome)
        assertEquals(5.0, cameraFake.intervalSeconds!!, 1e-9)
    }

    @Test
    fun setGimbalRoutesPitchToGimbal() = runTest {
        val doc = Fixtures.missionDocument(waypointCount = 3)
        val gimbal = FakeGimbal()
        val controller = FlightController(FakeAircraft(), FakeCamera(), gimbal, SafetyEngine(), doc)
        val outcome = controller.onMissionCommand(MissionCommand.SetGimbal(-90.0))
        assertEquals(CommandOutcome.ACCEPTED, outcome)
        assertEquals(-90.0, gimbal.pitchDeg!!, 1e-9)
    }

    @Test
    fun safetyAbortOverridesMissionCommand() = runTest {
        val doc = Fixtures.missionDocument(waypointCount = 3)
        val aircraft = FakeAircraft()
        val safety = SafetyEngine(SafetyContext(home = com.map2drone.m2d.geometry.Coordinate(37.10, -3.60)))
        safety.addRule(com.map2drone.m2d.safety.BatteryRule())
        val controller = FlightController(aircraft, FakeCamera(), FakeGimbal(), safety, doc)

        val critical = TelemetrySnapshot(
            timestampMs = 0,
            latitude = 37.10,
            longitude = -3.60,
            altitudeMslMeters = 100.0,
            headingDeg = 0.0,
            groundSpeedMps = 0.0,
            batteryPercent = 5.0,
            gpsStatus = com.map2drone.m2d.aircraft.GpsStatus.RTK_FIXED,
            rtk = RtkSnapshot(com.map2drone.m2d.rtk.RtkStatus.RTK_FIXED),
            isArmed = true,
            mode = "AUTO",
        )
        safety.evaluate(critical)

        val outcome = controller.onMissionCommand(MissionCommand.GoToWaypoint(0))
        assertEquals(CommandOutcome.SAFETY_OVERRIDE, outcome)
        // The Goto must NOT be dispatched; LAND is issued instead.
        assertTrue(aircraft.sent.none { it is AircraftCommand.Goto })
        assertTrue(aircraft.sent.any { it is AircraftCommand.Land })
        assertEquals(SafetyAction.ABORT, controller.state.value.lastSafetyAction)
    }

    @Test
    fun safetyPriorityOverUserCommandToo() = runTest {
        val doc = Fixtures.missionDocument(waypointCount = 3)
        val aircraft = FakeAircraft()
        val safety = SafetyEngine()
        safety.trigger(
            com.map2drone.m2d.safety.RuleTrigger("x", "force abort", com.map2drone.m2d.safety.SafetyState.ABORT),
        )
        val controller = FlightController(aircraft, FakeCamera(), FakeGimbal(), safety, doc)
        val outcome = controller.userPause()
        assertEquals(CommandOutcome.SAFETY_OVERRIDE, outcome)
        assertTrue(aircraft.sent.any { it is AircraftCommand.Land })
        assertTrue(aircraft.sent.none { it is AircraftCommand.Pause })
    }
}