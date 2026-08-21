package com.map2drone.dji

import com.map2drone.dji.bridge.DjiStubCameraState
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
import com.map2drone.m2d.aircraft.AircraftCapabilities
import com.map2drone.m2d.aircraft.AircraftState
import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.camera.CameraState
import com.map2drone.m2d.gimbal.GimbalSnapshot
import com.map2drone.m2d.gimbal.GimbalState
import com.map2drone.m2d.rtk.RtkSnapshot
import com.map2drone.m2d.rtk.RtkStatus

/**
 * Pure, deterministic normalization functions that translate DJI-facing values
 * into the internal domain contracts. No DJI classes, no Android, no hardware —
 * fully unit-testable on the JVM.
 */
object DjiMapping {

    /** DJI product-type value -> normalized internal product. */
    fun mapProduct(type: DjiStubProductType): DjiProduct = when (type) {
        DjiStubProductType.MAVIC_AIR_2S -> DjiProduct.AIR_2S
        DjiStubProductType.MAVIC_3E -> DjiProduct.MAVIC_3E
        DjiStubProductType.MAVIC_3T -> DjiProduct.MAVIC_3T
        DjiStubProductType.MAVIC_3M -> DjiProduct.MAVIC_3M
        DjiStubProductType.MATRICE_30 -> DjiProduct.MATRICE_30
        DjiStubProductType.MATRICE_300_RTK -> DjiProduct.MATRICE_300_RTK
        DjiStubProductType.MATRICE_350_RTK -> DjiProduct.MATRICE_350_RTK
        DjiStubProductType.MINI_3_PRO -> DjiProduct.MINI_3_PRO
        DjiStubProductType.MINI_4_PRO -> DjiProduct.MINI_4_PRO
        DjiStubProductType.UNKNOWN -> DjiProduct.UNKNOWN
    }

    /** DJI SDK lifecycle -> normalized [DjiSdkPhase]. */
    fun mapSdkState(state: DjiStubSdkState): DjiSdkPhase = when (state) {
        DjiStubSdkState.NOT_INITIALIZED -> DjiSdkPhase.NOT_INITIALIZED
        DjiStubSdkState.INITIALIZING -> DjiSdkPhase.INITIALIZING
        DjiStubSdkState.REGISTERING -> DjiSdkPhase.REGISTERING
        DjiStubSdkState.READY -> DjiSdkPhase.READY
        DjiStubSdkState.ERROR -> DjiSdkPhase.ERROR
    }

    /** DJI product metadata -> normalized [DjiProductInfo] (null when disconnected). */
    fun mapProductInfo(info: DjiStubProductInfo?, generation: DjiSdkGeneration): DjiProductInfo? = info?.let {
        DjiProductInfo(
            model = it.model,
            firmwareVersion = it.firmwareVersion,
            generation = generation,
        )
    }

    /** DJI camera state -> internal camera capture state. */
    fun mapCameraState(state: DjiStubCameraState): CameraState = when (state) {
        DjiStubCameraState.IDLE, DjiStubCameraState.SHOOTING_VIDEO, DjiStubCameraState.UNKNOWN ->
            CameraState.IDLE
        DjiStubCameraState.SHOOTING_SINGLE -> CameraState.TRIGGERING
        DjiStubCameraState.SHOOTING_INTERVAL -> CameraState.CAPTURING_INTERVAL
        DjiStubCameraState.SHOOTING_DISTANCE -> CameraState.CAPTURING_DISTANCE
    }

    /** DJI gimbal attitude -> internal [GimbalSnapshot]. */
    fun mapGimbal(gimbal: DjiStubGimbalState): GimbalSnapshot =
        GimbalSnapshot(GimbalState.IDLE, gimbal.pitchDeg, gimbal.yawDeg, gimbal.rollDeg)

    /** DJI RTK status -> internal RTK status. */
    fun mapRtkStatus(status: DjiStubRtkStatus): RtkStatus = when (status) {
        DjiStubRtkStatus.NONE -> RtkStatus.NONE
        DjiStubRtkStatus.SINGLE -> RtkStatus.SINGLE
        DjiStubRtkStatus.FLOAT -> RtkStatus.FLOAT
        DjiStubRtkStatus.RTK_FIXED -> RtkStatus.RTK_FIXED
    }

    /** DJI RTK state -> internal [RtkSnapshot]. */
    fun mapRtk(state: DjiStubRtkState): RtkSnapshot =
        RtkSnapshot(mapRtkStatus(state.status), accuracyCm = state.accuracyCm)

    /** DJI connection state -> internal aircraft lifecycle state. */
    fun mapConnectionState(state: DjiStubConnectionState): AircraftState = when (state) {
        DjiStubConnectionState.DISCONNECTED -> AircraftState.DISCONNECTED
        DjiStubConnectionState.CONNECTING -> AircraftState.CONNECTING
        DjiStubConnectionState.CONNECTED -> AircraftState.CONNECTED
    }

    /** DJI error -> boundary [AircraftError]. `NONE` maps to `null` (no error). */
    fun mapError(error: DjiStubError): AircraftError? = when (error) {
        DjiStubError.NONE -> null
        DjiStubError.REGISTRATION_REQUIRED -> AircraftError.REGISTRATION_REQUIRED
        DjiStubError.SDK_NOT_INITIALIZED -> AircraftError.SDK_UNAVAILABLE
        DjiStubError.PRODUCT_DISCONNECTED -> AircraftError.PRODUCT_DISCONNECTED
        DjiStubError.COMMAND_TIMEOUT -> AircraftError.TIMEOUT
        DjiStubError.UNKNOWN -> AircraftError.Generic("UNKNOWN", "Unknown DJI error")
    }

    /** DJI GNSS status -> internal GNSS status. */
    fun mapGps(gps: DjiStubGpsStatus): GpsStatus = when (gps) {
        DjiStubGpsStatus.NOT_FIXED -> GpsStatus.SEARCH
        DjiStubGpsStatus.FIXED -> GpsStatus.FIXED
        DjiStubGpsStatus.RTK_FIXED -> GpsStatus.RTK_FIXED
    }

    /** DJI GNSS status -> internal RTK status (derived; no separate RTK key in the stub). */
    fun mapRtkStatus(gps: DjiStubGpsStatus): RtkStatus = when (gps) {
        DjiStubGpsStatus.RTK_FIXED -> RtkStatus.RTK_FIXED
        DjiStubGpsStatus.FIXED -> RtkStatus.SINGLE
        DjiStubGpsStatus.NOT_FIXED -> RtkStatus.NONE
    }

    /** DJI telemetry sample -> internal [TelemetrySnapshot]. */
    fun mapTelemetry(t: DjiStubTelemetry, timestampMs: Long = 0L): TelemetrySnapshot = TelemetrySnapshot(
        timestampMs = timestampMs,
        latitude = t.latitude,
        longitude = t.longitude,
        altitudeMslMeters = t.altitudeMslMeters,
        headingDeg = t.headingDeg,
        groundSpeedMps = t.groundSpeedMps,
        batteryPercent = t.batteryPercent,
        gpsStatus = mapGps(t.gps),
        rtk = RtkSnapshot(mapRtkStatus(t.gps)),
        isArmed = t.isArmed,
        mode = t.mode,
    )

    /** Capabilities exposed while a given product is connected. */
    fun capabilitiesFor(product: DjiProduct): AircraftCapabilities = product.capabilities()
}