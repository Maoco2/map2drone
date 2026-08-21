package com.map2drone.dji

import com.map2drone.dji.bridge.DjiSdkBridge
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Fase 13C-C — pure, deterministic command-stream controller over [DjiSdkBridge].
 * No DJI classes, no Android, no hardware. Drives the bridge primitives
 * (`configureVirtualStick` + `sendVirtualStickCommand`) and enforces the 13C-C
 * invariants:
 *
 *  - **Explicit modes only**: the session refuses to stream unless the snapshot
 *    confirms `VELOCITY_CONTROL` modes after [configureVirtualStick]; a
 *    read-back mismatch yields [CONFIG_MISMATCH] with zero commands sent.
 *  - **ZERO-VELOCITY hold**: under those modes `(0,0,0,0)` is a hold; the
 *    default source emits only [DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND].
 *  - **Envelope**: every command is clamped by [DjiVirtualStickEnvelope] before
 *    the bridge sees it.
 *  - **Watchdog / timeout**: a per-command timeout and a heartbeat deadline
 *    (time since last ACCEPTED command) both force EMERGENCY.
 *  - **Pilot priority**: if the snapshot shows `enabled=false` mid-stream the
 *    loop stops immediately ([PILOT_OVERRIDE]) and never sends again.
 *  - **Emergency shutdown**: neutral hold → `setVirtualStickEnabled(false)`
 *    (best-effort) → verified disabled.
 *
 * The stream loop runs synchronously inside [start]; external control
 * ([requestStop], [requestEmergency], [simulateHeartbeatLoss]) is flag-based and
 * is observed between sends, so a blocked send is bounded by [commandTimeoutMs].
 */
class DjiVirtualStickCommandSession(
    private val bridge: DjiSdkBridge,
    private val config: DjiVirtualStickCommandConfig = DjiVirtualStickCommandConfig(),
    /**
     * Fase 13C-D — when non-null the session runs in MOVEMENT mode: it allows an
     * armed/flying aircraft and, every tick before sending, evaluates the
     * movement guard over [movementState]. Any abort stops the stream. When null
     * the session refuses to stream while flying (13C-C command validation).
     */
    private val movementConfig: DjiVirtualStickMovementConfig? = null,
    /** Supplies the normalized movement snapshot; required in movement mode. */
    private val movementState: (() -> DjiStubMovementState?)? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {

    /** Session state machine (13C-C §4.1). */
    var state: DjiVirtualStickSessionState = DjiVirtualStickSessionState.IDLE
        private set

    @Volatile
    private var stopRequested = false

    @Volatile
    private var emergencyRequested = false

    @Volatile
    private var requestedReason: String? = null

    @Volatile
    private var nextStallMs = 0L

    /**
     * Runs the full lifecycle. Suspends until the stream ends (operator stop,
     * script exhaustion, watchdog, rejection, override, disconnect) and returns
     * the normalized result. [onCommand] receives every per-command result
     * (including clamped/timeout markers) for the UI/recorder.
     */
    suspend fun start(
        source: DjiVirtualStickCommandSource,
        onCommand: ((DjiStubVirtualStickCommandResult) -> Unit)? = null,
    ): DjiVirtualStickStreamResult {
        val restartable = state == DjiVirtualStickSessionState.IDLE ||
            state == DjiVirtualStickSessionState.EMERGENCY
        if (!restartable) {
            return DjiVirtualStickStreamResult(
                reason = REASON_ALREADY_RUNNING,
                finalState = state,
            )
        }
        reset()

        val pre = bridge.readVirtualStickSnapshot()
        if (pre == null) {
            setState(DjiVirtualStickSessionState.IDLE)
            return DjiVirtualStickStreamResult(reason = ERROR_NO_PRODUCT, finalState = state)
        }
        // Command-validation mode refuses to stream while flying/armed. Movement
        // mode (13C-D) intentionally allows it, but then enforces the guard.
        if (movementConfig == null && (pre.isArmed || pre.isFlying)) {
            setState(DjiVirtualStickSessionState.IDLE)
            return DjiVirtualStickStreamResult(
                reason = ERROR_BLOCKED_FLYING,
                finalState = state,
                anomaly = "stream refused: flying=${pre.isFlying}, armed=${pre.isArmed}",
            )
        }
        if (pre.enabled != true) {
            setState(DjiVirtualStickSessionState.IDLE)
            return DjiVirtualStickStreamResult(reason = ERROR_NOT_ENABLED, finalState = state)
        }

        setState(DjiVirtualStickSessionState.CONFIGURING)
        val configured = bridge.configureVirtualStick(config)
        if (configured.djiErrorCode != null) {
            setState(DjiVirtualStickSessionState.IDLE)
            return DjiVirtualStickStreamResult(
                reason = REASON_CANCELLED,
                finalState = state,
                lastErrorCode = configured.djiErrorCode,
                lastErrorDescription = configured.djiErrorDescription,
            )
        }
        if (configured.djiErrorDescription != null) {
            val mismatch = configured.djiErrorDescription == CONFIG_MISMATCH
            setState(DjiVirtualStickSessionState.IDLE)
            return DjiVirtualStickStreamResult(
                reason = if (mismatch) REASON_CONFIG_MISMATCH else REASON_CANCELLED,
                finalState = state,
                lastErrorDescription = configured.djiErrorDescription,
                anomaly = if (mismatch) CONFIG_MISMATCH else null,
            )
        }

        var lastAcceptedAt = now()
        var sequence = 0
        var consecutiveFailures = 0
        var commandsSent = 0
        var acceptedCount = 0
        var lastErrorCode: Int? = null
        var lastErrorDescription: String? = null
        var anomaly: String? = null
        var reason: String? = null
        var streamed = false

        setState(DjiVirtualStickSessionState.STREAMING)
        streamed = true
        while (state == DjiVirtualStickSessionState.STREAMING) {
            if (nextStallMs > 0) {
                delay(nextStallMs)
                nextStallMs = 0
            }
            if (emergencyRequested) {
                reason = requestedReason ?: REASON_EMERGENCY
                break
            }
            if (stopRequested) {
                reason = requestedReason ?: REASON_OPERATOR_STOP
                break
            }
            if (now() - lastAcceptedAt >= config.heartbeatTimeoutMs) {
                reason = REASON_WATCHDOG_TIMEOUT
                anomaly = "heartbeat: no accepted command for ${now() - lastAcceptedAt} ms"
                break
            }
            val snapshot = bridge.readVirtualStickSnapshot()
            if (snapshot == null) {
                reason = REASON_CONNECTION_LOST
                break
            }
            if (snapshot.enabled == false) {
                reason = REASON_PILOT_OVERRIDE
                anomaly = "enabled became false while streaming (RC switch / pilot)"
                break
            }
            if (movementConfig != null) {
                if (!snapshot.rcConnected) {
                    reason = DjiVirtualStickMovementAbort.RC_DISCONNECTED
                    anomaly = "RC link lost while airborne"
                    break
                }
                when (val verdict = DjiVirtualStickMovementGuard.evaluate(movementConfig, movementState?.invoke(), now())) {
                    is DjiVirtualStickMovementVerdict.Abort -> {
                        reason = verdict.reason
                        anomaly = "movement guard abort: ${verdict.reason}"
                        break
                    }
                    DjiVirtualStickMovementVerdict.Allow -> Unit
                }
            }

            val next = source.next(sequence)
            if (next == null) {
                reason = REASON_SOURCE_EXHAUSTED
                break
            }
            val clamped = DjiVirtualStickEnvelope.clamp(config, next)
            sequence++
            commandsSent++
            val clampedFlag = clamped != next
            val outcome = withTimeoutOrNull(config.commandTimeoutMs) {
                bridge.sendVirtualStickCommand(clamped)
            }
            if (outcome == null) {
                consecutiveFailures++
                lastErrorDescription = COMMAND_TIMEOUT
                onCommand?.invoke(
                    DjiStubVirtualStickCommandResult(
                        sequence = sequence,
                        accepted = false,
                        djiErrorDescription = COMMAND_TIMEOUT,
                        clamped = clampedFlag,
                        pitch = clamped.pitch,
                        roll = clamped.roll,
                        yaw = clamped.yaw,
                        verticalThrottle = clamped.verticalThrottle,
                    ),
                )
                if (now() - lastAcceptedAt >= config.heartbeatTimeoutMs) {
                    reason = REASON_WATCHDOG_TIMEOUT
                    anomaly = "command timeout; heartbeat since last accepted ${now() - lastAcceptedAt} ms"
                    break
                }
            } else if (outcome.accepted) {
                lastAcceptedAt = now()
                consecutiveFailures = 0
                acceptedCount++
                onCommand?.invoke(
                    outcome.copy(
                        sequence = sequence,
                        clamped = clampedFlag,
                        pitch = clamped.pitch,
                        roll = clamped.roll,
                        yaw = clamped.yaw,
                        verticalThrottle = clamped.verticalThrottle,
                    ),
                )
                delay(config.sendPeriodMs)
            } else {
                lastErrorCode = outcome.djiErrorCode
                lastErrorDescription = outcome.djiErrorDescription
                consecutiveFailures++
                onCommand?.invoke(
                    outcome.copy(
                        sequence = sequence,
                        clamped = clampedFlag,
                        pitch = clamped.pitch,
                        roll = clamped.roll,
                        yaw = clamped.yaw,
                        verticalThrottle = clamped.verticalThrottle,
                    ),
                )
                if (consecutiveFailures >= config.maxConsecutiveFailures) {
                    reason = REASON_DJI_REJECTION
                    anomaly = "rejected $consecutiveFailures consecutive commands"
                    break
                }
                delay(config.sendPeriodMs)
            }
        }

        val graceful = reason == REASON_OPERATOR_STOP ||
            reason == REASON_SOURCE_EXHAUSTED ||
            reason == REASON_PILOT_OVERRIDE
        setState(DjiVirtualStickSessionState.STOPPING)
        // Emergency/stop sequence: ZERO-VELOCITY hold, then disable (13C-C §3.8).
        // Pilot override and connection loss never send an additional command.
        val sendNeutral = streamed && reason != REASON_PILOT_OVERRIDE && reason != REASON_CONNECTION_LOST
        if (sendNeutral) {
            withTimeoutOrNull(config.commandTimeoutMs) {
                bridge.sendVirtualStickCommand(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND)
            }
        }
        val disable = bridge.setVirtualStickEnabled(false)
        val disableConfirmed = disable.stateAfter?.enabled == false
        val finalState = if (graceful) DjiVirtualStickSessionState.IDLE else DjiVirtualStickSessionState.EMERGENCY
        setState(finalState)
        return DjiVirtualStickStreamResult(
            reason = reason ?: REASON_OPERATOR_STOP,
            finalState = finalState,
            commandsSent = commandsSent,
            acceptedCount = acceptedCount,
            consecutiveFailures = consecutiveFailures,
            disableRequested = true,
            disableConfirmed = disableConfirmed,
            lastErrorCode = lastErrorCode,
            lastErrorDescription = lastErrorDescription,
            anomaly = anomaly,
        )
    }

    /** Graceful stop request (observed between sends). */
    fun requestStop(reason: String = REASON_OPERATOR_STOP) {
        stopRequested = true
        requestedReason = reason
    }

    /** Emergency stop request: ZERO hold + disable (observed between sends). */
    fun requestEmergency(reason: String = REASON_EMERGENCY) {
        emergencyRequested = true
        requestedReason = reason
    }

    /**
     * Test instrument (13C-C-P1 "Simulate heartbeat loss"): stalls the loop for
     * [stallMs] so no command is sent; the heartbeat watchdog then trips.
     */
    fun simulateHeartbeatLoss(stallMs: Long) {
        nextStallMs = stallMs
    }

    private fun reset() {
        stopRequested = false
        emergencyRequested = false
        requestedReason = null
        nextStallMs = 0L
    }

    private fun setState(newState: DjiVirtualStickSessionState) {
        state = newState
    }

    companion object {
        const val CONFIG_MISMATCH = "VS_CONFIG_MISMATCH"
        const val COMMAND_TIMEOUT = "VS_COMMAND_TIMEOUT"

        const val ERROR_NO_PRODUCT = "VS_STREAM_NO_PRODUCT"
        const val ERROR_NOT_ENABLED = "VS_STREAM_NOT_ENABLED"
        const val ERROR_BLOCKED_FLYING = "VS_STREAM_BLOCKED_FLYING"

        const val REASON_OPERATOR_STOP = "OPERATOR_STOP"
        const val REASON_SOURCE_EXHAUSTED = "SOURCE_EXHAUSTED"
        const val REASON_WATCHDOG_TIMEOUT = "WATCHDOG_TIMEOUT"
        const val REASON_DJI_REJECTION = "DJI_REJECTION"
        const val REASON_PILOT_OVERRIDE = "PILOT_OVERRIDE"
        const val REASON_CONNECTION_LOST = "CONNECTION_LOST"
        const val REASON_CONFIG_MISMATCH = "CONFIG_MISMATCH"
        const val REASON_CANCELLED = "CANCELLED"
        const val REASON_EMERGENCY = "EMERGENCY"
        const val REASON_ALREADY_RUNNING = "ALREADY_RUNNING"
    }
}

/** Session lifecycle state (13C-C §4.1). */
enum class DjiVirtualStickSessionState {
    IDLE,
    CONFIGURING,
    STREAMING,
    STOPPING,
    EMERGENCY,
}

/** Final result of a [DjiVirtualStickCommandSession.start] run. */
data class DjiVirtualStickStreamResult(
    val reason: String,
    val finalState: DjiVirtualStickSessionState,
    val commandsSent: Int = 0,
    val acceptedCount: Int = 0,
    val consecutiveFailures: Int = 0,
    val disableRequested: Boolean = false,
    val disableConfirmed: Boolean? = null,
    val lastErrorCode: Int? = null,
    val lastErrorDescription: String? = null,
    val anomaly: String? = null,
)

/** Produces the next command for a stream; null ends the stream gracefully. */
fun interface DjiVirtualStickCommandSource {
    suspend fun next(sequence: Int): DjiVirtualStickCommand?
}

/**
 * Default 13C-C source: emits ONLY [DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND]
 * (10 Hz heartbeat). No non-zero setpoint is sent until a later test authorizes it.
 */
object HeartbeatSource : DjiVirtualStickCommandSource {
    override suspend fun next(sequence: Int): DjiVirtualStickCommand =
        DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND
}

/**
 * Scripted source (13C-C-P1). Walks [ScriptSegment]s for their duration and ends
 * the stream ([SOURCE_EXHAUSTED]) when the script is complete. Only used in the
 * motors-off physical test, never by the default heartbeat stream.
 */
class ScriptedSource(segments: List<ScriptSegment>, now: () -> Long = System::currentTimeMillis) :
    DjiVirtualStickCommandSource {

    private val segments = segments.toList()
    private val clock = now
    private var startedAt = -1L
    private var segmentIndex = 0

    override suspend fun next(sequence: Int): DjiVirtualStickCommand? {
        if (segments.isEmpty()) return null
        if (startedAt < 0) startedAt = clock()
        while (segmentIndex < segments.size) {
            val segment = segments[segmentIndex]
            val elapsed = clock() - startedAt
            if (elapsed < segment.durationMs) {
                return segment.command
            }
            startedAt = clock()
            segmentIndex++
        }
        return null
    }
}