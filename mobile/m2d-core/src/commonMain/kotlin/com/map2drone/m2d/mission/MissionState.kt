package com.map2drone.m2d.mission

/** Mission lifecycle / sub-state phases (contract doc section E). */
enum class MissionPhase {
    IDLE,
    LOADED,
    READY,
    PREFLIGHT,
    TAKEOFF,
    ACTIVE,
    TRANSIT,
    TURN,
    PHOTO,
    PAUSE,
    LANDING,
    COMPLETE,
    ABORTED,
}

/** Interpretation-only mission progress state (no recomputation). */
data class MissionState(
    val phase: MissionPhase,
    val currentWaypointIndex: Int? = null,
    val nextWaypointIndex: Int? = null,
    val progressPercent: Double = 0.0,
    val distanceFlownMeters: Double = 0.0,
    val distanceRemainingMeters: Double = 0.0,
    val etaSeconds: Double? = null,
)