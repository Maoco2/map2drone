package com.map2drone.flight.library

import com.map2drone.m2d.format.M2dReadResult
import com.map2drone.m2d.format.M2dReader

/**
 * Integrity of a stored mission. An invalid mission is kept in the library for
 * identification but can NEVER reach Preflight or START.
 */
enum class MissionIntegrity {
    VALID,
    INVALID,
    UNSUPPORTED_VERSION,
    CHECKSUM_ERROR,
    READ_ERROR,
}

/** Classifies raw ``.m2d`` text using the canonical [M2dReader] (no reimplementation). */
fun classifyIntegrity(raw: String): MissionIntegrity = when (val result = M2dReader.read(raw)) {
    is M2dReadResult.Success -> MissionIntegrity.VALID
    is M2dReadResult.Invalid -> classifyInvalidReason(result.reason)
}

internal fun classifyInvalidReason(reason: String): MissionIntegrity = when {
    reason.contains("format_version") && reason.contains("not supported") -> MissionIntegrity.UNSUPPORTED_VERSION
    reason.contains("sha256 mismatch") -> MissionIntegrity.CHECKSUM_ERROR
    reason.contains("cannot parse") -> MissionIntegrity.READ_ERROR
    else -> MissionIntegrity.INVALID
}