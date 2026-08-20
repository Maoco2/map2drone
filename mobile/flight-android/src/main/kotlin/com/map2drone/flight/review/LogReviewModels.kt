package com.map2drone.flight.review

import com.map2drone.m2d.log.FlightLog

/** Integrity of a ``.m2dlog`` after opening it. */
enum class LogIntegrity {
    VALID,
    CHECKSUM_ERROR,
    READ_ERROR,
    UNSUPPORTED_VERSION,
}

/** One lightweight timeline entry (no telemetry dump, no 3D, no GIS). */
data class LogTimelineItem(
    val dtMs: Long,
    val label: String,
    val detail: String,
)

/** Light session-review view derived from the validated ``.m2dlog``. */
data class LogReviewSummary(
    val integrity: LogIntegrity,
    val error: String? = null,
    val log: FlightLog? = null,
    val durationMs: Long? = null,
    val waypointsEntered: Int = 0,
    val photosCaptured: Int = 0,
    val safetyEvents: Int = 0,
    val commands: Int = 0,
    val stateEvents: Int = 0,
    val timeline: List<LogTimelineItem> = emptyList(),
)