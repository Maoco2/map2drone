package com.map2drone.m2d.format

import kotlinx.serialization.json.Json

/** Result of reading + validating a ``.m2d`` envelope. */
sealed interface M2dReadResult {
    data class Success(val envelope: M2dEnvelope) : M2dReadResult
    data class Invalid(val reason: String) : M2dReadResult
}

/**
 * Opens and validates a ``.m2d`` envelope. On any mismatch (format,
 * ``format_version``, ``sha256``) the file is REJECTED without mutation.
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
            return M2dReadResult.Invalid("cannot parse envelope: ${e.message}")
        }
        return read(envelope)
    }

    fun read(envelope: M2dEnvelope): M2dReadResult {
        if (envelope.format != M2dConstants.FORMAT) {
            return M2dReadResult.Invalid("format '${envelope.format}' != '${M2dConstants.FORMAT}'")
        }
        if (envelope.formatVersion != M2dConstants.FORMAT_VERSION) {
            return M2dReadResult.Invalid("format_version '${envelope.formatVersion}' is not supported")
        }
        if (envelope.mission.version < 1) {
            return M2dReadResult.Invalid("mission_version must be >= 1")
        }
        val expected = envelope.sha256
        val actual = M2dPayload(envelope.payload).sha256
        if (expected != actual) {
            return M2dReadResult.Invalid("sha256 mismatch: envelope declares $expected, payload yields $actual")
        }
        return M2dReadResult.Success(envelope)
    }
}