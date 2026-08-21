package com.map2drone.dji.bridge

import android.content.Context
import com.map2drone.dji.DjiSdkGeneration
import com.map2drone.dji.DjiVirtualStick
import com.map2drone.dji.DjiVirtualStickCommand
import com.map2drone.dji.DjiVirtualStickCommandConfig
import com.map2drone.dji.DjiStubVirtualStickCommandResult
import kotlinx.coroutines.flow.Flow

/**
 * The seam between Map2Drone and a concrete DJI Mobile SDK generation.
 *
 * The `Dji*Stub` types below mirror the *public* DJI values by name so the
 * normalization layer can be written and tested deterministically WITHOUT the
 * actual SDK and WITHOUT hardware. The real adapters (Fase 13B) implement this
 * interface against the actual MSDK V4 (`dji.sdk.*`) or MSDK V5 (`dji.v5.*`)
 * classes and translate those values into these stubs at the adapter boundary.
 * The domain never sees DJI classes.
 *
 * All data is event-driven (flows), matching how both SDK generations report
 * lifecycle, connection, product and telemetry updates. The flows are cold and
 * may emit `null` for data that is not yet available; [lifecycle] and
 * [lastError] are the two authoritative status channels.
 */
interface DjiSdkBridge {
    /** The SDK generation this bridge targets (V4 for Air 2S, V5 for modern products). */
    val generation: DjiSdkGeneration

    /** SDK lifecycle (initialization + application registration). */
    val lifecycle: Flow<DjiStubSdkState>

    /** Product connection state. */
    val connection: Flow<DjiStubConnectionState>

    /** Currently connected product type (or [DjiStubProductType.UNKNOWN]). */
    val product: Flow<DjiStubProductType>

    /** Product metadata while connected, null when disconnected. */
    val productInfo: Flow<DjiStubProductInfo?>

    /** Latest flight-controller telemetry, null when unavailable. */
    val telemetry: Flow<DjiStubTelemetry?>

    /** Camera state, null when the product has no camera or is disconnected. */
    val cameraState: Flow<DjiStubCameraState?>

    /** Gimbal attitude, null when the product has no gimbal or is disconnected. */
    val gimbalState: Flow<DjiStubGimbalState?>

    /** RTK state, null when the product has no RTK or is disconnected. */
    val rtkState: Flow<DjiStubRtkState?>

    /** Last error ([DjiStubError.NONE] when there is none). */
    val lastError: Flow<DjiStubError>

    /** Initialize + register the SDK with the host [Context] (reads the manifest API key). */
    suspend fun initialize(context: Context): Result<Unit>

    /** Start listening for product connection. */
    suspend fun connect(): Result<Unit>

    /** Stop listening and release product resources. */
    suspend fun disconnect()

    /** Requests a fresh home-point read; no-op where the platform does not support it. */
    suspend fun refreshHomePoint(): Result<Unit> = Result.success(Unit)

    /**
     * Runs the read-only flight-control capability probe (Fase 13C-A). Never
     * moves the aircraft and never sends commands: it reads SDK/hardware state
     * (`isVirtualStickControlModeAvailable`, mission-operator states, component
     * presence) and classifies each [DjiStubCapability] as
     * [DjiStubCapabilityStatus.SUPPORTED] / UNSUPPORTED /
     * REQUIRES_HARDWARE_TEST / REQUIRES_MOVEMENT_TEST / ERROR with evidence.
     */
    suspend fun probeFlightControlCapabilities(): List<DjiStubCapabilityProbe>

    /**
     * Fase 13C-B — reads a passive snapshot of the virtual-stick preconditions
     * and state (RC link, flight mode, armed/flying, GNSS, home point,
     * `isVirtualStickControlModeAvailable()`, `getVirtualStickModeEnabled()`,
     * advanced mode, control modes). Never sends a command. Returns null when no
     * flight controller is attached.
     */
    suspend fun readVirtualStickSnapshot(): DjiStubVirtualStickState?

    /**
     * Fase 13C-B — low-level `setVirtualStickModeEnabled(enabled, callback)`.
     * Issues the DJI call and captures the exact callback (success / DJI error
     * code+description). Populates [DjiStubVirtualStickResult.stateAfter] with a
     * fresh snapshot only on DJI success. Does NOT apply the flight-safety guard
     * (that is [DjiVirtualStick]'s job, see [checkVirtualStick]/[setVirtualStickEnabled]).
     */
    suspend fun setVirtualStickModeEnabled(enabled: Boolean): DjiStubVirtualStickResult

    /**
     * Fase 13C-B — read-only virtual-stick availability check orchestrated by
     * [DjiVirtualStick.check]. Snapshot before/after; never sends a command.
     */
    suspend fun checkVirtualStick(): DjiStubVirtualStickResult = DjiVirtualStick.check(this)

    /**
     * Fase 13C-B — enable/disable virtual-stick orchestrated by [DjiVirtualStick]:
     * flight-safety guard (enable blocked while flying/motors on), exact DJI
     * callback, post-check with `getVirtualStickModeEnabled()`, and immediate
     * rollback to false when the callback succeeded but the post-check did not
     * confirm `enabled=true`.
     */
    suspend fun setVirtualStickEnabled(enabled: Boolean): DjiStubVirtualStickResult =
        if (enabled) DjiVirtualStick.enable(this) else DjiVirtualStick.disable(this)

    /**
     * Fase 13C-C — applies the four virtual-stick modes (set + mandatory
     * read-back). Returns a result whose `stateAfter` carries the read-back; on
     * mismatch the result carries `djiErrorDescription = VS_CONFIG_MISMATCH`
     * and NO command may be sent. No commands are ever issued here.
     */
    suspend fun configureVirtualStick(config: DjiVirtualStickCommandConfig): DjiStubVirtualStickResult

    /**
     * Fase 13C-C — low-level `sendVirtualStickFlightControlData(data, callback)`.
     * Captures the exact DJI callback (accepted / error code+description). The
     * envelope clamp and the sequence numbering are the session's job; this
     * primitive never clamps. Pending operations fail on disconnect like 13C-B.
     */
    suspend fun sendVirtualStickCommand(cmd: DjiVirtualStickCommand): DjiStubVirtualStickCommandResult

    /** Release SDK resources (app-level, called on shutdown). */
    fun dispose()
}

/** Mirrors the DJI SDK lifecycle/registration phases. */
enum class DjiStubSdkState {
    NOT_INITIALIZED,
    INITIALIZING,
    REGISTERING,
    READY,
    ERROR,
}

/** Mirrors the DJI public product-type values (V4 `DJIBaseProduct.Model` / V5 `ProductType`). */
enum class DjiStubProductType {
    MAVIC_AIR_2S,
    MAVIC_3E,
    MAVIC_3T,
    MAVIC_3M,
    MATRICE_30,
    MATRICE_300_RTK,
    MATRICE_350_RTK,
    MINI_3_PRO,
    MINI_4_PRO,
    UNKNOWN,
}

/** Mirrors the DJI connection state reported to the app. */
enum class DjiStubConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
}

/** Mirrors the `DJIError`/`DJISDKError` families used by both SDK generations. */
enum class DjiStubError {
    NONE,
    REGISTRATION_REQUIRED,
    SDK_NOT_INITIALIZED,
    PRODUCT_DISCONNECTED,
    COMMAND_TIMEOUT,
    UNKNOWN,
}

/** Mirrors the flight-controller GNSS status. */
enum class DjiStubGpsStatus {
    NOT_FIXED,
    FIXED,
    RTK_FIXED,
}

/** Mirrors the camera work-mode / capture state reported by both SDK generations. */
enum class DjiStubCameraState {
    IDLE,
    SHOOTING_SINGLE,
    SHOOTING_INTERVAL,
    SHOOTING_DISTANCE,
    SHOOTING_VIDEO,
    UNKNOWN,
}

/** Mirrors the RTK fix state (V4 `DJIRTKState` / V5 `RTKState`). */
enum class DjiStubRtkStatus {
    NONE,
    SINGLE,
    FLOAT,
    RTK_FIXED,
}

/** Product metadata while connected. */
data class DjiStubProductInfo(
    val model: String,
    val firmwareVersion: String? = null,
)

/** Gimbal attitude sample (degrees). */
data class DjiStubGimbalState(
    val pitchDeg: Double,
    val yawDeg: Double,
    val rollDeg: Double = 0.0,
)

/** RTK state sample. */
data class DjiStubRtkState(
    val status: DjiStubRtkStatus,
    val satellites: Int? = null,
    val accuracyCm: Double? = null,
)

/** Home point reported by the flight controller. */
data class DjiStubHomePoint(
    val latitude: Double,
    val longitude: Double,
)

/** Mirrors a minimal basic flight-controller state sample. */
data class DjiStubTelemetry(
    val latitude: Double,
    val longitude: Double,
    val altitudeMslMeters: Double,
    val headingDeg: Double,
    val groundSpeedMps: Double,
    val batteryPercent: Double,
    val gps: DjiStubGpsStatus,
    val isArmed: Boolean,
    val mode: String,
    val satelliteCount: Int? = null,
    val aircraftPitchDeg: Double? = null,
    val aircraftRollDeg: Double? = null,
)

/** Flight-control capability probed read-only by Fase 13C-A. */
enum class DjiStubCapability {
    VIRTUAL_STICK_AVAILABLE,
    VIRTUAL_STICK_ENABLED,
    WAYPOINT_1,
    WAYPOINT_2,
    TAKEOFF,
    LANDING,
    RTH,
    YAW_CONTROL,
    HORIZONTAL_CONTROL,
    VERTICAL_CONTROL,
    CAMERA_COMMAND,
    TIME_INTERVAL_CAPTURE,
    DISTANCE_INTERVAL_NATIVE,
    GIMBAL_COMMAND,
}

/** Classification of a probed capability (Fase 13C-A). */
enum class DjiStubCapabilityStatus {
    SUPPORTED,
    UNSUPPORTED,
    REQUIRES_HARDWARE_TEST,
    REQUIRES_MOVEMENT_TEST,
    ERROR,
}

/** Provenance of a probe classification (Fase 13C-A). */
enum class DjiStubCapabilitySource {
    /** Confirmed from SDK/docs/firmware knowledge, not read from the unit. */
    DOC_CONFIRMED,
    /** Read directly from the connected hardware/SDK. */
    HW_CONFIRMED,
    UNKNOWN,
}

/** One read-only capability probe result (Fase 13C-A). */
data class DjiStubCapabilityProbe(
    val capability: DjiStubCapability,
    val status: DjiStubCapabilityStatus,
    val source: DjiStubCapabilitySource,
    /** API consulted, e.g. `FlightController.isVirtualStickControlModeAvailable`. */
    val api: String,
    /** Observed SDK value / justification. Never serialized DJI objects or secrets. */
    val evidence: String,
)

/**
 * Fase 13C-B — passive snapshot of the virtual-stick preconditions and state,
 * read only (never a command). A null field means the value could not be read
 * (no product / read skipped / SDK not ready).
 */
data class DjiStubVirtualStickState(
    /** RC link present (true when the product link is via the remote controller). */
    val rcConnected: Boolean,
    /** Flight mode label, e.g. `P-GPS`, `P-ATTI`, `Joystick`. */
    val flightMode: String?,
    /** Motors armed (`areMotorsOn()`). */
    val isArmed: Boolean,
    /** Aircraft airborne (`isFlying()`). */
    val isFlying: Boolean,
    /** GNSS fix level. */
    val gpsStatus: DjiStubGpsStatus,
    /** Satellite count (>0). */
    val satelliteCount: Int?,
    /** Home point set (`isHomeLocationSet()`). */
    val homePointSet: Boolean,
    /** `FlightController.isVirtualStickControlModeAvailable()` (sync). */
    val available: Boolean?,
    /** `FlightController.getVirtualStickModeEnabled()` (async read). */
    val enabled: Boolean?,
    /** `FlightController.isVirtualStickAdvancedModeEnabled()` (sync). */
    val advancedEnabled: Boolean?,
    /** `getRollPitchControlMode()` name, e.g. `VELOCITY`/`ANGLE`. */
    val rollPitchControlMode: String? = null,
    /** `getYawControlMode()` name, e.g. `ANGULAR_VELOCITY`/`ANGLE`. */
    val yawControlMode: String? = null,
    /** `getVerticalControlMode()` name, e.g. `VELOCITY`/`POSITION`. */
    val verticalControlMode: String? = null,
    /** `getRollPitchCoordinateSystem()` name, e.g. `GROUND`/`AIRCRAFT`. */
    val coordinateSystem: String? = null,
)

/**
 * Fase 13C-B — normalized outcome of a virtual-stick operation. [djiErrorCode]
 * + [djiErrorDescription] carry the exact DJI callback error (both null on
 * success). [anomaly] describes internal failures (blocked enable, unconfirmed
 * post-check, disconnect during transition). Never contains DJI objects or
 * secrets.
 */
data class DjiStubVirtualStickResult(
    val djiErrorCode: Int? = null,
    val djiErrorDescription: String? = null,
    val stateBefore: DjiStubVirtualStickState? = null,
    val stateAfter: DjiStubVirtualStickState? = null,
    /** True when an automatic rollback to `enabled=false` was executed. */
    val rollbackPerformed: Boolean = false,
    /** Internal anomaly marker, e.g. `VS_ENABLE_BLOCKED_FLYING`. */
    val anomaly: String? = null,
)