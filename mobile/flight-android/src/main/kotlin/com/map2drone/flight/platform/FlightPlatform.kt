package com.map2drone.flight.platform

import android.content.Context
import com.map2drone.dji.DjiStubVirtualStickCommandResult
import com.map2drone.dji.DjiVirtualStick
import com.map2drone.dji.DjiVirtualStickCommandConfig
import com.map2drone.dji.DjiVirtualStickScripts
import com.map2drone.dji.DjiVirtualStickStreamResult
import com.map2drone.dji.bridge.DjiStubCapabilityProbe
import com.map2drone.dji.bridge.DjiStubVirtualStickResult
import com.map2drone.dji.bridge.DjiStubVirtualStickState
import com.map2drone.flight.session.PlatformAdapters
import com.map2drone.m2d.aircraft.AircraftCapabilities
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.camera.CameraState
import com.map2drone.m2d.geometry.Coordinate
import com.map2drone.m2d.gimbal.GimbalSnapshot
import com.map2drone.m2d.rtk.RtkSnapshot
import com.map2drone.m2d.log.PlatformMetadata
import kotlinx.coroutines.flow.StateFlow

/** SDK bootstrap/initialization state for the DJI CONNECTION TEST screen. */
enum class SdkLoadState {
    NOT_STARTED,
    LOADING,
    READY,
    FAILED,
}

/** Typed, user-safe description of a DJI SDK load/initialization failure. */
data class SdkLoadError(
    val code: String,
    val message: String,
)

/** Live, SDK-agnostic snapshot for the DJI CONNECTION TEST screen. */
data class ConnectionTestUiState(
    val isSimulator: Boolean = false,
    val sdkLoadState: SdkLoadState = SdkLoadState.NOT_STARTED,
    val sdkLoadError: SdkLoadError? = null,
    val phaseLabel: String = "NOT_INITIALIZED",
    val phaseMessage: String? = null,
    val sdkRegistered: Boolean = false,
    val connectionLabel: String = "DISCONNECTED",
    val rcConnected: Boolean = false,
    val productName: String? = null,
    val productModel: String? = null,
    val firmwareVersion: String? = null,
    val sdkGeneration: String? = null,
    val satelliteCount: Int? = null,
    val aircraftPitchDeg: Double? = null,
    val aircraftRollDeg: Double? = null,
    val homePoint: Coordinate? = null,
    val telemetry: TelemetrySnapshot? = null,
    val cameraDetected: Boolean = false,
    val cameraState: CameraState? = null,
    val gimbal: GimbalSnapshot? = null,
    val rtk: RtkSnapshot? = null,
    val capabilities: AircraftCapabilities? = null,
    val lastError: String? = null,
    val logSavedPath: String? = null,
    /** Fase 13C-A read-only flight-control capability probe results. */
    val capabilityProbe: List<DjiStubCapabilityProbe> = emptyList(),
    /** Fase 13C-B virtual-stick state + last operation outcome. */
    val virtualStick: VirtualStickUiState = VirtualStickUiState(),
    /** Fase 13C-C virtual-stick command stream state + last result. */
    val virtualStickCommand: VirtualStickCommandUiState = VirtualStickCommandUiState(),
)

/**
 * Fase 13C-B — virtual-stick live state plus the normalized outcome of the last
 * action (CHECK / ENABLE / DISABLE). Mirrors [DjiStubVirtualStickResult] so the
 * UI and recorder never touch DJI classes.
 */
data class VirtualStickUiState(
    val available: Boolean? = null,
    val enabled: Boolean? = null,
    val advancedEnabled: Boolean? = null,
    val rollPitchMode: String? = null,
    val yawMode: String? = null,
    val verticalMode: String? = null,
    val coordinateSystem: String? = null,
    val lastAction: String? = null,
    val lastOutcome: String? = null,
    val lastErrorCode: Int? = null,
    val lastErrorDescription: String? = null,
    val anomaly: String? = null,
    val rollbackPerformed: Boolean = false,
    /** Precondition snapshot taken before the operation (null = disconnected). */
    val before: DjiStubVirtualStickState? = null,
    /** Precondition snapshot taken after the operation (null = disconnected). */
    val after: DjiStubVirtualStickState? = null,
)

/**
 * Fase 13C-C — live virtual-stick command stream state plus the normalized
 * outcome of the last run. Mirrors [DjiStubVirtualStickCommandResult] and
 * [DjiVirtualStickStreamResult] so the UI and recorder never touch DJI classes.
 */
data class VirtualStickCommandUiState(
    /** Session state name: IDLE / CONFIGURING / STREAMING / STOPPING / EMERGENCY. */
    val status: String = "IDLE",
    /** Stream end reason (OPERATOR_STOP / WATCHDOG_TIMEOUT / PILOT_OVERRIDE / …). */
    val lastReason: String? = null,
    /** Last command outcome: SUCCESS / REJECTED / TIMEOUT. */
    val lastOutcome: String? = null,
    val sequence: Int = 0,
    val commandsSent: Int = 0,
    val acceptedCount: Int = 0,
    val lastAccepted: Boolean? = null,
    val lastClamped: Boolean = false,
    val lastErrorCode: Int? = null,
    val lastErrorDescription: String? = null,
    val disableConfirmed: Boolean? = null,
    val anomaly: String? = null,
    /** Configured modes label, e.g. `VELOCITY/ANGULAR_VELOCITY/VELOCITY/GROUND`. */
    val modes: String? = null,
    /** Normalized (post-clamp) values of the last sent command. */
    val lastPitch: Float? = null,
    val lastRoll: Float? = null,
    val lastYaw: Float? = null,
    val lastVerticalThrottle: Float? = null,
)

/**
 * Fase 13C-C — pure normalization of a per-command result into the UI state.
 * Testable on the JVM without DJI.
 */
internal fun mapVirtualStickCommandResult(
    current: VirtualStickCommandUiState,
    cmd: DjiStubVirtualStickCommandResult,
): VirtualStickCommandUiState = current.copy(
    sequence = cmd.sequence,
    lastAccepted = cmd.accepted,
    lastClamped = cmd.clamped,
    lastErrorCode = cmd.djiErrorCode,
    lastErrorDescription = cmd.djiErrorDescription,
    lastPitch = cmd.pitch,
    lastRoll = cmd.roll,
    lastYaw = cmd.yaw,
    lastVerticalThrottle = cmd.verticalThrottle,
    lastOutcome = when {
        cmd.accepted -> "SUCCESS"
        cmd.djiErrorDescription == "VS_COMMAND_TIMEOUT" -> "TIMEOUT"
        else -> "REJECTED"
    },
)

/**
 * Fase 13C-C — pure normalization of the stream end result. Testable on the JVM.
 */
internal fun mapVirtualStickStreamResult(
    current: VirtualStickCommandUiState,
    result: DjiVirtualStickStreamResult,
    config: DjiVirtualStickCommandConfig,
): VirtualStickCommandUiState = current.copy(
    status = result.finalState.name,
    lastReason = result.reason,
    commandsSent = result.commandsSent,
    acceptedCount = result.acceptedCount,
    lastErrorCode = result.lastErrorCode,
    lastErrorDescription = result.lastErrorDescription,
    disableConfirmed = result.disableConfirmed,
    anomaly = result.anomaly,
    modes = modesLabel(config),
)

internal fun modesLabel(config: DjiVirtualStickCommandConfig): String =
    "${config.modes.rollPitch.name}/${config.modes.yaw.name}/" +
        "${config.modes.vertical.name}/${config.modes.coordinateSystem.name}"

/**
 * Build-time selected aircraft platform (the built-in simulator or a real DJI
 * SDK). The simulator exposes no DJI adapters ([adapters] is null) and allows
 * mission execution; a DJI flavor (Fase 13B scope) exposes read-only adapters
 * and blocks real mission execution via [allowsMissionExecution].
 *
 * The per-flavor [PlatformProvider] picks the concrete implementation without
 * main source set ever referencing a DJI class.
 */
interface FlightPlatform {
    /** Read-only adapters for a [FlightSession], or null to use the built-in simulator. */
    val adapters: PlatformAdapters?

    /** Whether real mission execution (START) is allowed on this build. */
    val allowsMissionExecution: Boolean

    /** Live connection-test data for the DJI CONNECTION TEST screen. */
    val connectionTest: StateFlow<ConnectionTestUiState>

    /** Aircraft platform metadata for the ``.m2dlog`` (null = simulator). */
    val platformMetadata: PlatformMetadata? get() = null

    fun initialize(context: Context)
    fun connect(): Result<Unit>
    fun disconnect()

    /** Requests a fresh home-point read; no-op on platforms without home point support. */
    fun refreshHomePoint(): Result<Unit> = Result.success(Unit)

    /**
     * Runs the read-only flight-control capability probe (Fase 13C-A) and
     * publishes the results into [connectionTest]. Never moves the aircraft.
     */
    fun probeCapabilities(): Result<Unit> = Result.success(Unit)

    /** Fase 13C-B — read-only check of virtual-stick availability (no command). */
    fun checkVirtualStick(): Result<Unit> = Result.success(Unit)

    /** Fase 13C-B — enable virtual stick (flight-safety guarded). */
    fun enableVirtualStick(): Result<Unit> = Result.success(Unit)

    /** Fase 13C-B — disable virtual stick (always reachable while connected). */
    fun disableVirtualStick(): Result<Unit> = Result.success(Unit)

    /**
     * Fase 13C-C — starts the ZERO-VELOCITY command stream (motors off, no
     * movement). Default no-op on platforms without a DJI flight controller.
     */
    fun startVirtualStickCommandTest(): Result<Unit> = Result.success(Unit)

    /**
     * Fase 13C-C-P1 — starts the fixed [DjiVirtualStickScripts.P1_MOTORS_OFF]
     * script (one axis at a time, ZERO between axes, motors off). Default no-op.
     */
    fun startVirtualStickScript(): Result<Unit> = Result.success(Unit)

    /** Fase 13C-C — requests a graceful stop of the command stream. */
    fun stopVirtualStickCommandTest(): Result<Unit> = Result.success(Unit)

    /** Fase 13C-C — simulates heartbeat loss so the watchdog can be validated. */
    fun simulateHeartbeatLoss(): Result<Unit> = Result.success(Unit)

    /** Fase 13C-C — emergency: ZERO hold + Disable VS (always reachable). */
    fun emergencyVirtualStick(): Result<Unit> = Result.success(Unit)

    fun dispose()
}

/** Per-flavor platform factory hook. Each flavor source set provides `PlatformProviderImpl`. */
interface PlatformProvider {
    fun create(context: Context): FlightPlatform
}

/**
 * Builds a user-safe [SdkLoadError] from a DJI bootstrap exception. The full
 * stack trace stays in debug logging only, never in UI state, so no secrets,
 * API keys or internal stack frames leak to the screen.
 */
fun sanitizeSdkLoadError(error: Throwable): SdkLoadError {
    val type = error::class.simpleName ?: "UnknownError"
    return SdkLoadError(
        code = "DJI_SDK_LOAD_FAILED",
        message = "The DJI SDK could not be loaded ($type). " +
            "The app keeps running; see the debug log for details.",
    )
}

/**
 * Fase 13C-B — pure normalization of a [DjiStubVirtualStickResult] into the UI
 * state, including the exact DJI error code/description and the internal
 * anomaly (blocked / unconfirmed / rollback). Testable on the JVM without DJI.
 */
internal fun mapVirtualStickResult(
    result: DjiStubVirtualStickResult,
    action: String,
): VirtualStickUiState {
    val after = result.stateAfter
    val outcome = when {
        result.djiErrorDescription == DjiVirtualStick.ERROR_BLOCKED_FLYING -> "BLOCKED"
        result.anomaly != null -> "UNCONFIRMED"
        result.djiErrorCode != null || result.djiErrorDescription != null -> "ERROR"
        else -> "SUCCESS"
    }
    return VirtualStickUiState(
        available = after?.available,
        enabled = after?.enabled,
        advancedEnabled = after?.advancedEnabled,
        rollPitchMode = after?.rollPitchControlMode,
        yawMode = after?.yawControlMode,
        verticalMode = after?.verticalControlMode,
        coordinateSystem = after?.coordinateSystem,
        lastAction = action,
        lastOutcome = outcome,
        lastErrorCode = result.djiErrorCode,
        lastErrorDescription = result.djiErrorDescription,
        anomaly = result.anomaly,
        rollbackPerformed = result.rollbackPerformed,
        before = result.stateBefore,
        after = result.stateAfter,
    )
}