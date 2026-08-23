package com.map2drone.m2d.format

import kotlinx.serialization.json.Json

/** Why an envelope was rejected — typed so consumers never substring-match. */
enum class M2dInvalidKind {
    PARSE_ERROR,
    FORMAT_MISMATCH,
    UNSUPPORTED_VERSION,
    BAD_MISSION_VERSION,
    EMPTY_LINEAGE,
    CHECKSUM_MISMATCH,
}

/** Result of reading + validating a ``.m2d`` envelope. */
sealed interface M2dReadResult {
    data class Success(val envelope: M2dEnvelope) : M2dReadResult
    data class Invalid(val reason: String, val kind: M2dInvalidKind) : M2dReadResult
}

/**
 * Opens and validates a ``.m2d`` envelope. On any mismatch (format,
 * ``format_version``, identity, ``sha256``) the file is REJECTED without mutation.
 */
object M2dReader {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    fun read(raw: String): M2dReadResult {
        val envelope = try {
            json.decodeFromString<M2dEnvelope>(raw)
        } catch (e: Exception) {
            return M2dReadResult.Invalid("cannot parse envelope: ${e.message}", M2dInvalidKind.PARSE_ERROR)
        }
        return read(envelope)
    }

    fun read(envelope: M2dEnvelope): M2dReadResult {
        if (envelope.format != M2dConstants.FORMAT) {
            return M2dReadResult.Invalid(
                "format '${envelope.format}' != '${M2dConstants.FORMAT}'",
                M2dInvalidKind.FORMAT_MISMATCH,
            )
        }
        if (envelope.formatVersion != M2dConstants.FORMAT_VERSION) {
            return M2dReadResult.Invalid(
                "format_version '${envelope.formatVersion}' is not supported",
                M2dInvalidKind.UNSUPPORTED_VERSION,
            )
        }
        if (envelope.mission.version < 1) {
            return M2dReadResult.Invalid("mission_version must be >= 1", M2dInvalidKind.BAD_MISSION_VERSION)
        }
        // Fase 16C (F9) — the lineage id anchors version chains and dedup;
        // an empty one breaks every writeNewVersion/writeInitial guarantee.
        if (envelope.mission.lineageId.isBlank()) {
            return M2dReadResult.Invalid("lineage_id must not be empty", M2dInvalidKind.EMPTY_LINEAGE)
        }
        val expected = envelope.sha256
        val actual = M2dPayload(envelope.payload).sha256
        if (expected != actual) {
            return M2dReadResult.Invalid(
                "sha256 mismatch: envelope declares $expected, payload yields $actual",
                M2dInvalidKind.CHECKSUM_MISMATCH,
            )
        }
        return M2dReadResult.Success(envelope)
    }
}
