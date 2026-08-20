package com.map2drone.m2d.aircraft

import com.map2drone.m2d.flight.AircraftCommand
import com.map2drone.m2d.rtk.RtkSnapshot
import kotlinx.coroutines.flow.Flow

/** Which platform backs an [AircraftAdapter]. */
enum class AircraftType {
    DJI,
    SIMULATOR,
    FUTURE,
}

/** GNSS fix quality. */
enum class GpsStatus {
    NONE,
    SEARCH,
    FIXED,
    RTK_FIXED,
}

/** Position + attitude + battery snapshot pushed by the aircraft. */
data class TelemetrySnapshot(
    val timestampMs: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeMslMeters: Double,
    val altitudeAglMeters: Double? = null,
    val headingDeg: Double,
    val groundSpeedMps: Double,
    val batteryPercent: Double,
    val gpsStatus: GpsStatus,
    val rtk: RtkSnapshot,
    val isArmed: Boolean,
    val mode: String,
)

/** Coarse aircraft lifecycle state. */
enum class AircraftState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ARMED,
    TAKING_OFF,
    FLYING,
    RTH,
    LANDING,
    LANDED,
    FAULT,
}

/** Asynchronous aircraft notifications. */
sealed interface AircraftEvent {
    data class ConnectionChanged(val connected: Boolean) : AircraftEvent
    data class ModeChanged(val mode: String) : AircraftEvent
    data class StateChanged(val state: AircraftState) : AircraftEvent
    data class Warning(val code: String, val message: String) : AircraftEvent
    data class Error(val code: String, val message: String) : AircraftEvent
}

/**
 * SDK-agnostic aircraft interface. DJI (MSDK), the Simulator and future
 * platforms implement this interface; the engines never know which platform
 * backs them.
 */
interface AircraftAdapter {
    val type: AircraftType

    /** Declared capabilities of this platform (SDK-agnostic, vendor-free). */
    val capabilities: AircraftCapabilities
        get() = AircraftCapabilities.NONE

    suspend fun connect(): Result<Unit>
    suspend fun disconnect()

    val telemetry: Flow<TelemetrySnapshot>
    val events: Flow<AircraftEvent>

    suspend fun command(cmd: AircraftCommand): Result<Unit>
    fun supports(cmd: AircraftCommand): Boolean
}