package com.map2drone.dji.v4

import android.content.Context
import com.map2drone.dji.AircraftError
import com.map2drone.dji.DjiCapabilityProbe
import com.map2drone.dji.DjiProbeInput
import com.map2drone.dji.DjiSdkGeneration
import com.map2drone.dji.DjiStubVirtualStickCommandResult
import com.map2drone.dji.DjiVirtualStickCommand
import com.map2drone.dji.DjiVirtualStickCommandConfig
import com.map2drone.dji.DjiVirtualStickCoordinateSystem
import com.map2drone.dji.DjiVirtualStickRollPitchMode
import com.map2drone.dji.DjiVirtualStickVerticalMode
import com.map2drone.dji.DjiVirtualStickYawMode
import com.map2drone.dji.bridge.DjiSdkBridge
import com.map2drone.dji.bridge.DjiStubCameraState
import com.map2drone.dji.bridge.DjiStubCapability
import com.map2drone.dji.bridge.DjiStubCapabilityProbe
import com.map2drone.dji.bridge.DjiStubConnectionState
import com.map2drone.dji.bridge.DjiStubError
import com.map2drone.dji.bridge.DjiStubGimbalState
import com.map2drone.dji.bridge.DjiStubGpsStatus
import com.map2drone.dji.bridge.DjiStubHomePoint
import com.map2drone.dji.bridge.DjiStubProductInfo
import com.map2drone.dji.bridge.DjiStubProductType
import com.map2drone.dji.bridge.DjiStubRtkState
import com.map2drone.dji.bridge.DjiStubSdkState
import com.map2drone.dji.bridge.DjiStubTelemetry
import com.map2drone.dji.bridge.DjiStubVirtualStickResult
import com.map2drone.dji.bridge.DjiStubVirtualStickState
import dji.common.camera.SystemState
import dji.common.error.DJIError
import dji.common.error.DJISDKError
import dji.common.flightcontroller.FlightControllerState
import dji.common.flightcontroller.GPSSignalLevel
import dji.common.flightcontroller.virtualstick.FlightControlData
import dji.common.flightcontroller.virtualstick.FlightCoordinateSystem
import dji.common.flightcontroller.virtualstick.RollPitchControlMode
import dji.common.flightcontroller.virtualstick.VerticalControlMode
import dji.common.flightcontroller.virtualstick.YawControlMode
import dji.common.model.LocationCoordinate2D
import dji.common.product.Model
import dji.common.util.CommonCallbacks
import dji.sdk.base.BaseComponent
import dji.sdk.base.BaseProduct
import dji.sdk.flightcontroller.FlightController
import dji.sdk.mission.MissionControl
import dji.sdk.products.Aircraft
import dji.sdk.sdkmanager.DJISDKInitEvent
import dji.sdk.sdkmanager.DJISDKManager
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.math.sqrt
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Fase 13B — MSDK V4 bridge for the DJI Air 2S.
 *
 * Implements [DjiSdkBridge] against the real `dji.sdk.*` V4 classes. The SDK is
 * registered through [DJISDKManager.registerApp]; product connection is
 * event-driven through the manager callback; telemetry, battery, camera and
 * gimbal states are pushed by component callbacks. Every inbound value is
 * translated into the SDK-agnostic `DjiStub*` types at this boundary so the
 * domain never sees a DJI class.
 *
* Read-only by design (Fase 13B scope): no flight/camera/gimbal commands are
 * issued. The Air 2S has no RTK receiver, so [rtkState] always emits null.
 * Fase 13C-C adds `sendVirtualStickFlightControlData` behind [DjiSdkBridge]
 * primitives; the session guarantees only ZERO-VELOCITY commands are emitted in
 * this phase (motors off, no movement).
 */
class DjiV4SdkBridge : DjiSdkBridge {

    override val generation: DjiSdkGeneration = DjiSdkGeneration.V4

    override val lifecycle = MutableStateFlow(DjiStubSdkState.NOT_INITIALIZED)
    override val connection = MutableStateFlow(DjiStubConnectionState.DISCONNECTED)
    override val product = MutableStateFlow(DjiStubProductType.UNKNOWN)
    override val productInfo = MutableStateFlow<DjiStubProductInfo?>(null)
override val telemetry = MutableStateFlow<DjiStubTelemetry?>(null)
    override val cameraState = MutableStateFlow<DjiStubCameraState?>(null)
    override val gimbalState = MutableStateFlow<DjiStubGimbalState?>(null)
    override val rtkState = MutableStateFlow<DjiStubRtkState?>(null)
    override val lastError = MutableStateFlow(DjiStubError.NONE)

    /** Remote controller presence (true when the product link is via RC). */
    private val _rcConnected = MutableStateFlow(false)
    val rcConnected: StateFlow<Boolean> = _rcConnected.asStateFlow()

    /** Latest home point reported by the flight controller (null when unknown). */
    private val _homePoint = MutableStateFlow<DjiStubHomePoint?>(null)
    val homePoint: StateFlow<DjiStubHomePoint?> = _homePoint.asStateFlow()

    private var attachedProduct: BaseProduct? = null
    private var flightController: FlightController? = null
    private var batteryPercent: Double = 0.0

    /** Latest flight-controller state sample (cleared on detach). */
    private var latestFlightControllerState: FlightControllerState? = null

    /** Pending low-level virtual-stick continuation, failed on disconnect (Fase 13C-B). */
    private var pendingVsContinuation: CancellableContinuation<VsSetOutcome>? = null

    /** Pending low-level virtual-stick command continuation, failed on disconnect (Fase 13C-C). */
    private var pendingVsCommandContinuation: CancellableContinuation<VsCommandOutcome>? = null

    private val sdkManagerCallback = object : DJISDKManager.SDKManagerCallback {
        override fun onRegister(error: DJIError) {
            if (error == DJISDKError.REGISTRATION_SUCCESS) {
                lifecycle.value = DjiStubSdkState.READY
                lastError.value = DjiStubError.NONE
            } else {
                lifecycle.value = DjiStubSdkState.ERROR
                lastError.value = mapError(error)
            }
        }

        override fun onProductConnect(connected: BaseProduct) {
            attachProduct(connected)
            connection.value = DjiStubConnectionState.CONNECTED
            product.value = mapModel(connected.model)
            productInfo.value = DjiStubProductInfo(
                model = connected.model?.name ?: "UNKNOWN",
                firmwareVersion = connected.firmwarePackageVersion,
            )
            lastError.value = DjiStubError.NONE
        }

        override fun onProductDisconnect() {
            detachProduct()
            connection.value = DjiStubConnectionState.DISCONNECTED
            product.value = DjiStubProductType.UNKNOWN
            productInfo.value = null
            telemetry.value = null
            cameraState.value = null
            gimbalState.value = null
            rtkState.value = null
            batteryPercent = 0.0
            lastError.value = DjiStubError.NONE
        }

        override fun onProductChanged(connected: BaseProduct) {
            detachProduct()
            attachProduct(connected)
            product.value = mapModel(connected.model)
            productInfo.value = DjiStubProductInfo(
                model = connected.model?.name ?: "UNKNOWN",
                firmwareVersion = connected.firmwarePackageVersion,
            )
        }

override fun onComponentChange(
            key: BaseProduct.ComponentKey,
            oldComponent: BaseComponent?,
            newComponent: BaseComponent?,
        ) {
            // Components are re-read by attachProduct on (re)connect; nothing to do here.
        }

        override fun onInitProcess(event: DJISDKInitEvent, total: Int) {
            val current = lifecycle.value
            if (current != DjiStubSdkState.READY && current != DjiStubSdkState.ERROR) {
                lifecycle.value = DjiStubSdkState.REGISTERING
            }
        }

        override fun onDatabaseDownloadProgress(progress: Long, total: Long) = Unit
    }

    override suspend fun initialize(context: Context): Result<Unit> {
        when (lifecycle.value) {
            DjiStubSdkState.READY,
            DjiStubSdkState.INITIALIZING,
            DjiStubSdkState.REGISTERING,
            -> return Result.success(Unit)
            else -> Unit
        }
        lifecycle.value = DjiStubSdkState.INITIALIZING
        lastError.value = DjiStubError.NONE
        return try {
            DJISDKManager.getInstance().registerApp(context, sdkManagerCallback)
            Result.success(Unit)
        } catch (t: Throwable) {
            lifecycle.value = DjiStubSdkState.ERROR
            lastError.value = DjiStubError.REGISTRATION_REQUIRED
            Result.failure(AircraftError.REGISTRATION_REQUIRED)
        }
    }

    override suspend fun connect(): Result<Unit> {
        if (lifecycle.value != DjiStubSdkState.READY) {
            lastError.value = DjiStubError.REGISTRATION_REQUIRED
            return Result.failure(AircraftError.REGISTRATION_REQUIRED)
        }
        connection.value = DjiStubConnectionState.CONNECTING
        return try {
            if (DJISDKManager.getInstance().startConnectionToProduct()) {
                lastError.value = DjiStubError.NONE
                Result.success(Unit)
            } else {
                connection.value = DjiStubConnectionState.DISCONNECTED
                lastError.value = DjiStubError.SDK_NOT_INITIALIZED
                Result.failure(AircraftError.SDK_UNAVAILABLE)
            }
        } catch (t: Throwable) {
            connection.value = DjiStubConnectionState.DISCONNECTED
            lastError.value = DjiStubError.SDK_NOT_INITIALIZED
            Result.failure(AircraftError.SDK_UNAVAILABLE)
        }
    }

override suspend fun disconnect() {
        detachProduct()
        try {
            DJISDKManager.getInstance().stopConnectionToProduct()
        } catch (_: Throwable) {
        }
        connection.value = DjiStubConnectionState.DISCONNECTED
        product.value = DjiStubProductType.UNKNOWN
        productInfo.value = null
        telemetry.value = null
        cameraState.value = null
        gimbalState.value = null
        rtkState.value = null
        batteryPercent = 0.0
        lastError.value = DjiStubError.NONE
    }

    /** Requests a fresh home-point read from the flight controller. */
    override suspend fun refreshHomePoint(): Result<Unit> {
        val fc = flightController ?: return Result.success(Unit)
        return suspendCancellableCoroutine { cont ->
            try {
                fc.getHomeLocation(object : CommonCallbacks.CompletionCallbackWith<LocationCoordinate2D> {
                    override fun onSuccess(location: LocationCoordinate2D?) {
                        if (location != null) {
                            _homePoint.value = DjiStubHomePoint(location.latitude.toDouble(), location.longitude.toDouble())
                        }
                        cont.resume(Result.success(Unit))
                    }

                    override fun onFailure(error: DJIError) {
                        cont.resume(Result.failure(AircraftError.Generic("HOME_POINT", error.description)))
                    }
                })
            } catch (t: Throwable) {
                cont.resume(Result.failure(AircraftError.Generic("HOME_POINT", t.message ?: "home point request failed")))
            }
        }
    }

    /**
     * Fase 13C-A — read-only flight-control capability probe. Reads passive SDK
     * state (virtual-stick availability flag, mission-operator current states,
     * component presence) and classifies every capability. NEVER issues a
     * command: no virtual stick enable, no takeoff/landing/RTH, no mission load
     * or start, no camera/gimbal action.
     */
    override suspend fun probeFlightControlCapabilities(): List<DjiStubCapabilityProbe> {
        val product = attachedProduct
        if (product == null) {
            return DjiCapabilityProbe.evaluate(DjiProbeInput(productConnected = false))
        }
        val failed = mutableMapOf<DjiStubCapability, String>()
        val vsAvailable = probeRead(DjiStubCapability.VIRTUAL_STICK_AVAILABLE, failed) {
            flightController?.isVirtualStickControlModeAvailable
        }
        val vsEnabled = probeReadSuspend(DjiStubCapability.VIRTUAL_STICK_ENABLED, failed) {
            suspendCancellableCoroutine { cont ->
                val fc = flightController
                if (fc == null) {
                    cont.resume(null)
                } else {
                    fc.getVirtualStickModeEnabled(object : CommonCallbacks.CompletionCallbackWith<Boolean> {
                        override fun onSuccess(value: Boolean?) {
                            cont.resume(value)
                        }

                        override fun onFailure(error: DJIError) {
                            cont.resumeWithException(IllegalStateException(error.description))
                        }
                    })
                }
            }
        }
        val waypoint1State = probeRead(DjiStubCapability.WAYPOINT_1, failed) {
            MissionControl.getInstance().waypointMissionOperator?.currentState?.name
        }
        val waypoint2State = probeRead(DjiStubCapability.WAYPOINT_2, failed) {
            MissionControl.getInstance().waypointMissionV2Operator?.currentState?.name
        }
        val cameraPresent = probeRead(DjiStubCapability.CAMERA_COMMAND, failed) {
            product.camera != null
        }
        val gimbalPresent = probeRead(DjiStubCapability.GIMBAL_COMMAND, failed) {
            product.gimbal != null
        }
        return DjiCapabilityProbe.evaluate(
            DjiProbeInput(
                productConnected = true,
                productName = product.model?.name,
                firmwareVersion = product.firmwarePackageVersion,
                virtualStickAvailable = vsAvailable,
                virtualStickEnabled = vsEnabled,
                waypoint1StateName = waypoint1State,
                waypoint2StateName = waypoint2State,
                cameraPresent = cameraPresent,
                gimbalPresent = gimbalPresent,
                failedReads = failed,
            ),
        )
    }

    /**
     * Fase 13C-B — passive virtual-stick snapshot. Reads sync flags/modes and the
     * async `getVirtualStickModeEnabled()`; NEVER sends a command. Null when no
     * flight controller is attached.
     */
    override suspend fun readVirtualStickSnapshot(): DjiStubVirtualStickState? {
        val fc = flightController ?: return null
        val state = latestFlightControllerState
        return DjiStubVirtualStickState(
            rcConnected = _rcConnected.value,
            flightMode = state?.flightModeString,
            isArmed = state?.areMotorsOn() ?: false,
            isFlying = state?.isFlying ?: false,
            gpsStatus = if (
                state != null &&
                state.gpsSignalLevel != null &&
                state.gpsSignalLevel != GPSSignalLevel.NONE &&
                state.satelliteCount > 0
            ) {
                DjiStubGpsStatus.FIXED
            } else {
                DjiStubGpsStatus.NOT_FIXED
            },
            satelliteCount = state?.satelliteCount?.takeIf { it > 0 },
            homePointSet = state?.isHomeLocationSet ?: false,
            available = syncRead { fc.isVirtualStickControlModeAvailable },
            enabled = readVirtualStickEnabled(),
            advancedEnabled = syncRead { fc.isVirtualStickAdvancedModeEnabled },
            rollPitchControlMode = syncRead { fc.rollPitchControlMode?.name },
            yawControlMode = syncRead { fc.yawControlMode?.name },
            verticalControlMode = syncRead { fc.verticalControlMode?.name },
            coordinateSystem = syncRead { fc.rollPitchCoordinateSystem?.name },
        )
    }

    /**
     * Fase 13C-B — low-level `setVirtualStickModeEnabled(enabled, callback)`.
     * Captures the exact DJI callback (success / `error.errorCode` +
     * `error.description`). On success re-reads the snapshot. On disconnect the
     * pending operation fails with [PRODUCT_DISCONNECTED_MESSAGE]. No flight
     * safety guard here (that is [com.map2drone.dji.DjiVirtualStick]'s job).
     */
    override suspend fun setVirtualStickModeEnabled(enabled: Boolean): DjiStubVirtualStickResult {
        val fc = flightController
        if (fc == null) return DjiStubVirtualStickResult(djiErrorDescription = "NO_FLIGHT_CONTROLLER")
        val outcome = suspendCancellableCoroutine<VsSetOutcome> { cont ->
            pendingVsContinuation = cont
            cont.invokeOnCancellation {
                if (pendingVsContinuation === cont) pendingVsContinuation = null
            }
            try {
                fc.setVirtualStickModeEnabled(
                    enabled,
                    object : CommonCallbacks.CompletionCallback<DJIError> {
                        override fun onResult(error: DJIError?) {
                            if (pendingVsContinuation === cont) pendingVsContinuation = null
                            if (cont.isActive) cont.resume(VsSetOutcome.Ok(error))
                        }
                    },
                )
            } catch (t: Throwable) {
                if (pendingVsContinuation === cont) pendingVsContinuation = null
                if (cont.isActive) cont.resume(VsSetOutcome.Failed(t.message ?: "SET_VS_FAILED"))
            }
        }
        return when (outcome) {
            is VsSetOutcome.Ok -> if (outcome.error == null) {
                DjiStubVirtualStickResult(stateAfter = readVirtualStickSnapshot())
            } else {
                DjiStubVirtualStickResult(
                    djiErrorCode = outcome.error.errorCode,
                    djiErrorDescription = outcome.error.description,
                )
            }
            is VsSetOutcome.Failed -> DjiStubVirtualStickResult(djiErrorDescription = outcome.message)
        }
    }

    /**
     * Fase 13C-C — applies the four virtual-stick modes (sync setters) and then
     * re-reads the snapshot. A read-back that does not match the requested modes
     * returns `djiErrorDescription = VS_CONFIG_MISMATCH`; the session then
     * refuses to emit commands. Never sends `sendVirtualStickFlightControlData`.
     */
    override suspend fun configureVirtualStick(config: DjiVirtualStickCommandConfig): DjiStubVirtualStickResult {
        val fc = flightController
        if (fc == null) return DjiStubVirtualStickResult(djiErrorDescription = "NO_FLIGHT_CONTROLLER")
        val before = readVirtualStickSnapshot()
        return try {
            fc.setRollPitchControlMode(mapRollPitchMode(config.modes.rollPitch))
            fc.setYawControlMode(mapYawMode(config.modes.yaw))
            fc.setVerticalControlMode(mapVerticalMode(config.modes.vertical))
            fc.setRollPitchCoordinateSystem(mapCoordinateSystem(config.modes.coordinateSystem))
            val after = readVirtualStickSnapshot()
            val matched = after != null &&
                after.rollPitchControlMode == config.modes.rollPitch.name &&
                after.yawControlMode == config.modes.yaw.name &&
                after.verticalControlMode == config.modes.vertical.name &&
                after.coordinateSystem == config.modes.coordinateSystem.name
            if (matched) {
                DjiStubVirtualStickResult(stateBefore = before, stateAfter = after)
            } else {
                DjiStubVirtualStickResult(
                    djiErrorDescription = CONFIG_MISMATCH,
                    stateBefore = before,
                    stateAfter = after,
                    anomaly = "read-back mismatch: requested=" +
                        "${config.modes.rollPitch.name}/${config.modes.yaw.name}/" +
                        "${config.modes.vertical.name}/${config.modes.coordinateSystem.name}",
                )
            }
        } catch (t: Throwable) {
            DjiStubVirtualStickResult(
                djiErrorDescription = CONFIG_MISMATCH,
                stateBefore = before,
                anomaly = "configure threw: ${t.message ?: "setter failed"}",
            )
        }
    }

    /**
     * Fase 13C-C — low-level `sendVirtualStickFlightControlData(data, callback)`.
     * Captures the exact DJI callback (accepted / error code+description). No
     * envelope clamp here (the session does that). Fails on disconnect.
     */
    override suspend fun sendVirtualStickCommand(cmd: DjiVirtualStickCommand): DjiStubVirtualStickCommandResult {
        val fc = flightController
        if (fc == null) return DjiStubVirtualStickCommandResult(djiErrorDescription = "NO_FLIGHT_CONTROLLER")
        val outcome = suspendCancellableCoroutine<VsCommandOutcome> { cont ->
            pendingVsCommandContinuation = cont
            cont.invokeOnCancellation {
                if (pendingVsCommandContinuation === cont) pendingVsCommandContinuation = null
            }
            try {
                fc.sendVirtualStickFlightControlData(
                    FlightControlData(cmd.pitch, cmd.roll, cmd.yaw, cmd.verticalThrottle),
                    object : CommonCallbacks.CompletionCallback<DJIError> {
                        override fun onResult(error: DJIError?) {
                            if (pendingVsCommandContinuation === cont) pendingVsCommandContinuation = null
                            if (cont.isActive) cont.resume(VsCommandOutcome.Ok(error))
                        }
                    },
                )
            } catch (t: Throwable) {
                if (pendingVsCommandContinuation === cont) pendingVsCommandContinuation = null
                if (cont.isActive) cont.resume(VsCommandOutcome.Failed(t.message ?: "SEND_VS_FAILED"))
            }
        }
        return when (outcome) {
            is VsCommandOutcome.Ok -> if (outcome.error == null) {
                DjiStubVirtualStickCommandResult(accepted = true)
            } else {
                DjiStubVirtualStickCommandResult(
                    accepted = false,
                    djiErrorCode = outcome.error.errorCode,
                    djiErrorDescription = outcome.error.description,
                )
            }
            is VsCommandOutcome.Failed -> DjiStubVirtualStickCommandResult(
                accepted = false,
                djiErrorDescription = outcome.message,
            )
        }
    }

    /** Fails a pending virtual-stick command op when the product disconnects. */
    private fun failPendingVsCommandOp() {
        val cont = pendingVsCommandContinuation ?: return
        pendingVsCommandContinuation = null
        if (cont.isActive) cont.resume(VsCommandOutcome.Failed(PRODUCT_DISCONNECTED_MESSAGE))
    }

    private fun mapRollPitchMode(mode: DjiVirtualStickRollPitchMode): RollPitchControlMode = when (mode) {
        DjiVirtualStickRollPitchMode.VELOCITY -> RollPitchControlMode.VELOCITY
        DjiVirtualStickRollPitchMode.ANGLE -> RollPitchControlMode.ANGLE
    }

    private fun mapYawMode(mode: DjiVirtualStickYawMode): YawControlMode = when (mode) {
        DjiVirtualStickYawMode.ANGULAR_VELOCITY -> YawControlMode.ANGULAR_VELOCITY
        DjiVirtualStickYawMode.ANGLE -> YawControlMode.ANGLE
    }

    private fun mapVerticalMode(mode: DjiVirtualStickVerticalMode): VerticalControlMode = when (mode) {
        DjiVirtualStickVerticalMode.VELOCITY -> VerticalControlMode.VELOCITY
        DjiVirtualStickVerticalMode.POSITION -> VerticalControlMode.POSITION
    }

    private fun mapCoordinateSystem(system: DjiVirtualStickCoordinateSystem): FlightCoordinateSystem =
        when (system) {
            DjiVirtualStickCoordinateSystem.GROUND -> FlightCoordinateSystem.GROUND
            DjiVirtualStickCoordinateSystem.BODY -> FlightCoordinateSystem.BODY
        }

    /** Async `getVirtualStickModeEnabled()` read; null when unavailable/failed. */
    private suspend fun readVirtualStickEnabled(): Boolean? {
        val fc = flightController ?: return null
        return suspendCancellableCoroutine { cont ->
            try {
                fc.getVirtualStickModeEnabled(object : CommonCallbacks.CompletionCallbackWith<Boolean> {
                    override fun onSuccess(value: Boolean?) {
                        cont.resume(value)
                    }

                    override fun onFailure(error: DJIError) {
                        cont.resume(null)
                    }
                })
            } catch (t: Throwable) {
                cont.resume(null)
            }
        }
    }

    /** Passive sync SDK read; never throws. */
    private inline fun <T> syncRead(read: () -> T?): T? = try {
        read()
    } catch (_: Throwable) {
        null
    }

    /** Fails pending virtual-stick ops when the product disconnects mid-transition. */
    private fun failPendingVirtualStickOp() {
        val cont = pendingVsContinuation ?: return
        pendingVsContinuation = null
        if (cont.isActive) cont.resume(VsSetOutcome.Failed(PRODUCT_DISCONNECTED_MESSAGE))
    }

    override fun dispose() {
        detachProduct()
        try {
            DJISDKManager.getInstance().stopConnectionToProduct()
            DJISDKManager.getInstance().destroy()
        } catch (_: Throwable) {
        }
    }

private fun attachProduct(connected: BaseProduct) {
        attachedProduct = connected

        val aircraft = connected as? Aircraft
        flightController = aircraft?.flightController
        _rcConnected.value = aircraft?.remoteController != null

        flightController?.setStateCallback { state -> emitTelemetry(state) }

        connected.battery?.setStateCallback { batteryState ->
            batteryPercent = batteryState.chargeRemainingInPercent.toDouble()
        }

        connected.camera?.setSystemStateCallback { state -> cameraState.value = mapCameraState(state) }

        connected.gimbal?.setStateCallback { state ->
            val attitude = state.attitudeInDegrees
            gimbalState.value = DjiStubGimbalState(
                pitchDeg = attitude.pitch.toDouble(),
                yawDeg = attitude.yaw.toDouble(),
                rollDeg = attitude.roll.toDouble(),
            )
        }
    }

    private fun detachProduct() {
        failPendingVirtualStickOp()
        failPendingVsCommandOp()
        attachedProduct = null
        flightController = null
        latestFlightControllerState = null
        _rcConnected.value = false
        _homePoint.value = null
    }

    private fun emitTelemetry(state: FlightControllerState) {
        latestFlightControllerState = state
        val location = state.aircraftLocation
        val vx = state.velocityX.toDouble()
        val vy = state.velocityY.toDouble()
        val gps = if (
            state.gpsSignalLevel != null &&
            state.gpsSignalLevel != GPSSignalLevel.NONE &&
            state.satelliteCount > 0
        ) {
            DjiStubGpsStatus.FIXED
        } else {
            DjiStubGpsStatus.NOT_FIXED
        }
        if (state.isHomeLocationSet && state.homeLocation != null) {
            _homePoint.value = DjiStubHomePoint(
                latitude = state.homeLocation.latitude.toDouble(),
                longitude = state.homeLocation.longitude.toDouble(),
            )
        }
        telemetry.value = DjiStubTelemetry(
            latitude = location?.latitude ?: 0.0,
            longitude = location?.longitude ?: 0.0,
            altitudeMslMeters = location?.altitude?.toDouble() ?: 0.0,
            headingDeg = state.aircraftHeadDirection.toDouble(),
            groundSpeedMps = sqrt(vx * vx + vy * vy),
            batteryPercent = batteryPercent,
            gps = gps,
            isArmed = state.areMotorsOn(),
            mode = state.flightModeString ?: "UNKNOWN",
            satelliteCount = state.satelliteCount.takeIf { it > 0 },
            aircraftPitchDeg = state.attitude?.pitch?.toDouble(),
            aircraftRollDeg = state.attitude?.roll?.toDouble(),
        )
    }

    private fun mapCameraState(state: SystemState): DjiStubCameraState = when {
        state.isRecording -> DjiStubCameraState.SHOOTING_VIDEO
        state.isShootingIntervalPhoto -> DjiStubCameraState.SHOOTING_INTERVAL
        state.isShootingSinglePhoto || state.isShootingSinglePhotoInRAWFormat ->
            DjiStubCameraState.SHOOTING_SINGLE
        state.isShootingBurstPhoto || state.isShootingPanoramaPhoto ->
            DjiStubCameraState.SHOOTING_SINGLE
        else -> DjiStubCameraState.IDLE
    }

    private fun mapModel(model: Model?): DjiStubProductType = when (model) {
        Model.DJI_AIR_2S -> DjiStubProductType.MAVIC_AIR_2S
        else -> DjiStubProductType.UNKNOWN
    }

private fun mapError(error: DJIError): DjiStubError =
        if (error == DJISDKError.REGISTRATION_SUCCESS) DjiStubError.NONE
        else DjiStubError.REGISTRATION_REQUIRED

    /** Runs a passive SDK read; records the failure instead of throwing. */
    private inline fun <T> probeRead(
        capability: DjiStubCapability,
        failed: MutableMap<DjiStubCapability, String>,
        read: () -> T?,
    ): T? = try {
        read()
    } catch (t: Throwable) {
        failed[capability] = t.message ?: "read failed"
        null
    }

    /** Runs a passive callback-based SDK read; records the failure instead of throwing. */
    private suspend fun <T> probeReadSuspend(
        capability: DjiStubCapability,
        failed: MutableMap<DjiStubCapability, String>,
        read: suspend () -> T?,
    ): T? = try {
        read()
    } catch (t: Throwable) {
        failed[capability] = t.message ?: "read failed"
        null
    }
}

/** Outcome of the low-level `setVirtualStickModeEnabled` callback (Fase 13C-B). */
private sealed interface VsSetOutcome {
    /** DJI called the completion callback; [error] is null on success. */
    data class Ok(val error: DJIError?) : VsSetOutcome
    /** The SDK call threw synchronously, or the product disconnected mid-op. */
    data class Failed(val message: String) : VsSetOutcome
}

/** Outcome of the low-level `sendVirtualStickFlightControlData` callback (Fase 13C-C). */
private sealed interface VsCommandOutcome {
    /** DJI called the completion callback; [error] is null on acceptance. */
    data class Ok(val error: DJIError?) : VsCommandOutcome
    /** The SDK call threw synchronously, or the product disconnected mid-op. */
    data class Failed(val message: String) : VsCommandOutcome
}

/** Marker produced by [DjiV4SdkBridge] when a virtual-stick op is interrupted by disconnect. */
private const val PRODUCT_DISCONNECTED_MESSAGE = "PRODUCT_DISCONNECTED_DURING_OPERATION"

/** Read-back mismatch marker for `configureVirtualStick` (Fase 13C-C). */
private const val CONFIG_MISMATCH = "VS_CONFIG_MISMATCH"
