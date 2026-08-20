package com.map2drone.m2d.mission

import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.geometry.Coordinate
import com.map2drone.m2d.geometry.Geodesy
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Interprets a loaded [MissionDocument] and drives execution by emitting
 * [MissionCommand]s and [MissionEvent]s. It performs ZERO photogrammetry,
 * optimization or physics — it only navigates the given waypoints and reports
 * state/progress. It never knows any SDK; priority arbitration with the
 * SafetyEngine happens in the FlightController.
 */
class MissionEngine(private val document: MissionDocument) {
    private val _state = MutableStateFlow(MissionState(phase = MissionPhase.LOADED))
    val state: StateFlow<MissionState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<MissionEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<MissionEvent> = _events.asSharedFlow()

    private val _commands = MutableSharedFlow<MissionCommand>(extraBufferCapacity = 64)
    val commands: SharedFlow<MissionCommand> = _commands.asSharedFlow()

    private var started = false
    private var targetIndex: Int? = null
    private var distanceFlown = 0.0
    private var photoCount = 0

    /** Arrival tolerance when deciding a waypoint is reached. */
    val arrivalRadiusMeters: Double = 5.0

    /** Transition to PREFLIGHT/READY; the operator may still abort. */
    fun armReady() {
        setPhase(MissionPhase.READY)
    }

    /** Starts execution: takeoff, capture plan, first waypoint. */
    fun start() {
        if (document.waypoints.isEmpty()) {
            abort("mission has no waypoints")
            return
        }
        started = true
        targetIndex = 0
        setPhase(MissionPhase.TAKEOFF)
        emitCommand(MissionCommand.TakeOff)
        when (document.capturePlan.mode) {
            CaptureMode.TIME -> emitCommand(
                MissionCommand.StartPhotoTime(document.capturePlan.intervalSeconds ?: 0.0),
            )
            CaptureMode.DISTANCE -> emitCommand(
                MissionCommand.StartPhotoDistance(document.capturePlan.spacingMeters ?: 0.0),
            )
            CaptureMode.NONE -> {}
        }
        emitCommand(MissionCommand.GoToWaypoint(0))
        updateProgress(0)
        setPhase(MissionPhase.ACTIVE)
    }

    /** Feed telemetry; the engine decides when a waypoint is reached. */
    fun updateTelemetry(telemetry: TelemetrySnapshot) {
        if (!started) return
        if (_state.value.phase == MissionPhase.ABORTED || _state.value.phase == MissionPhase.COMPLETE) return
        val idx = targetIndex ?: return
        val target = document.waypoints[idx]
        val position = Coordinate(telemetry.latitude, telemetry.longitude)
        val distance = Geodesy.haversineMeters(position, target.toCoordinate())
        if (distance <= arrivalRadiusMeters) {
            onArrive(idx)
        } else {
            updateProgress(idx, distance)
        }
    }

    fun pause() {
        if (!started || _state.value.phase != MissionPhase.ACTIVE) return
        emitCommand(MissionCommand.Pause)
        setPhase(MissionPhase.PAUSE)
    }

    fun resume() {
        if (_state.value.phase != MissionPhase.PAUSE) return
        emitCommand(MissionCommand.Resume)
        setPhase(MissionPhase.ACTIVE)
    }

    fun abort(reason: String) {
        if (_state.value.phase == MissionPhase.ABORTED || _state.value.phase == MissionPhase.COMPLETE) return
        started = false
        targetIndex = null
        emitEvent(MissionEvent.Aborted(reason))
        emitCommand(MissionCommand.RTH)
        setPhase(MissionPhase.ABORTED)
    }

    /** Photo results arriving from the camera adapter are mapped to progress. */
    fun onPhotoCapture(photoIndex: Int, success: Boolean) {
        emitEvent(MissionEvent.PhotoCapture(photoIndex, success))
        if (success) photoCount = maxOf(photoCount, photoIndex + 1)
    }

    fun complete() {
        started = false
        targetIndex = null
        _state.value = _state.value.copy(
            progressPercent = 100.0,
            distanceRemainingMeters = 0.0,
            etaSeconds = 0.0,
            nextWaypointIndex = null,
        )
        setPhase(MissionPhase.COMPLETE)
        emitEvent(MissionEvent.Completed(document.waypoints.size))
    }

    private fun onArrive(idx: Int) {
        emitEvent(MissionEvent.WaypointEntered(idx))
        val waypoint = document.waypoints[idx]
        if (idx > 0) distanceFlown += document.segmentDistances[idx - 1]
        if (waypoint.isPhotoTrigger) {
            emitEvent(MissionEvent.PhotoCapture(photoCount, true))
            photoCount++
        }
        if (idx == document.waypoints.lastIndex) {
            emitCommand(MissionCommand.Land)
            setPhase(MissionPhase.LANDING)
            complete()
        } else {
            targetIndex = idx + 1
            emitCommand(MissionCommand.GoToWaypoint(idx + 1))
            updateProgress(idx + 1)
        }
    }

    private fun updateProgress(idx: Int, distanceToTarget: Double? = null) {
        val remaining = document.distanceRemainingFrom(idx, distanceToTarget ?: 0.0)
        val total = document.totalDistanceMeters
        val progress = if (total > 0.0) (distanceFlown / total * 100.0).coerceIn(0.0, 100.0) else 0.0
        val speed = document.speedMps
        val eta = remaining?.takeIf { speed > 0.0 }?.let { it / speed }
        _state.value = _state.value.copy(
            currentWaypointIndex = idx - 1,
            nextWaypointIndex = idx,
            progressPercent = progress,
            distanceFlownMeters = distanceFlown,
            distanceRemainingMeters = remaining ?: 0.0,
            etaSeconds = eta,
        )
    }

    private fun setPhase(phase: MissionPhase) {
        val from = _state.value.phase
        if (from == phase) return
        _state.value = _state.value.copy(phase = phase)
        emitEvent(MissionEvent.PhaseChanged(from, phase))
    }

    private fun emitCommand(command: MissionCommand) {
        _commands.tryEmit(command)
    }

    private fun emitEvent(event: MissionEvent) {
        _events.tryEmit(event)
    }
}