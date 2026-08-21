package com.map2drone.dji

import android.content.Context
import com.map2drone.dji.bridge.DjiSdkBridge
import com.map2drone.dji.bridge.DjiStubConnectionState
import com.map2drone.m2d.aircraft.AircraftState
import com.map2drone.m2d.camera.CameraState
import com.map2drone.m2d.gimbal.GimbalSnapshot
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.rtk.RtkSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Normalized, SDK-agnostic SDK lifecycle phase. */
enum class DjiSdkPhase {
    NOT_INITIALIZED,
    INITIALIZING,
    REGISTERING,
    READY,
    ERROR,
}

/** Normalized SDK lifecycle with an optional detail message. */
data class DjiSdkLifecycle(
    val phase: DjiSdkPhase,
    val message: String? = null,
)

/** Normalized product metadata (SDK-agnostic). */
data class DjiProductInfo(
    val model: String,
    val firmwareVersion: String? = null,
    val generation: DjiSdkGeneration,
)

/**
 * App-facing coordinator that owns a [DjiSdkBridge], collects its event flows
 * and normalizes them into a single set of [StateFlow]s for the UI and the
 * adapters. It is the ONLY owner of the bridge lifecycle: call [initialize]
 * once at app start, then [connect]/[disconnect] when the operator toggles the
 * aircraft connection. [dispose] on app shutdown.
 */
class DjiSdkRuntime(
    private val bridge: DjiSdkBridge,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    val generation: DjiSdkGeneration = bridge.generation

    private val _lifecycle = MutableStateFlow(DjiSdkLifecycle(DjiSdkPhase.NOT_INITIALIZED))
    val lifecycle: StateFlow<DjiSdkLifecycle> = _lifecycle.asStateFlow()

    private val _connection = MutableStateFlow(AircraftState.DISCONNECTED)
    val connection: StateFlow<AircraftState> = _connection.asStateFlow()

    private val _product = MutableStateFlow<DjiProduct?>(null)
    val product: StateFlow<DjiProduct?> = _product.asStateFlow()

    private val _productInfo = MutableStateFlow<DjiProductInfo?>(null)
    val productInfo: StateFlow<DjiProductInfo?> = _productInfo.asStateFlow()

    private val _telemetry = MutableStateFlow<TelemetrySnapshot?>(null)
    val telemetry: StateFlow<TelemetrySnapshot?> = _telemetry.asStateFlow()

    private val _camera = MutableStateFlow(CameraState.IDLE)
    val cameraState: StateFlow<CameraState> = _camera.asStateFlow()

    private val _gimbal = MutableStateFlow<GimbalSnapshot?>(null)
    val gimbalState: StateFlow<GimbalSnapshot?> = _gimbal.asStateFlow()

    private val _rtk = MutableStateFlow<RtkSnapshot?>(null)
    val rtkState: StateFlow<RtkSnapshot?> = _rtk.asStateFlow()

    private val _error = MutableStateFlow<AircraftError?>(null)
    val lastError: StateFlow<AircraftError?> = _error.asStateFlow()

    private val collectJob = scope.launch {
        launch { bridge.lifecycle.collect { s -> _lifecycle.value = DjiSdkLifecycle(DjiMapping.mapSdkState(s)) } }
        launch { bridge.connection.collect { s -> _connection.value = DjiMapping.mapConnectionState(s) } }
        launch { bridge.product.collect { p -> _product.value = DjiMapping.mapProduct(p).takeIf { it != DjiProduct.UNKNOWN } } }
        launch { bridge.productInfo.collect { i -> _productInfo.value = DjiMapping.mapProductInfo(i, generation) } }
        launch { bridge.telemetry.collect { t -> _telemetry.value = t?.let { DjiMapping.mapTelemetry(it) } } }
        launch { bridge.cameraState.collect { c -> c?.let { _camera.value = DjiMapping.mapCameraState(it) } } }
        launch { bridge.gimbalState.collect { g -> _gimbal.value = g?.let { DjiMapping.mapGimbal(it) } } }
        launch { bridge.rtkState.collect { r -> _rtk.value = r?.let { DjiMapping.mapRtk(it) } } }
        launch { bridge.lastError.collect { e -> _error.value = DjiMapping.mapError(e) } }
    }

    /** Initializes and registers the SDK with the host [Context]. */
    suspend fun initialize(context: Context?): Result<Unit> =
        context?.let { bridge.initialize(it) }
            ?: Result.failure(AircraftError.REGISTRATION_REQUIRED)

    /** Starts listening for product connection. */
    suspend fun connect(): Result<Unit> = bridge.connect()

    suspend fun disconnect() = bridge.disconnect()

    /** Cancels the collectors and releases SDK resources. */
    fun dispose() {
        collectJob.cancel()
        bridge.dispose()
    }
}