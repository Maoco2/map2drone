package com.map2drone.flight.platform

import android.content.Context
import android.util.Log
import com.map2drone.dji.AircraftError
import com.map2drone.dji.DjiAdapter
import com.map2drone.dji.DjiCameraAdapter
import com.map2drone.dji.DjiGimbalAdapter
import com.map2drone.dji.DjiSdkPhase
import com.map2drone.dji.DjiSdkRuntime
import com.map2drone.dji.DjiVirtualStick
import com.map2drone.dji.DjiVirtualStickCommandConfig
import com.map2drone.dji.DjiVirtualStickCommandSession
import com.map2drone.dji.DjiVirtualStickCommandSource
import com.map2drone.dji.DjiVirtualStickScripts
import com.map2drone.dji.DjiVirtualStickStreamResult
import com.map2drone.dji.HeartbeatSource
import com.map2drone.dji.ScriptedSource
import com.map2drone.dji.v4.DjiV4SdkBridge
import com.map2drone.dji.bridge.DjiStubVirtualStickResult
import com.map2drone.flight.session.PlatformAdapters
import com.map2drone.m2d.aircraft.AircraftCapabilities
import com.map2drone.m2d.geometry.Coordinate
import com.map2drone.m2d.log.PlatformMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * MSDK V4 platform (DJI Air 2S). Fase 13B scope: lifecycle, connection, product
 * detection, telemetry, camera/gimbal/RTK readouts. Flight control is NOT
 * implemented, so [allowsMissionExecution] is false and the FlightController
 * rejects every real command (preflight reports REAL_MISSION_EXECUTION_NOT_ENABLED).
 */
class DjiV4Platform(
    private val bridge: DjiV4SdkBridge,
) : FlightPlatform {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val runtime = DjiSdkRuntime(bridge, scope)

    override val adapters: PlatformAdapters = PlatformAdapters(
        aircraft = DjiAdapter(runtime),
        camera = DjiCameraAdapter(runtime),
        gimbal = DjiGimbalAdapter(runtime),
    )

    override val allowsMissionExecution: Boolean = false

    override val platformMetadata: PlatformMetadata
        get() {
            val info = runtime.productInfo.value
            return PlatformMetadata(
                generation = info?.generation?.name ?: runtime.generation.name,
                model = info?.model,
                firmwareVersion = info?.firmwareVersion,
            )
        }

    private val _connectionTest = MutableStateFlow(ConnectionTestUiState())
    override val connectionTest: StateFlow<ConnectionTestUiState> = _connectionTest.asStateFlow()

    /**
     * Fase 13C-C — command-stream controller over the bridge. Default source is
     * [HeartbeatSource] (ZERO-VELOCITY only); the P1 script is never used by the
     * UI until a later phase authorizes non-zero setpoints.
     */
    private val vsCommandConfig = DjiVirtualStickCommandConfig()
    private val vsCommandSession = DjiVirtualStickCommandSession(bridge, vsCommandConfig)
    private val _vsCommand = MutableStateFlow(VirtualStickCommandUiState())
    private val vsCommandState: StateFlow<VirtualStickCommandUiState> = _vsCommand.asStateFlow()

    private val collectJob = scope.launch {
        launch {
            runtime.lifecycle.collect { lc ->
                _connectionTest.update {
                    it.copy(
                        phaseLabel = lc.phase.name,
                        phaseMessage = lc.message,
                        sdkRegistered = lc.phase == DjiSdkPhase.READY,
                        sdkLoadState = when (lc.phase) {
                            DjiSdkPhase.READY -> SdkLoadState.READY
                            DjiSdkPhase.ERROR -> SdkLoadState.FAILED
                            else -> if (it.sdkLoadState == SdkLoadState.NOT_STARTED) {
                                SdkLoadState.LOADING
                            } else {
                                it.sdkLoadState
                            }
                        },
                        sdkLoadError = when {
                            lc.phase == DjiSdkPhase.ERROR && it.sdkLoadError == null ->
                                SdkLoadError("DJI_SDK_INIT_FAILED", lc.message ?: "DJI SDK initialization failed")
                            else -> it.sdkLoadError
                        },
                    )
                }
            }
        }
        launch {
            runtime.connection.collect { c -> _connectionTest.update { it.copy(connectionLabel = c.name) } }
        }
        launch {
            runtime.product.collect { p ->
                _connectionTest.update {
                    it.copy(
                        productName = p?.displayName,
                        productModel = p?.name,
                        capabilities = p?.capabilities(),
                    )
                }
            }
        }
        launch {
            runtime.productInfo.collect { i ->
                _connectionTest.update {
                    it.copy(
                        firmwareVersion = i?.firmwareVersion,
                        sdkGeneration = i?.generation?.name,
                    )
                }
            }
        }
        launch {
            runtime.telemetry.collect { t -> _connectionTest.update { it.copy(telemetry = t) } }
        }
        launch {
            bridge.telemetry.collect { t ->
                _connectionTest.update {
                    it.copy(
                        satelliteCount = t?.satelliteCount,
                        aircraftPitchDeg = t?.aircraftPitchDeg,
                        aircraftRollDeg = t?.aircraftRollDeg,
                    )
                }
            }
        }
        launch {
            bridge.rcConnected.collect { rc -> _connectionTest.update { it.copy(rcConnected = rc) } }
        }
        launch {
            bridge.homePoint.collect { hp ->
                _connectionTest.update {
                    it.copy(homePoint = hp?.let { Coordinate(it.latitude, it.longitude) })
                }
            }
        }
        launch {
            bridge.cameraState.collect { c -> _connectionTest.update { it.copy(cameraDetected = c != null) } }
        }
        launch {
            runtime.cameraState.collect { c -> _connectionTest.update { it.copy(cameraState = c) } }
        }
        launch {
            runtime.gimbalState.collect { g -> _connectionTest.update { it.copy(gimbal = g) } }
        }
        launch {
            runtime.rtkState.collect { r -> _connectionTest.update { it.copy(rtk = r) } }
        }
        launch {
            runtime.lastError.collect { e ->
                _connectionTest.update { it.copy(lastError = e?.let { it.message ?: it.code }) }
            }
        }
        launch {
            vsCommandState.collect { vs ->
                _connectionTest.update { it.copy(virtualStickCommand = vs) }
            }
        }
    }

    override fun initialize(context: Context) {
        _connectionTest.update { it.copy(sdkLoadState = SdkLoadState.LOADING) }
        scope.launch { runtime.initialize(context) }
    }

    override fun connect(): Result<Unit> {
        if (runtime.lifecycle.value.phase != DjiSdkPhase.READY) {
            return Result.failure(runtime.lastError.value ?: AircraftError.SDK_UNAVAILABLE)
        }
        scope.launch { runtime.connect() }
        return Result.success(Unit)
    }

    override fun disconnect() {
        scope.launch { runtime.disconnect() }
    }

    override fun refreshHomePoint(): Result<Unit> {
        if (runtime.lifecycle.value.phase != DjiSdkPhase.READY) {
            return Result.failure(AircraftError.SDK_UNAVAILABLE)
        }
        scope.launch { bridge.refreshHomePoint() }
        return Result.success(Unit)
    }

    /** Fase 13C-A — read-only capability probe; publishes results to the UI state. */
    override fun probeCapabilities(): Result<Unit> {
        if (runtime.lifecycle.value.phase != DjiSdkPhase.READY) {
            return Result.failure(AircraftError.SDK_UNAVAILABLE)
        }
        scope.launch {
            val results = bridge.probeFlightControlCapabilities()
            _connectionTest.update { it.copy(capabilityProbe = results) }
        }
        return Result.success(Unit)
    }

    /** Fase 13C-B — read-only virtual-stick availability check. */
    override fun checkVirtualStick(): Result<Unit> =
        runVirtualStick("CHECK") { bridge.checkVirtualStick() }

    /** Fase 13C-B — enable virtual stick (flight-safety guarded by the bridge). */
    override fun enableVirtualStick(): Result<Unit> =
        runVirtualStick("ENABLE") { bridge.setVirtualStickEnabled(true) }

    /** Fase 13C-B — disable virtual stick; always reachable while the SDK is ready. */
    override fun disableVirtualStick(): Result<Unit> =
        runVirtualStick("DISABLE") { bridge.setVirtualStickEnabled(false) }

    /**
     * Fase 13C-C — starts the ZERO-VELOCITY command stream (motors off, no
     * movement). Requires the SDK ready + VS already enabled (13C-B). The
     * session enforces the velocity-only config, watchdog and pilot priority.
     */
    override fun startVirtualStickCommandTest(): Result<Unit> =
        startCommandStream(HeartbeatSource)

    /**
     * Fase 13C-C-P1 — starts the fixed `P1_MOTORS_OFF` script (one axis at a
     * time, ZERO between axes, motors off). Requires VS enabled.
     */
    override fun startVirtualStickScript(): Result<Unit> =
        startCommandStream(ScriptedSource(DjiVirtualStickScripts.P1_MOTORS_OFF))

    /** Fase 13C-C — graceful stop of the command stream. */
    override fun stopVirtualStickCommandTest(): Result<Unit> {
        vsCommandSession.requestStop()
        return Result.success(Unit)
    }

    /** Fase 13C-C — simulates heartbeat loss so the watchdog can be validated. */
    override fun simulateHeartbeatLoss(): Result<Unit> {
        vsCommandSession.simulateHeartbeatLoss(DEFAULT_HEARTBEAT_STALL_MS)
        return Result.success(Unit)
    }

    /** Fase 13C-C — emergency: ZERO hold + Disable VS (always reachable). */
    override fun emergencyVirtualStick(): Result<Unit> {
        vsCommandSession.requestEmergency()
        return Result.success(Unit)
    }

    /**
     * Runs the command stream for [source] and publishes every command result
     * plus the stream end result. When the session performs its shutdown disable,
     * the outcome is reflected into the 13C-B state so the recorder emits the
     * explicit DISABLE event (0x2018) with the post-check snapshot.
     */
    private fun startCommandStream(source: DjiVirtualStickCommandSource): Result<Unit> {
        if (runtime.lifecycle.value.phase != DjiSdkPhase.READY) {
            return Result.failure(AircraftError.SDK_UNAVAILABLE)
        }
        _vsCommand.value = VirtualStickCommandUiState(status = "CONFIGURING", modes = modesLabel(vsCommandConfig))
        scope.launch {
            val result = vsCommandSession.start(
                source = source,
                onCommand = { cmd -> _vsCommand.update { mapVirtualStickCommandResult(it, cmd) } },
            )
            _vsCommand.update { mapVirtualStickStreamResult(it, result, vsCommandConfig) }
            reflectSessionDisable(result)
        }
        return Result.success(Unit)
    }

    /** Publishes the session's shutdown disable into the 13C-B virtual-stick state. */
    private suspend fun reflectSessionDisable(result: DjiVirtualStickStreamResult) {
        if (!result.disableRequested) return
        val snapshot = bridge.readVirtualStickSnapshot()
        val disable = DjiStubVirtualStickResult(
            djiErrorDescription = when (result.disableConfirmed) {
                true -> null
                false -> DjiVirtualStick.ERROR_DISABLE_UNCONFIRMED
                null -> DjiVirtualStick.ERROR_DISCONNECTED
            },
            stateAfter = snapshot,
            anomaly = if (result.disableConfirmed != true) result.reason else null,
        )
        _connectionTest.update { it.copy(virtualStick = mapVirtualStickResult(disable, "DISABLE")) }
    }

    /**
     * Runs a virtual-stick operation on the bridge and publishes the normalized
     * outcome into [connectionTest]. `REAL_MISSION_EXECUTION_NOT_ENABLED` stays
     * active: the bridge never sends movement data (no
     * `sendVirtualStickFlightControlData` reachable).
     */
    private inline fun runVirtualStick(
        action: String,
        crossinline run: suspend () -> DjiStubVirtualStickResult,
    ): Result<Unit> {
        if (runtime.lifecycle.value.phase != DjiSdkPhase.READY) {
            return Result.failure(AircraftError.SDK_UNAVAILABLE)
        }
        scope.launch {
            val r = run()
            _connectionTest.update { it.copy(virtualStick = mapVirtualStickResult(r, action)) }
        }
        return Result.success(Unit)
    }

    override fun dispose() {
        collectJob.cancel()
        runtime.dispose()
    }

    companion object {
        /** Stall duration used by the "Simulate heartbeat loss" button (13C-C-P1). */
        const val DEFAULT_HEARTBEAT_STALL_MS = 5_000L
    }
}

/** Per-flavor provider hook consumed by MainActivity. */
object PlatformProviderImpl : PlatformProvider {
    override fun create(context: Context): FlightPlatform =
        try {
            DjiV4Platform(DjiV4SdkBridge())
        } catch (t: Throwable) {
            // DJI bootstrap failure (e.g. the SDK classloader was not installed
            // before the first dji.sdk.* reference). Never crash the app: expose
            // a typed FAILED state on the diagnostic screen and keep the full
            // stack trace in the debug log only.
            Log.e(TAG, "DJI SDK bootstrap failed", t)
            FailedPlatform(t)
        }

    private const val TAG = "DjiV4PlatformProvider"
}

/**
 * Fallback platform when DJI bootstrap throws before the bridge exists. It
 * reports a typed, sanitized [SdkLoadError] and refuses every operation.
 */
private class FailedPlatform(error: Throwable) : FlightPlatform {
    override val adapters: PlatformAdapters? = null
    override val allowsMissionExecution: Boolean = false

    private val _connectionTest = MutableStateFlow(
        ConnectionTestUiState(
            phaseLabel = "ERROR",
            phaseMessage = "DJI SDK load failed",
            sdkLoadState = SdkLoadState.FAILED,
            sdkLoadError = sanitizeSdkLoadError(error),
        ),
    )
    override val connectionTest: StateFlow<ConnectionTestUiState> = _connectionTest.asStateFlow()

    override fun initialize(context: Context) = Unit
    override fun connect(): Result<Unit> = Result.failure(IllegalStateException("DJI SDK not available"))
    override fun disconnect() = Unit
    override fun dispose() = Unit
}