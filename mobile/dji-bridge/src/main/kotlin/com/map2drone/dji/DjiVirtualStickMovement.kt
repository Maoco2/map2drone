package com.map2drone.dji

import com.map2drone.dji.bridge.DjiStubGpsStatus
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fase 13C-D — pure movement-safety primitives for the controlled hover test.
 * No DJI classes, no Android, no hardware: the guard is a deterministic function
 * over a normalized [DjiStubMovementState], so D-0 (simulated) and D-1 (real
 * hardware) share the exact same safety logic, only the data source differs.
 *
 * The guard is evaluated EVERY tick BEFORE a command is sent. Any abort verdict
 * stops the stream immediately (ZERO hold + Disable VS); it never allows the
 * loop to continue silently.
 */

/** Geofence + telemetry limits for the 13C-D controlled hover (plan §4). */
data class DjiVirtualStickMovementConfig(
    /** Minimum allowed altitude relative to takeoff (m). */
    val minAltitudeMeters: Double = 1.0,
    /** Maximum allowed altitude relative to takeoff (m). */
    val maxAltitudeMeters: Double = 3.0,
    /** Maximum horizontal distance from the home point (m). */
    val maxRadiusMeters: Double = 3.0,
    /** Maximum ground speed measured by telemetry (m/s). */
    val maxGroundSpeedMps: Double = 1.0,
    /** Minimum satellite count for a valid fix. */
    val minSatellites: Int = 8,
    /** Max age of the last telemetry sample before declaring a telemetry gap. */
    val telemetryTimeoutMs: Long = 1_000,
)

/**
 * Normalized movement snapshot consumed by the guard. Produced by the platform
 * from the bridge telemetry + home point; `receivedAtMs` is the timestamp of the
 * telemetry sample (used for gap detection).
 */
data class DjiStubMovementState(
    val latitude: Double,
    val longitude: Double,
    val altitudeMslMeters: Double,
    val groundSpeedMps: Double,
    val gpsStatus: DjiStubGpsStatus,
    val satelliteCount: Int?,
    val homeLatitude: Double? = null,
    val homeLongitude: Double? = null,
    /** Takeoff/home altitude (MSL) used to derive relative altitude. */
    val homeAltitudeMslMeters: Double? = null,
    /** Timestamp of this telemetry sample (ms, same clock as the session's `now`). */
    val receivedAtMs: Long,
)

/** Movement-guard abort reason markers (13C-D §5.6). */
object DjiVirtualStickMovementAbort {
    const val TELEMETRY_GAP = "TELEMETRY_GAP"
    const val GNSS_DEGRADED = "GNSS_DEGRADED"
    const val NO_HOME_POINT = "NO_HOME_POINT"
    const val RADIUS_EXCEEDED = "RADIUS_EXCEEDED"
    const val ALTITUDE_OUT_OF_BAND = "ALTITUDE_OUT_OF_BAND"
    const val GROUND_SPEED_EXCEEDED = "GROUND_SPEED_EXCEEDED"
    const val RC_DISCONNECTED = "RC_DISCONNECTED"
}

/** Verdict of [DjiVirtualStickMovementGuard]. */
sealed interface DjiVirtualStickMovementVerdict {
    /** Movement is allowed for this tick. */
    object Allow : DjiVirtualStickMovementVerdict

    /** Movement must stop; [reason] is one of [DjiVirtualStickMovementAbort]. */
    data class Abort(val reason: String) : DjiVirtualStickMovementVerdict
}

/**
 * Fase 13C-D §4/§5 — pure movement-safety guard. Evaluated before every command.
 * Order of checks (fail-fast):
 *   1. telemetry present + fresh (telemetry gap)
 *   2. GNSS fix + satellites (degraded)
 *   3. home point known (radius + altitude reference)
 *   4. radius within limits
 *   5. relative altitude within band (only when home altitude is known)
 *   6. ground speed within limit
 */
object DjiVirtualStickMovementGuard {

    fun evaluate(
        config: DjiVirtualStickMovementConfig,
        state: DjiStubMovementState?,
        nowMs: Long,
    ): DjiVirtualStickMovementVerdict {
        if (state == null) return DjiVirtualStickMovementVerdict.Abort(DjiVirtualStickMovementAbort.TELEMETRY_GAP)
        if (nowMs - state.receivedAtMs > config.telemetryTimeoutMs) {
            return DjiVirtualStickMovementVerdict.Abort(DjiVirtualStickMovementAbort.TELEMETRY_GAP)
        }
        if (state.gpsStatus != DjiStubGpsStatus.FIXED || (state.satelliteCount ?: 0) < config.minSatellites) {
            return DjiVirtualStickMovementVerdict.Abort(DjiVirtualStickMovementAbort.GNSS_DEGRADED)
        }
        val homeLat = state.homeLatitude ?: return DjiVirtualStickMovementVerdict.Abort(DjiVirtualStickMovementAbort.NO_HOME_POINT)
        val homeLon = state.homeLongitude ?: return DjiVirtualStickMovementVerdict.Abort(DjiVirtualStickMovementAbort.NO_HOME_POINT)
        val distance = haversineMeters(state.latitude, state.longitude, homeLat, homeLon)
        if (distance > config.maxRadiusMeters) {
            return DjiVirtualStickMovementVerdict.Abort(DjiVirtualStickMovementAbort.RADIUS_EXCEEDED)
        }
        val relativeAltitude = state.homeAltitudeMslMeters?.let { state.altitudeMslMeters - it }
        if (relativeAltitude != null && (relativeAltitude < config.minAltitudeMeters || relativeAltitude > config.maxAltitudeMeters)) {
            return DjiVirtualStickMovementVerdict.Abort(DjiVirtualStickMovementAbort.ALTITUDE_OUT_OF_BAND)
        }
        if (state.groundSpeedMps > config.maxGroundSpeedMps) {
            return DjiVirtualStickMovementVerdict.Abort(DjiVirtualStickMovementAbort.GROUND_SPEED_EXCEEDED)
        }
        return DjiVirtualStickMovementVerdict.Allow
    }

    /** Great-circle distance between two WGS-84 coordinates, in meters. */
    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadiusM = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * earthRadiusM * asin(sqrt(a))
    }
}
