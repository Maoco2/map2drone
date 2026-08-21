package com.map2drone.flight.review

import com.map2drone.m2d.log.FlightRecord
import com.map2drone.m2d.log.M2dLogCodes
import com.map2drone.m2d.log.M2dLogReader
import com.map2drone.m2d.log.M2dLogResult
import com.map2drone.m2d.mission.MissionPhase
import com.map2drone.m2d.safety.SafetyState

/**
 * Session/Log review. Uses the canonical [M2dLogReader] to open and validate a
 * ``.m2dlog``; derives a light timeline from the records WITHOUT reinterpreting
 * telemetry. No 3D reproduction nor GIS analysis.
 */
object LogReviewService {

    fun review(bytes: ByteArray): LogReviewSummary = when (val result = M2dLogReader.read(bytes)) {
        is M2dLogResult.Success -> summarize(result.log)
        is M2dLogResult.Invalid -> {
            val integrity = classify(result.reason)
            LogReviewSummary(integrity = integrity, error = result.reason)
        }
    }

    private fun summarize(log: com.map2drone.m2d.log.FlightLog): LogReviewSummary {
        val records = log.records
        val timeline = records.mapNotNull { it.toTimelineItem() }
        val safetyStates = records.filterIsInstance<FlightRecord.State>()
            .count { it.safetyState != SafetyState.NOMINAL.ordinal }
        val safetyEvents = records.filterIsInstance<FlightRecord.Event>().count { it.message != "[reserved tag]" }
        return LogReviewSummary(
            integrity = LogIntegrity.VALID,
            log = log,
            durationMs = records.lastOrNull()?.dtMs,
            waypointsEntered = records.count { it is FlightRecord.WaypointEntered },
            photosCaptured = records.count { it is FlightRecord.Photo && it.success },
            safetyEvents = safetyStates + safetyEvents,
            commands = records.count { it is FlightRecord.Command },
            stateEvents = records.count { it is FlightRecord.State },
            timeline = timeline,
        )
    }

    private fun FlightRecord.toTimelineItem(): LogTimelineItem? = when (this) {
        is FlightRecord.State -> LogTimelineItem(
            dtMs = dtMs,
            label = "State",
            detail = "phase=${MissionPhase.entries.getOrNull(missionPhase)?.name ?: missionPhase}, " +
                "safety=${SafetyState.entries.getOrNull(safetyState)?.name ?: safetyState}, armed=$armed",
        )
        is FlightRecord.WaypointEntered -> LogTimelineItem(dtMs, "Waypoint", "entered waypoint ${index + 1}")
        is FlightRecord.Photo -> LogTimelineItem(
            dtMs,
            "Photo",
            if (success) "captured ${photoIndex + 1}" else "capture failed ${photoIndex + 1}",
        )
        is FlightRecord.Command -> LogTimelineItem(dtMs, "Command", commandName(code) + if (success) "" else " (rejected)")
        is FlightRecord.Event -> LogTimelineItem(dtMs, "Event", message)
        is FlightRecord.Platform -> LogTimelineItem(
            dtMs,
            "Platform",
            "generation=$generation" + (model?.let { ", model=$it" } ?: "") +
                (firmwareVersion?.let { ", firmware=$it" } ?: ""),
        )
        is FlightRecord.Telemetry -> null
    }

    private fun commandName(code: Int): String = when (code) {
        M2dLogCodes.CMD_GOTO -> "GOTO"
        M2dLogCodes.CMD_SET_SPEED -> "SET_SPEED"
        M2dLogCodes.CMD_SET_HEADING -> "SET_HEADING"
        M2dLogCodes.CMD_TAKE_OFF -> "TAKE_OFF"
        M2dLogCodes.CMD_LAND -> "LAND"
        M2dLogCodes.CMD_RTL -> "RTL"
        M2dLogCodes.CMD_PAUSE -> "PAUSE"
        M2dLogCodes.CMD_RESUME -> "RESUME"
        M2dLogCodes.CMD_HOVER -> "HOVER"
        M2dLogCodes.CMD_CAMERA_START_INTERVAL -> "CAM_START_INTERVAL"
        M2dLogCodes.CMD_CAMERA_START_DISTANCE -> "CAM_START_DISTANCE"
        M2dLogCodes.CMD_CAMERA_STOP -> "CAM_STOP"
        M2dLogCodes.CMD_CAMERA_TRIGGER -> "CAM_TRIGGER"
        M2dLogCodes.CMD_GIMBAL_SET_PITCH -> "GIMBAL_PITCH"
        M2dLogCodes.CMD_GIMBAL_SET_YAW -> "GIMBAL_YAW"
        M2dLogCodes.CMD_GIMBAL_SET_MODE -> "GIMBAL_MODE"
        else -> "CMD 0x${code.toString(16)}"
    }

    private fun classify(reason: String): LogIntegrity = when {
        reason.contains("unsupported format_version") -> LogIntegrity.UNSUPPORTED_VERSION
        reason.contains("sha256 mismatch") || reason.contains("record_count mismatch") -> LogIntegrity.CHECKSUM_ERROR
        else -> LogIntegrity.READ_ERROR
    }
}