package com.map2drone.m2d.mission

/** Asynchronous mission notifications. */
sealed interface MissionEvent {
    data class PhaseChanged(val from: MissionPhase, val to: MissionPhase) : MissionEvent
    data class WaypointEntered(val waypointIndex: Int) : MissionEvent
    data class PhotoCapture(val photoIndex: Int, val success: Boolean) : MissionEvent
    data class Warning(val code: String, val message: String) : MissionEvent
    data class Aborted(val reason: String) : MissionEvent
    data class Completed(val waypointCount: Int) : MissionEvent
}