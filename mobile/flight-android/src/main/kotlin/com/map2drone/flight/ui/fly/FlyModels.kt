package com.map2drone.flight.ui.fly

import com.map2drone.flight.library.MissionSummary
import com.map2drone.flight.live.AircraftLiveState
import com.map2drone.flight.ui.components.gnssLabel
import com.map2drone.m2d.geometry.Coordinate

/** Fase 14D — Fly operation states. Only NO_MISSION / PREPARED activate now. */
enum class FlyStatus {
    NO_MISSION,
    PREPARED,
    READY,
    RUNNING,
    PAUSED,
    COMPLETED,
    ABORTED,
}

/** Fase 14D/14E — Fly screen state, derived from the selected mission + live state. */
data class FlyState(
    val mission: MissionSummary? = null,
    val gnss: String? = null,
    val rcConnected: Boolean? = null,
    val batteryPercent: Double? = null,
    val groundSpeedMps: Double? = null,
    val headingDeg: Double? = null,
    val altitudeMeters: Double? = null,
    val aircraftPosition: Coordinate? = null,
    val cameraDetected: Boolean? = null,
    val cameraMode: String? = null,
    val cameraShooting: Boolean? = null,
    val storagePercent: Double? = null,
    val gimbalPitchDeg: Double? = null,
)

/**
 * Fase 14E — combines the selected mission and the SDK-agnostic live state into
 * the Fly state. No DJI dependency; when hardware returns, only the adapter
 * `DjiV4 → AircraftLiveState` is needed.
 */
fun combineFlyState(mission: MissionSummary?, live: AircraftLiveState): FlyState = FlyState(
    mission = mission,
    gnss = live.gnssStatus?.let(::gnssLabel),
    rcConnected = live.rcConnected,
    batteryPercent = live.batteryPercent,
    groundSpeedMps = live.groundSpeedMps,
    headingDeg = live.headingDeg,
    altitudeMeters = live.altitudeMeters,
    aircraftPosition = live.position,
    cameraDetected = live.cameraDetected,
    cameraMode = live.cameraMode,
    cameraShooting = live.cameraShooting,
    storagePercent = live.storageRemainingPercent,
    gimbalPitchDeg = live.gimbalPitchDeg,
)

fun flyStatus(mission: MissionSummary?): FlyStatus =
    if (mission == null) FlyStatus.NO_MISSION else FlyStatus.PREPARED

/** Controls are only actionable while the mission engine is running/paused. */
fun canControl(status: FlyStatus): Boolean =
    status == FlyStatus.RUNNING || status == FlyStatus.PAUSED

/** Operator-facing status label (no internal names). */
fun statusLabel(status: FlyStatus): String = when (status) {
    FlyStatus.NO_MISSION -> "Sin misión"
    FlyStatus.PREPARED -> "Preparada"
    FlyStatus.READY -> "Lista"
    FlyStatus.RUNNING -> "En vuelo"
    FlyStatus.PAUSED -> "En pausa"
    FlyStatus.COMPLETED -> "Completada"
    FlyStatus.ABORTED -> "Abortada"
}
