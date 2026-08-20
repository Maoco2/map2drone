package com.map2drone.flight.session

import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.flight.CommandOutcome
import com.map2drone.m2d.geometry.Coordinate
import com.map2drone.m2d.mission.MissionPhase
import com.map2drone.m2d.safety.SafetyAction
import com.map2drone.m2d.safety.SafetyState

/** Coarse display mapping derived from the single source of truth: [MissionPhase]. */
enum class DisplayPhase {
    IDLE,
    LOADED,
    READY,
    RUNNING,
    PAUSED,
    COMPLETE,
    ABORTED,
}

fun MissionPhase.toDisplayPhase(): DisplayPhase = when (this) {
    MissionPhase.IDLE -> DisplayPhase.IDLE
    MissionPhase.LOADED, MissionPhase.PREFLIGHT -> DisplayPhase.LOADED
    MissionPhase.READY -> DisplayPhase.READY
    MissionPhase.TAKEOFF, MissionPhase.ACTIVE, MissionPhase.TRANSIT,
    MissionPhase.TURN, MissionPhase.PHOTO, MissionPhase.LANDING -> DisplayPhase.RUNNING
    MissionPhase.PAUSE -> DisplayPhase.PAUSED
    MissionPhase.COMPLETE -> DisplayPhase.COMPLETE
    MissionPhase.ABORTED -> DisplayPhase.ABORTED
}

/**
 * Read-only snapshot of a running flight session. Values are derived from the
 * m2d-core engines (MissionEngine / SafetyEngine / SimulatorAdapter); the UI
 * only renders them.
 */
data class SessionUiState(
    val phase: MissionPhase = MissionPhase.LOADED,
    val displayPhase: DisplayPhase = DisplayPhase.LOADED,
    val telemetry: TelemetrySnapshot? = null,
    val safetyState: SafetyState = SafetyState.NOMINAL,
    val safetyAction: SafetyAction = SafetyAction.NONE,
    val safetyMessages: List<String> = emptyList(),
    val progressPercent: Double = 0.0,
    val distanceFlownMeters: Double = 0.0,
    val distanceRemainingMeters: Double = 0.0,
    val etaSeconds: Double? = null,
    val currentWaypointIndex: Int? = null,
    val nextWaypointIndex: Int? = null,
    val waypointsEntered: Int = 0,
    val photosCaptured: Int = 0,
    val aircraftPosition: Coordinate? = null,
    val headingDeg: Double? = null,
    val lastOutcome: CommandOutcome? = null,
    val running: Boolean = false,
    val logRecordCount: Int = 0,
    val ended: Boolean = false,
    val summary: FlightSummary? = null,
)

/** Final flight summary shown after the mission completes or aborts. */
data class FlightSummary(
    val completed: Boolean,
    val aborted: Boolean,
    val durationMs: Long,
    val distanceFlownMeters: Double,
    val photosCaptured: Int,
    val finalBatteryPercent: Double,
    val safetyEvents: List<String>,
    val logSaved: String?,
    val reason: String? = null,
)