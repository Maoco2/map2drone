package com.map2drone.dji

import com.map2drone.m2d.aircraft.AircraftCapabilities

/**
 * Normalized, SDK-agnostic DJI product identity. Each entry encodes the exact
 * SDK generation the product requires and the [AircraftCapabilities] that are
 * confirmed by official DJI documentation. Capabilities are conservative:
 * nothing is assumed, and anything not officially confirmed stays disabled.
 */
enum class DjiProduct(
    val displayName: String,
    val sdkGeneration: DjiSdkGeneration,
) {
    AIR_2S("DJI Air 2S", DjiSdkGeneration.V4),
    MAVIC_3E("DJI Mavic 3E", DjiSdkGeneration.V5),
    MAVIC_3T("DJI Mavic 3T", DjiSdkGeneration.V5),
    MAVIC_3M("DJI Mavic 3M", DjiSdkGeneration.V5),
    MATRICE_30("DJI Matrice 30", DjiSdkGeneration.V5),
    MATRICE_300_RTK("DJI Matrice 300 RTK", DjiSdkGeneration.V5),
    MATRICE_350_RTK("DJI Matrice 350 RTK", DjiSdkGeneration.V5),
    MINI_3_PRO("DJI Mini 3 Pro", DjiSdkGeneration.V5),
    MINI_4_PRO("DJI Mini 4 Pro", DjiSdkGeneration.V5),
    UNKNOWN("Unknown DJI product", DjiSdkGeneration.V5),
    ;

    /**
     * Conservative capability declaration for this product.
     *
     * Only features confirmed by official DJI documentation are enabled:
     * - Air 2S (MSDK V4): Waypoint Mission 1.0 is explicitly NOT supported
     *   (DJI API reference). Virtual stick is NOT assumed because DJI has not
     *   documented it as supported on the Air 2S.
     * - Modern V5 products: waypoint missions (KMZ/WPML) and virtual stick
     *   (including advanced mode) are documented capabilities.
     */
    fun capabilities(): AircraftCapabilities = when (this) {
        AIR_2S -> AircraftCapabilities(
            supportsMissionExecution = false,
            supportsVirtualStick = false,
            supportsRtk = false,
            supportsBaseStation = false,
            supportsTimeIntervalCapture = true,
            supportsDistanceIntervalCapture = false,
            supportsGimbalControl = true,
            supportsVideo = true,
            maxWaypointCount = null,
            maxMissionDistanceM = null,
        )

        MAVIC_3E, MAVIC_3T, MAVIC_3M, MATRICE_30, MATRICE_300_RTK, MATRICE_350_RTK,
        MINI_3_PRO, MINI_4_PRO -> AircraftCapabilities(
            supportsMissionExecution = true,
            supportsVirtualStick = true,
            supportsRtk = false,
            supportsBaseStation = false,
            supportsTimeIntervalCapture = true,
            supportsDistanceIntervalCapture = false,
            supportsGimbalControl = true,
            supportsVideo = true,
            maxWaypointCount = null,
            maxMissionDistanceM = null,
        )

        UNKNOWN -> AircraftCapabilities.NONE
    }
}