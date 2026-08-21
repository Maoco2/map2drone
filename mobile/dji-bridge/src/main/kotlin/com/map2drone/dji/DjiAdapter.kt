package com.map2drone.dji

import com.map2drone.m2d.aircraft.AircraftAdapter
import com.map2drone.m2d.aircraft.AircraftCapabilities
import com.map2drone.m2d.aircraft.AircraftEvent
import com.map2drone.m2d.aircraft.AircraftState
import com.map2drone.m2d.aircraft.AircraftType
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.flight.AircraftCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * DJI aircraft adapter that normalizes a [DjiSdkRuntime] into the internal
 * [AircraftAdapter] contract. The domain (m2d-core) only sees [AircraftAdapter]
 * — never DJI types.
 *
 * Fase 13B scope: SDK lifecycle, connection, product detection, capabilities,
 * normalized telemetry and error reporting. Flight control (waypoints, virtual
 * stick, takeoff/land) is intentionally NOT implemented yet — [command] always
 * fails with [AircraftError.NOT_IMPLEMENTED].
 */
class DjiAdapter(
    private val runtime: DjiSdkRuntime,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : AircraftAdapter {

    override val type: AircraftType = AircraftType.DJI

    /** Capabilities of the connected product (NONE while unconnected/unknown). */
    override val capabilities: AircraftCapabilities
        get() = runtime.product.value?.capabilities() ?: AircraftCapabilities.NONE

    override val telemetry: Flow<TelemetrySnapshot> = runtime.telemetry.filterNotNull()

    private val _events = MutableSharedFlow<AircraftEvent>(extraBufferCapacity = 64)
    override val events: Flow<AircraftEvent> = _events.asSharedFlow()

    private val eventJob = scope.launch {
        launch {
            runtime.connection.collect { state ->
                emit(AircraftEvent.ConnectionChanged(state == AircraftState.CONNECTED))
                emit(AircraftEvent.StateChanged(state))
            }
        }
        launch {
            runtime.lastError.filterNotNull().collect { error ->
                emit(AircraftEvent.Error(error.code, error.message ?: "DJI error"))
            }
        }
        launch {
            runtime.lifecycle.collect { lc ->
                if (lc.phase == DjiSdkPhase.ERROR) {
                    emit(AircraftEvent.Error("SDK_${lc.phase.name}", lc.message ?: "SDK failed"))
                }
            }
        }
    }

    /** Connects only when the SDK is READY and the app registration succeeded. */
    override suspend fun connect(): Result<Unit> {
        if (runtime.lifecycle.value.phase != DjiSdkPhase.READY) {
            return Result.failure(runtime.lastError.value ?: AircraftError.SDK_UNAVAILABLE)
        }
        return runtime.connect()
    }

    override suspend fun disconnect() {
        runtime.disconnect()
        emit(AircraftEvent.ConnectionChanged(false))
        emit(AircraftEvent.StateChanged(AircraftState.DISCONNECTED))
    }

    /** Flight control is out of scope for the Fase 13B wiring. */
    override suspend fun command(cmd: AircraftCommand): Result<Unit> =
        Result.failure(AircraftError.NOT_IMPLEMENTED)

    override fun supports(cmd: AircraftCommand): Boolean = false

    /** Cancels the internal event collectors. */
    fun dispose() {
        eventJob.cancel()
    }

    private fun emit(event: AircraftEvent) {
        _events.tryEmit(event)
    }
}