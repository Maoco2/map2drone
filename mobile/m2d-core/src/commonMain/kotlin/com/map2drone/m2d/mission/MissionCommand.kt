package com.map2drone.m2d.mission

/**
 * Abstract commands emitted by the [MissionEngine]. The MissionEngine never
 * knows any SDK — it only interprets the mission and emits intent. The
 * [FlightController] translates these into concrete SDK-agnostic commands.
 */
sealed interface MissionCommand {
    data class GoToWaypoint(val waypointIndex: Int) : MissionCommand
    data class SetSpeed(val speedMps: Double) : MissionCommand
    data class StartPhotoTime(val intervalSeconds: Double) : MissionCommand
    data class StartPhotoDistance(val spacingMeters: Double) : MissionCommand
    data object StopCapture : MissionCommand
    data class SetGimbal(val pitchDeg: Double) : MissionCommand
    data object Pause : MissionCommand
    data object Resume : MissionCommand
    data object RTH : MissionCommand
    data object Land : MissionCommand
    data object TakeOff : MissionCommand
}