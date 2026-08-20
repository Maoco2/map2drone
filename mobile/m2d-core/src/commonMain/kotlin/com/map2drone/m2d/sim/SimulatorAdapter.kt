package com.map2drone.m2d.sim

import com.map2drone.m2d.aircraft.AircraftAdapter
import com.map2drone.m2d.aircraft.AircraftCapabilities
import com.map2drone.m2d.aircraft.AircraftEvent
import com.map2drone.m2d.aircraft.AircraftType
import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.camera.CameraAdapter
import com.map2drone.m2d.camera.CameraState
import com.map2drone.m2d.camera.CaptureEvent
import com.map2drone.m2d.flight.AircraftCommand
import com.map2drone.m2d.gimbal.GimbalAdapter
import com.map2drone.m2d.gimbal.GimbalSnapshot
import com.map2drone.m2d.gimbal.GimbalState
import com.map2drone.m2d.mission.MissionDocument
import com.map2drone.m2d.rtk.RtkAdapter
import com.map2drone.m2d.rtk.RtkSnapshot
import com.map2drone.m2d.rtk.RtkStatus
import com.map2drone.m2d.geometry.Coordinate
import com.map2drone.m2d.geometry.Geodesy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull

/**
 * First-class simulator implementing the SAME four adapter contracts as real
 * platforms (aircraft, camera, gimbal, rtk). Kinematic model over the mission
 * route interpreted by the MissionEngine — identical logical flow to DJI.
 *
 * Kotlin cannot implement two interfaces that both declare a property named
 * ``state`` with different types (CameraAdapter.state vs GimbalAdapter.state),
 * so the camera and gimbal adapters are first-class delegate objects exposed as
 * [camera] / [gimbal]; the aircraft and rtk contracts are implemented directly.
 *
 * Used to open a ``.m2d``, fly it in simulation, review warnings, then switch
 * to the real aircraft without touching the pipeline.
 */
class SimulatorAdapter(
    private val document: MissionDocument,
    val samplePeriodMs: Long = 250,
    speedOverrideMps: Double? = null,
) : AircraftAdapter, RtkAdapter {

    private val speedMps = speedOverrideMps ?: document.speedMps.takeIf { it > 0.0 } ?: 10.0

    // ── Camera / Gimbal adapters (delegates) ───────────────────────────────
    private val cameraImpl = SimCamera()
    private val gimbalImpl = SimGimbal()
    val camera: CameraAdapter get() = cameraImpl
    val gimbal: GimbalAdapter get() = gimbalImpl

    // ── AircraftAdapter ────────────────────────────────────────────────────
    override val type: AircraftType = AircraftType.SIMULATOR
    override val capabilities: AircraftCapabilities = AircraftCapabilities.SIMULATOR

    private val _telemetry = MutableStateFlow<TelemetrySnapshot?>(null)
    override val telemetry: Flow<TelemetrySnapshot> = _telemetry.asStateFlow().filterNotNull()

    private val _events = MutableSharedFlow<AircraftEvent>(extraBufferCapacity = 64)
    override val events: Flow<AircraftEvent> = _events.asSharedFlow()

    private var armed = false
    private var flying = false
    private var paused = false
    private var landed = false

    override suspend fun connect(): Result<Unit> = Result.success(Unit)
    override suspend fun disconnect() {
        armed = false
        flying = false
    }

    override suspend fun command(cmd: AircraftCommand): Result<Unit> {
        when (cmd) {
            is AircraftCommand.Goto -> {
                target = Coordinate(cmd.latitude, cmd.longitude)
                targetHeading = cmd.headingDeg
                flying = true
            }
            is AircraftCommand.SetSpeed -> { /* simulated at configured speed */ }
            is AircraftCommand.SetHeading -> targetHeading = cmd.headingDeg
            is AircraftCommand.TakeOff -> {
                armed = true
                flying = true
                targetAltitudeMeters = cmd.altitudeMeters
            }
            is AircraftCommand.Land -> {
                flying = false
                landed = true
            }
            is AircraftCommand.RTL -> {
                target = home
                flying = true
            }
            is AircraftCommand.Pause -> paused = true
            is AircraftCommand.Resume -> paused = false
            is AircraftCommand.Hover -> paused = true
        }
        return Result.success(Unit)
    }

    override fun supports(cmd: AircraftCommand): Boolean = true

    // ── RtkAdapter ─────────────────────────────────────────────────────────
    private val _rtk = MutableStateFlow(RtkSnapshot(RtkStatus.RTK_FIXED, baselineMeters = 0.02, accuracyCm = 1.0))
    override val status: Flow<RtkSnapshot> = _rtk.asSharedFlow()

    // ── Simulation state ───────────────────────────────────────────────────
    private val home: Coordinate =
        document.waypoints.firstOrNull()?.let { Coordinate(it.latitude, it.longitude) }
            ?: Coordinate(0.0, 0.0)

    private var position = home
    private var lastPosition = home
    private var target: Coordinate? = null
    private var targetHeading = 0.0
    private var targetAltitudeMeters = document.waypoints.firstOrNull()?.altitudeMslMeters ?: 0.0
    private var simulatedMs = 0L
    private var batteryPercent = 100.0

    /** Simulated time advanced so far. */
    val elapsedMs: Long get() = simulatedMs

    /** Current simulated position. */
    fun currentPosition(): Coordinate = position

    /** Advance one sample period and return the new telemetry snapshot. */
    fun advance(): TelemetrySnapshot {
        simulatedMs += samplePeriodMs
        if (armed && !paused && !landed) {
            val current = target ?: position
            val distanceToTarget = Geodesy.haversineMeters(position, current)
            val stepDistance = speedMps * samplePeriodMs / 1000.0
            if (distanceToTarget <= stepDistance) {
                if (target != null) {
                    lastPosition = position
                    position = current
                    target = null
                }
            } else {
                lastPosition = position
                position = Geodesy.destination(position, Geodesy.bearingDeg(position, current), stepDistance)
            }
        }
        cameraImpl.tick()
        batteryPercent = (batteryPercent - 0.002).coerceAtLeast(0.0)
        val telemetry = currentTelemetry()
        _telemetry.value = telemetry
        return telemetry
    }

    private fun currentTelemetry(): TelemetrySnapshot {
        val heading = if (position == lastPosition) targetHeading else Geodesy.bearingDeg(lastPosition, position)
        return TelemetrySnapshot(
            timestampMs = simulatedMs,
            latitude = position.latitude,
            longitude = position.longitude,
            altitudeMslMeters = if (armed) targetAltitudeMeters else 0.0,
            headingDeg = heading,
            groundSpeedMps = if (armed && !paused) speedMps else 0.0,
            batteryPercent = batteryPercent,
            gpsStatus = GpsStatus.RTK_FIXED,
            rtk = _rtk.value,
            isArmed = armed,
            mode = if (paused) "PAUSED" else if (armed) "AUTO" else "STANDBY",
        )
    }

    // ── Camera simulator (implements CameraAdapter) ────────────────────────
    private inner class SimCamera : CameraAdapter {
        private val _state = MutableStateFlow(CameraState.IDLE)
        override val state: StateFlow<CameraState> = _state.asStateFlow()

        private val _captures = MutableSharedFlow<CaptureEvent>(extraBufferCapacity = 64)
        override val captures: Flow<CaptureEvent> = _captures.asSharedFlow()

        private var intervalActive = false
        private var intervalMs = 0L
        private var nextCaptureMs = 0L
        private var photoCount = 0

        override suspend fun triggerShutter(): Result<Unit> {
            emitCapture()
            return Result.success(Unit)
        }

        override suspend fun startIntervalCapture(intervalSeconds: Double): Result<Unit> {
            intervalActive = intervalSeconds > 0.0
            intervalMs = (intervalSeconds * 1000.0).toLong().coerceAtLeast(1)
            nextCaptureMs = intervalMs
            _state.value = if (intervalActive) CameraState.CAPTURING_INTERVAL else CameraState.IDLE
            return Result.success(Unit)
        }

        override suspend fun stopCapture(): Result<Unit> {
            intervalActive = false
            _state.value = CameraState.IDLE
            return Result.success(Unit)
        }

        /** Advance interval-capture timing one sample period (called by [advance]). */
        internal fun tick() {
            if (intervalActive) {
                nextCaptureMs -= samplePeriodMs
                if (nextCaptureMs <= 0) {
                    emitCapture()
                    nextCaptureMs = intervalMs
                }
            }
        }

        private fun emitCapture() {
            val telemetry = _telemetry.value ?: return
            val event = CaptureEvent(
                photoIndex = photoCount++,
                timestampMs = simulatedMs,
                success = true,
                latitude = telemetry.latitude,
                longitude = telemetry.longitude,
                altitudeMslMeters = telemetry.altitudeMslMeters,
                headingDeg = telemetry.headingDeg,
            )
            _captures.tryEmit(event)
        }
    }

    // ── Gimbal simulator (implements GimbalAdapter) ────────────────────────
    private inner class SimGimbal : GimbalAdapter {
        private val _state = MutableStateFlow(GimbalSnapshot(GimbalState.IDLE, 0.0, 0.0))
        override val state: Flow<GimbalSnapshot> = _state.asSharedFlow()

        override suspend fun setPitch(deg: Double): Result<Unit> {
            _state.value = GimbalSnapshot(GimbalState.IDLE, deg, _state.value.yawDeg)
            return Result.success(Unit)
        }

        override suspend fun setYaw(deg: Double): Result<Unit> {
            _state.value = GimbalSnapshot(GimbalState.IDLE, _state.value.pitchDeg, deg)
            return Result.success(Unit)
        }
    }
}