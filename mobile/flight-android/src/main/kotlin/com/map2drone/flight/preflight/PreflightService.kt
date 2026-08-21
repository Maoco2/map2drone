package com.map2drone.flight.preflight

import com.map2drone.flight.library.MissionIntegrity
import com.map2drone.m2d.aircraft.AircraftAdapter
import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.mission.MissionDocument
import com.map2drone.m2d.rtk.RtkSnapshot
import com.map2drone.m2d.rtk.RtkStatus
import com.map2drone.m2d.safety.SafetyContext
import com.map2drone.m2d.safety.SafetyEngine
import com.map2drone.m2d.safety.SafetyState

/**
 * Preflight decision service. All rules live HERE (domain), never in Compose.
 * It consumes the existing engines/adapters: integrity from [MissionIntegrity],
 * aircraft from [AircraftAdapter] (SimulatorAdapter today, DJI in Fase 13) and
 * the authoritative gate from [SafetyEngine].
 */
class PreflightService {

    suspend fun evaluate(
        integrity: MissionIntegrity,
        document: MissionDocument,
        aircraft: AircraftAdapter,
        telemetry: TelemetrySnapshot? = null,
        rtk: RtkSnapshot? = null,
        allowsMissionExecution: Boolean = true,
    ): PreflightResult {
        val checks = mutableListOf<PreflightCheck>()
        checks += missionCheck(integrity)
        checks += missionExecutionCheck(allowsMissionExecution)
        checks += waypointsCheck(document)
        checks += aircraftCheck(aircraft, document)
        checks += batteryCheck(telemetry)
        checks += gpsCheck(telemetry)
        checks += positionCheck(telemetry)
        checks += homeCheck(document)
        checks += rtkCheck(aircraft, rtk ?: telemetry?.rtk)
        checks += safetyCheck(document, telemetry)

        val canStart = checks.none { it.status.isBlocking() }
        val warnings = checks.filter { it.status == CheckStatus.WARNING }.map { it.message }
        return PreflightResult(checks = checks, canStart = canStart, warnings = warnings)
    }

    private fun missionCheck(integrity: MissionIntegrity): PreflightCheck {
        val ok = integrity == MissionIntegrity.VALID
        return PreflightCheck(
            id = "mission",
            title = "Mission",
            status = if (ok) CheckStatus.PASS else CheckStatus.FAIL,
            message = if (ok) "Format, version and checksum valid" else "Mission integrity: $integrity",
        )
    }

    /** Fase 13B: real mission execution is not enabled on DJI builds (read-only wiring). */
    private fun missionExecutionCheck(allows: Boolean): PreflightCheck =
        if (allows) {
            PreflightCheck("mission-execution", "Mission execution", CheckStatus.PASS, "Allowed on this platform")
        } else {
            PreflightCheck(
                "mission-execution",
                "Mission execution",
                CheckStatus.FAIL,
                "REAL_MISSION_EXECUTION_NOT_ENABLED — DJI wiring is read-only in Fase 13B",
            )
        }

    private fun waypointsCheck(document: MissionDocument): PreflightCheck =
        PreflightCheck(
            id = "waypoints",
            title = "Waypoints",
            status = if (document.waypoints.isNotEmpty()) CheckStatus.PASS else CheckStatus.FAIL,
            message = if (document.waypoints.isNotEmpty()) {
                "${document.waypoints.size} waypoints"
            } else {
                "Mission has no waypoints"
            },
        )

    private suspend fun aircraftCheck(aircraft: AircraftAdapter, document: MissionDocument): PreflightCheck {
        val connected = aircraft.connect().isSuccess
        if (!connected) {
            return PreflightCheck("aircraft", "Aircraft", CheckStatus.FAIL, "Aircraft unavailable")
        }
        val caps = aircraft.capabilities
        if (!caps.supportsMissionExecution) {
            return PreflightCheck(
                "aircraft",
                "Aircraft",
                CheckStatus.FAIL,
                "Aircraft cannot execute missions (${aircraft.type.name})",
            )
        }
        val maxWaypoints = caps.maxWaypointCount
        val withinLimit = maxWaypoints == null || document.waypoints.size <= maxWaypoints
        return PreflightCheck(
            id = "aircraft",
            title = "Aircraft",
            status = if (withinLimit) CheckStatus.PASS else CheckStatus.FAIL,
            message = if (withinLimit) {
                "${aircraft.type.name} connected and compatible"
            } else {
                "Waypoints exceed aircraft limit ($maxWaypoints)"
            },
        )
    }

    private fun batteryCheck(telemetry: TelemetrySnapshot?): PreflightCheck {
        // Mirrors SafetyEngine.BatteryRule (authoritative): <critical → ABORT,
        // <min → CRITICAL. Both must block START. No duplicated thresholds.
        val battery = telemetry?.batteryPercent
        return when {
            battery == null -> PreflightCheck("battery", "Battery", CheckStatus.WARNING, "No telemetry yet")
            battery < MIN_BATTERY_CRITICAL -> PreflightCheck(
                "battery", "Battery", CheckStatus.FAIL, "Battery critically low ($battery%)",
            )
            battery < MIN_BATTERY -> PreflightCheck(
                "battery", "Battery", CheckStatus.FAIL, "Battery below safety minimum ($battery%)",
            )
            else -> PreflightCheck("battery", "Battery", CheckStatus.PASS, "Battery ${battery.toInt()}%")
        }
    }

    private fun gpsCheck(telemetry: TelemetrySnapshot?): PreflightCheck {
        val gps = telemetry?.gpsStatus
        return when (gps) {
            GpsStatus.RTK_FIXED, GpsStatus.FIXED -> PreflightCheck("gps", "GPS", CheckStatus.PASS, "GPS fix available")
            GpsStatus.SEARCH -> PreflightCheck("gps", "GPS", CheckStatus.WARNING, "GPS searching")
            else -> PreflightCheck("gps", "GPS", CheckStatus.FAIL, "No GPS fix")
        }
    }

    private fun positionCheck(telemetry: TelemetrySnapshot?): PreflightCheck {
        val position = telemetry?.let { it.latitude to it.longitude }
        return when {
            position == null -> PreflightCheck("position", "Position", CheckStatus.WARNING, "No position yet")
            position.first in -90.0..90.0 && position.second in -180.0..180.0 &&
                (position.first != 0.0 || position.second != 0.0) ->
                PreflightCheck("position", "Position", CheckStatus.PASS, "Position valid")
            else -> PreflightCheck("position", "Position", CheckStatus.FAIL, "Invalid position")
        }
    }

    private fun homeCheck(document: MissionDocument): PreflightCheck {
        val home = document.waypoints.firstOrNull()?.toCoordinate()
        return PreflightCheck(
            id = "home",
            title = "Home point",
            status = if (home != null) CheckStatus.PASS else CheckStatus.FAIL,
            message = if (home != null) "Home = waypoint 0" else "No home point",
        )
    }

    private fun rtkCheck(aircraft: AircraftAdapter, rtk: RtkSnapshot?): PreflightCheck {
        if (!aircraft.capabilities.supportsRtk) {
            return PreflightCheck("rtk", "RTK", CheckStatus.NOT_APPLICABLE, "RTK not required")
        }
        val status = rtk?.status ?: RtkStatus.NONE
        return when (status) {
            RtkStatus.RTK_FIXED -> PreflightCheck("rtk", "RTK", CheckStatus.PASS, "RTK fixed")
            else -> PreflightCheck("rtk", "RTK", CheckStatus.WARNING, "RTK not fixed ($status)")
        }
    }

    private fun safetyCheck(document: MissionDocument, telemetry: TelemetrySnapshot?): PreflightCheck {
        if (telemetry == null) {
            return PreflightCheck("safety", "Safety", CheckStatus.WARNING, "Waiting for telemetry")
        }
        val engine = SafetyEngine(
            SafetyContext(home = document.waypoints.firstOrNull()?.toCoordinate()),
        ).addDefaultRules()
        val decision = engine.evaluate(telemetry)
        val ok = decision.state != SafetyState.ABORT && decision.state != SafetyState.CRITICAL
        return PreflightCheck(
            id = "safety",
            title = "Safety",
            status = if (ok) CheckStatus.PASS else CheckStatus.FAIL,
            message = if (ok) "Safety nominal" else "Safety ${decision.state} (${decision.triggeredBy.joinToString("; ") { it.message }})",
        )
    }

    private companion object {
        // Same thresholds the SafetyEngine uses by default (no reimplementation).
        const val MIN_BATTERY = 15.0
        const val MIN_BATTERY_CRITICAL = 10.0
    }
}