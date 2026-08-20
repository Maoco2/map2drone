package com.map2drone.m2d.flight

import com.map2drone.m2d.aircraft.AircraftAdapter
import com.map2drone.m2d.camera.CameraAdapter
import com.map2drone.m2d.gimbal.GimbalAdapter
import com.map2drone.m2d.mission.MissionCommand
import com.map2drone.m2d.mission.MissionDocument
import com.map2drone.m2d.safety.SafetyAction
import com.map2drone.m2d.safety.SafetyEngine
import com.map2drone.m2d.safety.SafetyState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Result of routing a command through the safety gate. */
enum class CommandOutcome {
    ACCEPTED,
    BLOCKED,
    SAFETY_OVERRIDE,
    REJECTED,
    FAILED,
}

/** Controller-observable flight state. */
data class FlightState(
    val isArmed: Boolean = false,
    val userPaused: Boolean = false,
    val safetyState: SafetyState = SafetyState.NOMINAL,
    val lastSafetyAction: SafetyAction = SafetyAction.NONE,
    val lastOutcome: CommandOutcome? = null,
)

/**
 * Independent translation layer between the [MissionEngine] and the adapters.
 * It translates abstract [MissionCommand]s into concrete SDK-agnostic
 * [FlightCommand]s, routes them to the correct adapter and applies the single
 * safety gate with explicit priority: **SafetyEngine > User > MissionEngine**.
 */
class FlightController(
    private val aircraft: AircraftAdapter,
    private val camera: CameraAdapter,
    private val gimbal: GimbalAdapter,
    private val safetyEngine: SafetyEngine,
    private val document: MissionDocument,
) {
    private val _state = MutableStateFlow(FlightState())
    val state: StateFlow<FlightState> = _state.asStateFlow()

    /** Mission-origin commands. Blocked or overridden by any active safety action. */
    suspend fun onMissionCommand(cmd: MissionCommand): CommandOutcome {
        val action = safetyEngine.currentAction()
        if (action != SafetyAction.NONE) {
            return executeSafetyAction(action)
        }
        return dispatchMission(cmd)
    }

    /** User-origin commands. Overridden by any active safety action. */
    suspend fun userPause(): CommandOutcome = dispatchUser(MissionCommand.Pause)
    suspend fun userResume(): CommandOutcome = dispatchUser(MissionCommand.Resume)
    suspend fun userRtl(): CommandOutcome = dispatchUser(MissionCommand.RTH)
    suspend fun userLand(): CommandOutcome = dispatchUser(MissionCommand.Land)

    private suspend fun dispatchUser(cmd: MissionCommand): CommandOutcome {
        val action = safetyEngine.currentAction()
        if (action != SafetyAction.NONE) {
            return executeSafetyAction(action)
        }
        val outcome = dispatchMission(cmd)
        if (cmd is MissionCommand.Pause) _state.value = _state.value.copy(userPaused = true)
        if (cmd is MissionCommand.Resume) _state.value = _state.value.copy(userPaused = false)
        return outcome
    }

    /** Safety re-evaluation may occur between commands; sync controller state. */
    fun syncSafety() {
        val decision = safetyEngine.decision.value
        _state.value = _state.value.copy(
            safetyState = decision.state,
            lastSafetyAction = decision.action,
        )
    }

    private suspend fun executeSafetyAction(action: SafetyAction): CommandOutcome {
        _state.value = _state.value.copy(lastSafetyAction = action)
        return when (action) {
            SafetyAction.NONE, SafetyAction.WARN -> CommandOutcome.ACCEPTED
            SafetyAction.REDUCE_SPEED -> CommandOutcome.BLOCKED
            SafetyAction.PAUSE -> {
                dispatch(FlightCommand.Aircraft(AircraftCommand.Pause))
                CommandOutcome.SAFETY_OVERRIDE
            }
            SafetyAction.RTL -> {
                dispatch(FlightCommand.Aircraft(AircraftCommand.RTL))
                CommandOutcome.SAFETY_OVERRIDE
            }
            SafetyAction.LAND, SafetyAction.ABORT -> {
                dispatch(FlightCommand.Aircraft(AircraftCommand.Land))
                CommandOutcome.SAFETY_OVERRIDE
            }
        }
    }

    private suspend fun dispatchMission(cmd: MissionCommand): CommandOutcome {
        val flight = translate(cmd)
            ?: return updateOutcome(CommandOutcome.REJECTED)
        return dispatch(flight)
    }

    private fun translate(cmd: MissionCommand): FlightCommand? = when (cmd) {
        is MissionCommand.GoToWaypoint -> {
            val wp = document.waypoints.getOrNull(cmd.waypointIndex) ?: return null
            FlightCommand.Aircraft(
                AircraftCommand.Goto(wp.latitude, wp.longitude, wp.altitudeMslMeters, wp.headingDeg),
            )
        }
        is MissionCommand.SetSpeed -> FlightCommand.Aircraft(AircraftCommand.SetSpeed(cmd.speedMps))
        is MissionCommand.StartPhotoTime -> FlightCommand.Camera(CameraCommand.StartInterval(cmd.intervalSeconds))
        is MissionCommand.StartPhotoDistance -> FlightCommand.Camera(CameraCommand.StartDistance(cmd.spacingMeters))
        is MissionCommand.StopCapture -> FlightCommand.Camera(CameraCommand.Stop)
        is MissionCommand.SetGimbal -> FlightCommand.Gimbal(GimbalCommand.SetPitch(cmd.pitchDeg))
        is MissionCommand.Pause -> FlightCommand.Aircraft(AircraftCommand.Pause)
        is MissionCommand.Resume -> FlightCommand.Aircraft(AircraftCommand.Resume)
        is MissionCommand.RTH -> FlightCommand.Aircraft(AircraftCommand.RTL)
        is MissionCommand.Land -> FlightCommand.Aircraft(AircraftCommand.Land)
        is MissionCommand.TakeOff -> FlightCommand.Aircraft(
            AircraftCommand.TakeOff(document.waypoints.firstOrNull()?.altitudeMslMeters ?: 0.0),
        )
    }

    /** Translated flight command for a mission command (used for .m2dlog logging). */
    fun translateForLog(cmd: MissionCommand): FlightCommand? = translate(cmd)

    private suspend fun dispatch(flight: FlightCommand): CommandOutcome {
        val outcome = when (flight) {
            is FlightCommand.Aircraft -> routeAircraft(flight.cmd)
            is FlightCommand.Camera -> routeCamera(flight.cmd)
            is FlightCommand.Gimbal -> routeGimbal(flight.cmd)
        }
        return updateOutcome(outcome)
    }

    private suspend fun routeAircraft(cmd: AircraftCommand): CommandOutcome {
        if (!aircraft.supports(cmd)) return CommandOutcome.REJECTED
        return if (aircraft.command(cmd).isSuccess) CommandOutcome.ACCEPTED else CommandOutcome.FAILED
    }

    private suspend fun routeCamera(cmd: CameraCommand): CommandOutcome {
        val result = when (cmd) {
            is CameraCommand.StartInterval -> camera.startIntervalCapture(cmd.intervalSeconds)
            is CameraCommand.StartDistance -> camera.startIntervalCapture(0.0)
            is CameraCommand.Stop -> camera.stopCapture()
            is CameraCommand.TriggerNow -> camera.triggerShutter()
        }
        return if (result.isSuccess) CommandOutcome.ACCEPTED else CommandOutcome.FAILED
    }

    private suspend fun routeGimbal(cmd: GimbalCommand): CommandOutcome {
        val result = when (cmd) {
            is GimbalCommand.SetPitch -> gimbal.setPitch(cmd.deg)
            is GimbalCommand.SetYaw -> gimbal.setYaw(cmd.deg)
            is GimbalCommand.SetMode -> Result.success(Unit)
        }
        return if (result.isSuccess) CommandOutcome.ACCEPTED else CommandOutcome.FAILED
    }

    private fun updateOutcome(outcome: CommandOutcome): CommandOutcome {
        _state.value = _state.value.copy(lastOutcome = outcome)
        return outcome
    }
}