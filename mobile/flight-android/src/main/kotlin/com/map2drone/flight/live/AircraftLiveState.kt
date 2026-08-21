package com.map2drone.flight.live

import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.geometry.Coordinate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Fase 14E — SDK-agnostic live aircraft state. All fields are optional; null
 * means "unknown" and renders as "—" in the UI (never invented). In 14E no real
 * provider exists (an empty store is wired); the DJI adapter is created later.
 */
data class AircraftLiveState(
    val connected: Boolean? = null,
    val aircraftName: String? = null,
    val rcConnected: Boolean? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitudeMeters: Double? = null,
    val groundSpeedMps: Double? = null,
    val headingDeg: Double? = null,
    val batteryPercent: Double? = null,
    val gnssStatus: GpsStatus? = null,
    val satellites: Int? = null,
    val homePoint: Coordinate? = null,
    val cameraDetected: Boolean? = null,
    val cameraMode: String? = null,
    val cameraShooting: Boolean? = null,
    val storageRemainingPercent: Double? = null,
    val gimbalPitchDeg: Double? = null,
) {
    /** Derived position (null unless both coordinates are present). */
    val position: Coordinate?
        get() = if (latitude != null && longitude != null) Coordinate(latitude, longitude) else null
}

/** Single future source of aircraft state for Home and Fly (SDK-agnostic). */
interface AircraftLiveStateProvider {
    val liveState: StateFlow<AircraftLiveState>
}

/** No provider: emits an empty state (all null → "—"). Never simulates data. */
object EmptyAircraftLiveStateProvider : AircraftLiveStateProvider {
    override val liveState: StateFlow<AircraftLiveState> = MutableStateFlow(AircraftLiveState())
}

/** Mutable store that a future DJI/MSDK adapter can push into. */
class AircraftLiveStateStore : AircraftLiveStateProvider {
    private val _state = MutableStateFlow(AircraftLiveState())
    override val liveState: StateFlow<AircraftLiveState> = _state.asStateFlow()

    fun set(state: AircraftLiveState) {
        _state.value = state
    }
}
