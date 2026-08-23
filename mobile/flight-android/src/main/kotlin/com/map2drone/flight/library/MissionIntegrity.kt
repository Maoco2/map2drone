package com.map2drone.flight.library

import com.map2drone.m2d.format.M2dInvalidKind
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
    // Fase 16C (F11) — classification is driven by the reader's typed reason,
    // never by substring matching over messages.
    is M2dReadResult.Invalid -> classifyInvalidKind(result.kind)
}

internal fun classifyInvalidKind(kind: M2dInvalidKind): MissionIntegrity = when (kind) {
    M2dInvalidKind.UNSUPPORTED_VERSION -> MissionIntegrity.UNSUPPORTED_VERSION
    M2dInvalidKind.CHECKSUM_MISMATCH -> MissionIntegrity.CHECKSUM_ERROR
    M2dInvalidKind.PARSE_ERROR -> MissionIntegrity.READ_ERROR
    M2dInvalidKind.FORMAT_MISMATCH,
    M2dInvalidKind.BAD_MISSION_VERSION,
    M2dInvalidKind.EMPTY_LINEAGE,
    -> MissionIntegrity.INVALID
}
