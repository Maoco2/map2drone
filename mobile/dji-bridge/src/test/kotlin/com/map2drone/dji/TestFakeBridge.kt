package com.map2drone.dji

import android.content.Context
import com.map2drone.dji.bridge.DjiSdkBridge
import com.map2drone.dji.bridge.DjiStubCameraState
import com.map2drone.dji.bridge.DjiStubCapabilityProbe
import com.map2drone.dji.bridge.DjiStubConnectionState
import com.map2drone.dji.bridge.DjiStubError
import com.map2drone.dji.bridge.DjiStubGimbalState
import com.map2drone.dji.bridge.DjiStubGpsStatus
import com.map2drone.dji.bridge.DjiStubProductInfo
import com.map2drone.dji.bridge.DjiStubProductType
import com.map2drone.dji.bridge.DjiStubRtkState
import com.map2drone.dji.bridge.DjiStubRtkStatus
import com.map2drone.dji.bridge.DjiStubSdkState
import com.map2drone.dji.bridge.DjiStubTelemetry
import com.map2drone.dji.bridge.DjiStubVirtualStickResult
import com.map2drone.dji.bridge.DjiStubVirtualStickState
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Flow-driven test double for [DjiSdkBridge]. Emit into the public
 * `*Flow` StateFlows to simulate SDK events deterministically on the JVM.
 */
class TestFakeBridge(
    override val generation: DjiSdkGeneration = DjiSdkGeneration.V5,
    initialLifecycle: DjiStubSdkState = DjiStubSdkState.NOT_INITIALIZED,
    initialConnection: DjiStubConnectionState = DjiStubConnectionState.DISCONNECTED,
    initialProduct: DjiStubProductType = DjiStubProductType.UNKNOWN,
    initialProductInfo: DjiStubProductInfo? = null,
    initialTelemetry: DjiStubTelemetry? = null,
    initialCamera: DjiStubCameraState? = null,
    initialGimbal: DjiStubGimbalState? = null,
    initialRtk: DjiStubRtkState? = null,
    initialError: DjiStubError = DjiStubError.NONE,
    var initializeResult: Result<Unit> = Result.success(Unit),
    var connectResult: Result<Unit> = Result.success(Unit),
    var probeResult: List<DjiStubCapabilityProbe> = emptyList(),
) : DjiSdkBridge {

    val lifecycleFlow = MutableStateFlow(initialLifecycle)
    val connectionFlow = MutableStateFlow(initialConnection)
    val productFlow = MutableStateFlow(initialProduct)
    val productInfoFlow = MutableStateFlow(initialProductInfo)
    val telemetryFlow = MutableStateFlow(initialTelemetry)
    val cameraFlow = MutableStateFlow(initialCamera)
    val gimbalFlow = MutableStateFlow(initialGimbal)
    val rtkFlow = MutableStateFlow(initialRtk)
    val errorFlow = MutableStateFlow(initialError)

    var initialized = false
    var connected = false
    var disposed = false

    override val lifecycle: Flow<DjiStubSdkState> = lifecycleFlow
    override val connection: Flow<DjiStubConnectionState> = connectionFlow
    override val product: Flow<DjiStubProductType> = productFlow
    override val productInfo: Flow<DjiStubProductInfo?> = productInfoFlow
    override val telemetry: Flow<DjiStubTelemetry?> = telemetryFlow
    override val cameraState: Flow<DjiStubCameraState?> = cameraFlow
    override val gimbalState: Flow<DjiStubGimbalState?> = gimbalFlow
    override val rtkState: Flow<DjiStubRtkState?> = rtkFlow
    override val lastError: Flow<DjiStubError> = errorFlow

    override suspend fun initialize(context: Context): Result<Unit> {
        initialized = true
        return initializeResult
    }

    override suspend fun connect(): Result<Unit> {
        if (connectResult.isSuccess) connected = true
        return connectResult
    }

    override suspend fun disconnect() {
        connected = false
    }

    override suspend fun probeFlightControlCapabilities(): List<DjiStubCapabilityProbe> = probeResult

    override fun dispose() {
        disposed = true
    }

    // Fase 13C-B virtual-stick precondition state (default: connected, on the
    // ground, GPS fixed, virtual stick available but disabled).
    var virtualStickRcConnected = true
    var virtualStickFlightMode: String? = "P-GPS"
    var virtualStickArmed = false
    var virtualStickFlying = false
    var virtualStickGpsStatus = DjiStubGpsStatus.FIXED
    var virtualStickSatellites: Int? = 12
    var virtualStickHomeSet = true
    var virtualStickAvailable = false
    var virtualStickEnabled = false
    var virtualStickAdvancedEnabled = false
    var virtualStickRollPitchMode: String? = "VELOCITY"
    var virtualStickYawMode: String? = "ANGULAR_VELOCITY"
    var virtualStickVerticalMode: String? = "VELOCITY"
    var virtualStickCoordinateSystem: String? = "GROUND"

    /** Low-level `setVirtualStickModeEnabled` calls observed by the orchestrator. */
    val vsSetCalls = mutableListOf<Boolean>()

    /** Controllable low-level result; default flips the enabled flag like the DJI API. */
    var vsLowLevelResult: (enabled: Boolean) -> DjiStubVirtualStickResult = { enabled ->
        virtualStickEnabled = enabled
        DjiStubVirtualStickResult(stateAfter = vsSnapshot())
    }

    fun vsSnapshot(): DjiStubVirtualStickState = DjiStubVirtualStickState(
        rcConnected = virtualStickRcConnected,
        flightMode = virtualStickFlightMode,
        isArmed = virtualStickArmed,
        isFlying = virtualStickFlying,
        gpsStatus = virtualStickGpsStatus,
        satelliteCount = virtualStickSatellites,
        homePointSet = virtualStickHomeSet,
        available = virtualStickAvailable,
        enabled = virtualStickEnabled,
        advancedEnabled = virtualStickAdvancedEnabled,
        rollPitchControlMode = virtualStickRollPitchMode,
        yawControlMode = virtualStickYawMode,
        verticalControlMode = virtualStickVerticalMode,
        coordinateSystem = virtualStickCoordinateSystem,
    )

    override suspend fun readVirtualStickSnapshot(): DjiStubVirtualStickState? =
        if (connected) vsSnapshot() else null

    override suspend fun setVirtualStickModeEnabled(enabled: Boolean): DjiStubVirtualStickResult {
        vsSetCalls += enabled
        return vsLowLevelResult(enabled)
    }

    // Fase 13C-C virtual-stick command stream seams.

    /** `configureVirtualStick` calls observed by the session. */
    val vsConfigureCalls = mutableListOf<DjiVirtualStickCommandConfig>()

    /** Controllable configure result; default applies modes and returns success. */
    var vsConfigureResult: (config: DjiVirtualStickCommandConfig) -> DjiStubVirtualStickResult = { config ->
        virtualStickRollPitchMode = config.modes.rollPitch.name
        virtualStickYawMode = config.modes.yaw.name
        virtualStickVerticalMode = config.modes.vertical.name
        virtualStickCoordinateSystem = config.modes.coordinateSystem.name
        DjiStubVirtualStickResult(stateBefore = vsSnapshot(), stateAfter = vsSnapshot())
    }

    /** `sendVirtualStickCommand` calls observed by the session (post-clamp). */
    val vsCommandCalls = mutableListOf<DjiVirtualStickCommand>()

    /**
     * Controllable per-command behavior. Default accepts every command.
     * Set [vsCommandStall] to true to make the send suspend forever (timeout).
     */
    var vsCommandStall = false

    var vsCommandResult: (cmd: DjiVirtualStickCommand) -> DjiStubVirtualStickCommandResult = {
        DjiStubVirtualStickCommandResult(accepted = true)
    }

    override suspend fun configureVirtualStick(config: DjiVirtualStickCommandConfig): DjiStubVirtualStickResult {
        vsConfigureCalls += config
        return vsConfigureResult(config)
    }

    override suspend fun sendVirtualStickCommand(cmd: DjiVirtualStickCommand): DjiStubVirtualStickCommandResult {
        vsCommandCalls += cmd
        if (vsCommandStall) awaitCancellation()
        return vsCommandResult(cmd)
    }

    /** Convenience: a populated telemetry sample. */
    fun telemetrySample(
        gps: DjiStubGpsStatus = DjiStubGpsStatus.FIXED,
    ): DjiStubTelemetry = DjiStubTelemetry(
        latitude = 41.39,
        longitude = 2.16,
        altitudeMslMeters = 100.0,
        headingDeg = 45.0,
        groundSpeedMps = 5.0,
        batteryPercent = 88.0,
        gps = gps,
        isArmed = true,
        mode = "AUTO",
    )

    /** Convenience: a fixed RTK sample. */
    fun rtkSample(status: DjiStubRtkStatus = DjiStubRtkStatus.RTK_FIXED): DjiStubRtkState =
        DjiStubRtkState(status, satellites = 18, accuracyCm = 1.2)
}