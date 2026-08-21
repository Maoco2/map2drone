package com.map2drone.flight.session

import com.map2drone.m2d.aircraft.AircraftAdapter
import com.map2drone.m2d.aircraft.AircraftCapabilities
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.camera.CameraAdapter
import com.map2drone.m2d.flight.CommandOutcome
import com.map2drone.m2d.flight.FlightController
import com.map2drone.m2d.gimbal.GimbalAdapter
import com.map2drone.m2d.log.M2dLogWriter
import com.map2drone.m2d.log.PlatformMetadata
import com.map2drone.m2d.mission.MissionCommand
import com.map2drone.m2d.mission.MissionDocument
import com.map2drone.m2d.mission.MissionEngine
import com.map2drone.m2d.mission.MissionEvent
import com.map2drone.m2d.mission.MissionPhase
import com.map2drone.m2d.safety.SafetyAction
import com.map2drone.m2d.safety.SafetyContext
import com.map2drone.m2d.safety.SafetyEngine
import com.map2drone.m2d.safety.SafetyState
import com.map2drone.m2d.sim.SimulatorAdapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** Saves a finished ``.m2dlog`` and returns a display label (file path/name). */
fun interface LogSink {
    fun save(name: String, bytes: ByteArray): String
}

/**
 * Thin orchestration layer over m2d-core: wires an aircraft platform (the
 * SimulatorAdapter by default, or SDK-agnostic DJI [PlatformAdapters] when a
 * real platform is selected) + SafetyEngine + FlightController + MissionEngine
 * and records a ``.m2dlog``. Contains NO flight logic and NO photogrammetry —
 * it only forwards data and exposes a read-only [state] for the UI.
 */
class FlightSession(
    val document: MissionDocument,
    val samplePeriodMs: Long = 100,
    speedOverrideMps: Double? = null,
    private val paceMs: Long = samplePeriodMs,
    private val clock: () -> Long = System::currentTimeMillis,
    private val logSink: LogSink = LogSink { _, _ -> "" },
    private val scope: CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1)),
    adapters: PlatformAdapters? = null,
    /** Aircraft platform metadata recorded once at [start] (Fase 13B). */
    private val platformMetadata: PlatformMetadata? = null,
) {
    val engine = MissionEngine(document)
    val safety = SafetyEngine(
        SafetyContext(
            home = document.waypoints.firstOrNull()?.toCoordinate(),
        ),
    ).addDefaultRules()

    /** Built-in simulator adapter, present only when no real [PlatformAdapters] are provided. */
    val sim: SimulatorAdapter? =
        if (adapters == null) {
            SimulatorAdapter(document, samplePeriodMs = samplePeriodMs, speedOverrideMps = speedOverrideMps)
        } else {
            null
        }

    val aircraft: AircraftAdapter = adapters?.aircraft ?: sim!!
    val camera: CameraAdapter = adapters?.camera ?: sim!!.camera
    val gimbal: GimbalAdapter = adapters?.gimbal ?: sim!!.gimbal
    val controller = FlightController(aircraft, camera, gimbal, safety, document)

    val isSimulator: Boolean get() = sim != null
    val aircraftType: com.map2drone.m2d.aircraft.AircraftType get() = aircraft.type
    val capabilities: AircraftCapabilities get() = aircraft.capabilities

    /** Hex session id written into the ``.m2dlog`` header (available after [start]). */
    val sessionIdHex: String?
        get() = sessionId?.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    /** Wall-clock start of the session (set on [start]). */
    val sessionStartedAtMs: Long get() = startedAtMs

    /** Elapsed session time: simulated for the simulator, wall-clock for real platforms. */
    private fun elapsedMs(): Long = sim?.elapsedMs ?: (clock() - startedAtMs)

    private val _state = MutableStateFlow(SessionUiState())
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    private var started = false
    private var finished = false
    private var startedAtMs = 0L
    private var sessionId: ByteArray? = null
    private var log: M2dLogWriter? = null
    private var safetyEvents = mutableListOf<String>()
    private var lastSafetyDecision = com.map2drone.m2d.safety.SafetyDecision.NOMINAL
    private var tickJob: Job? = null

    private val commandJob = scope.launch { engine.commands.collect(::onMissionCommand) }
    private val eventJob = scope.launch { engine.events.collect(::onMissionEvent) }

    /** Connects the aircraft and arms to READY. */
    suspend fun connect() {
        aircraft.connect()
        engine.armReady()
        refreshState()
    }

    /** Starts execution: takeoff + navigation loop + logging. */
    suspend fun start() {
        if (started || finished) return
        started = true
        startedAtMs = clock()
        aircraft.connect()
        log = newLogWriter()
        platformMetadata?.let { log?.writePlatform(it, elapsedMs()) }
        engine.start()
        launchTick()
    }

    /** Operator Pause: routed through the FlightController safety gate. */
    suspend fun pause() {
        if (finished) return
        controller.userPause()
        engine.pause()
        refreshState()
    }

    /** Operator Resume: routed through the FlightController safety gate. */
    suspend fun resume() {
        if (finished) return
        controller.userResume()
        engine.resume()
        refreshState()
    }

    /** Operator Abort: mission abort → RTH command via the engine. */
    suspend fun abort(reason: String = "operator abort") {
        if (finished) return
        controller.userRtl()
        engine.abort(reason)
    }

    /** Simulated RTH: user command through the controller; mission navigation pauses. */
    suspend fun rth() {
        if (finished) return
        controller.userRtl()
        engine.pause()
        refreshState()
    }

    /** Cancels internal jobs (collectors + tick). The provided scope is not cancelled. */
    fun dispose() {
        tickJob?.cancel()
        commandJob.cancel()
        eventJob.cancel()
    }

    // ── Wiring: MissionCommand → FlightController (Safety > User > Mission) ──
    private suspend fun onMissionCommand(cmd: MissionCommand) {
        val outcome = controller.onMissionCommand(cmd)
        logFlightCommand(cmd, outcome)
        _state.update { it.copy(lastOutcome = outcome) }
    }

    private suspend fun onMissionEvent(event: MissionEvent) {
        when (event) {
            is MissionEvent.PhaseChanged -> {
                log?.writeState(
                    event.to, lastSafetyDecision.state,
                    _state.value.telemetry?.gpsStatus ?: com.map2drone.m2d.aircraft.GpsStatus.NONE,
                    _state.value.telemetry?.rtk?.status ?: com.map2drone.m2d.rtk.RtkStatus.NONE,
                    _state.value.telemetry?.isArmed ?: false,
                    elapsedMs(),
                )
                refreshState()
            }
            is MissionEvent.WaypointEntered -> {
                log?.writeWaypointEntered(event.waypointIndex, elapsedMs())
                _state.update { it.copy(waypointsEntered = it.waypointsEntered + 1) }
            }
            is MissionEvent.PhotoCapture -> {
                log?.writePhoto(event.photoIndex, event.success, elapsedMs())
                if (event.success) _state.update { it.copy(photosCaptured = it.photosCaptured + 1) }
            }
            is MissionEvent.Warning -> Unit
            is MissionEvent.Aborted -> {
                finish(completed = false, reason = event.reason)
            }
            is MissionEvent.Completed -> finish(completed = true)
        }
    }

    // ── Telemetry loop (simulator drives it; real platforms push it) ───────
    private fun launchTick() {
        tickJob = scope.launch {
            if (isSimulator) {
                while (isActive && !finished) {
                    processTelemetry(sim!!.advance())
                    if (paceMs > 0) delay(paceMs) else yield()
                    maybeFinish()
                }
            } else {
                aircraft.telemetry.collect { snapshot -> processTelemetry(snapshot) }
            }
        }
    }

    private suspend fun processTelemetry(telemetry: TelemetrySnapshot) {
        engine.updateTelemetry(telemetry)
        lastSafetyDecision = safety.evaluate(telemetry)
        controller.syncSafety()
        log?.writeTelemetry(telemetry, samplePeriodMs)
        _state.update { current ->
            current.copy(
                telemetry = telemetry,
                aircraftPosition = com.map2drone.m2d.geometry.Coordinate(telemetry.latitude, telemetry.longitude),
                headingDeg = telemetry.headingDeg,
                safetyState = lastSafetyDecision.state,
                safetyAction = lastSafetyDecision.action,
                safetyMessages = lastSafetyDecision.triggeredBy.map { it.message },
                logRecordCount = log?.recordCount ?: 0,
            )
        }
        if (lastSafetyDecision.triggeredBy.isNotEmpty()) {
            safetyEvents.addAll(lastSafetyDecision.triggeredBy.map { it.message })
        }
        // SafetyEngine is the authoritative gate: an ABORT demand ends the
        // mission (the controller already overrides commands with Land/RTL).
        if (lastSafetyDecision.state == SafetyState.ABORT) {
            engine.abort("safety: ${lastSafetyDecision.triggeredBy.joinToString("; ") { it.message }}")
        }
    }

    private suspend fun maybeFinish() {
        when (engine.state.value.phase) {
            MissionPhase.COMPLETE -> finish(completed = true)
            MissionPhase.ABORTED -> finish(completed = false)
            else -> Unit
        }
    }

    // ── Logging ───────────────────────────────────────────────────────────
    private fun newLogWriter(): M2dLogWriter {
        val envelope = document.envelope
        val random = java.security.SecureRandom()
        val id = ByteArray(16) { random.nextInt(256).toByte() }
        sessionId = id
        return M2dLogWriter(
            sessionId = id,
            lineageId = hexToBytes(envelope.mission.lineageId),
            missionVersion = envelope.mission.version,
            payloadSha256 = hexToBytes(envelope.sha256),
            startedAtMs = startedAtMs,
            samplePeriodMs = samplePeriodMs.toInt(),
        )
    }

    private fun logFlightCommand(cmd: MissionCommand, outcome: CommandOutcome) {
        val flight = controller.translateForLog(cmd) ?: return
        log?.writeCommand(flight, success = outcome == CommandOutcome.ACCEPTED, dtMs = elapsedMs())
    }

    private suspend fun finish(completed: Boolean, reason: String? = null) {
        if (finished) return
        finished = true
        tickJob?.cancel()
        val telemetry = _state.value.telemetry
        val bytes = log?.finish()
        val name = "${document.lineageId}_${startedAtMs}.m2dlog"
        val saved = bytes?.let { logSink.save(name, it) }
        val summary = FlightSummary(
            completed = completed,
            aborted = !completed,
            durationMs = clock() - startedAtMs,
            distanceFlownMeters = engine.state.value.distanceFlownMeters,
            photosCaptured = _state.value.photosCaptured,
            finalBatteryPercent = telemetry?.batteryPercent ?: 0.0,
            safetyEvents = safetyEvents.distinct(),
            logSaved = saved,
            reason = reason,
        )
        _state.update { it.copy(ended = true, summary = summary, logRecordCount = log?.recordCount ?: 0) }
        refreshState()
    }

    private fun refreshState() {
        val mission = engine.state.value
        val current = _state.value
        _state.update {
            it.copy(
                phase = mission.phase,
                displayPhase = mission.phase.toDisplayPhase(),
                progressPercent = mission.progressPercent,
                distanceFlownMeters = mission.distanceFlownMeters,
                distanceRemainingMeters = mission.distanceRemainingMeters,
                etaSeconds = mission.etaSeconds,
                currentWaypointIndex = mission.currentWaypointIndex,
                nextWaypointIndex = mission.nextWaypointIndex,
                running = mission.phase.toDisplayPhase() == DisplayPhase.RUNNING,
                telemetry = current.telemetry,
                aircraftPosition = current.aircraftPosition,
            )
        }
    }

    private fun hexToBytes(hex: String): ByteArray = com.map2drone.flight.session.lineageBytes(hex)
}

/**
 * Derives the 16-byte binary lineage used by the ``.m2dlog`` header from the
 * ``.m2d`` lineage string. 32-hex (16 byte) lineages decode directly; arbitrary
 * identifiers are deterministically folded to 16 bytes.
 */
internal fun lineageBytes(hex: String): ByteArray {
    val cleaned = hex.trim().lowercase()
    if (cleaned.length >= 32 && cleaned.length % 2 == 0 && cleaned.all { it in '0'..'9' || it in 'a'..'f' }) {
        return ByteArray(cleaned.length / 2) { i ->
            ((Character.digit(cleaned[i * 2], 16) shl 4) or Character.digit(cleaned[i * 2 + 1], 16)).toByte()
        }
    }
    // Deterministic fallback for non-hex lineage ids: derive 16 bytes.
    val source = cleaned.toByteArray()
    return ByteArray(16) { i -> source.getOrElse(i % source.size) { 0 } }
}