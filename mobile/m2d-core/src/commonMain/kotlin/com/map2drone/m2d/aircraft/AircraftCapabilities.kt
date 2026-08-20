package com.map2drone.m2d.aircraft

/**
 * SDK-agnostic aircraft capability declaration. Real adapters (DJI in Fase 13,
 * others later) declare their actual capabilities; the Flight shell uses this to
 * decide whether a command can be executed without hardcoding any vendor.
 * The defaults are conservative (no capability assumed unless declared).
 */
data class AircraftCapabilities(
    val supportsMissionExecution: Boolean = false,
    val supportsVirtualStick: Boolean = false,
    val supportsRtk: Boolean = false,
    val supportsBaseStation: Boolean = false,
    val supportsTimeIntervalCapture: Boolean = false,
    val supportsDistanceIntervalCapture: Boolean = false,
    val supportsGimbalControl: Boolean = false,
    val supportsVideo: Boolean = false,
    val maxWaypointCount: Int? = null,
    val maxMissionDistanceM: Double? = null,
) {
    companion object {
        /** No capabilities at all (unknown / unconnected platform). */
        val NONE = AircraftCapabilities()

        /** Full simulation capability (the SimulatorAdapter can do everything). */
        val SIMULATOR = AircraftCapabilities(
            supportsMissionExecution = true,
            supportsVirtualStick = true,
            supportsRtk = true,
            supportsBaseStation = true,
            supportsTimeIntervalCapture = true,
            supportsDistanceIntervalCapture = true,
            supportsGimbalControl = true,
            supportsVideo = true,
            maxWaypointCount = null,
            maxMissionDistanceM = null,
        )
    }
}