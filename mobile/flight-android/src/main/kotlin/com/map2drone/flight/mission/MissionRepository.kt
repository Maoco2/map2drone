package com.map2drone.flight.mission

import com.map2drone.m2d.format.M2dReadResult
import com.map2drone.m2d.format.M2dReader
import com.map2drone.m2d.mission.MissionDocument

/**
 * Opens and validates raw ``.m2d`` text. Checksum/format validation happens in
 * [M2dReader] (m2d-core); this is a thin consumer — the mobile is NOT a source
 * of truth for the mission.
 */
object MissionRepository {

    fun open(raw: String): Result<MissionDocument> =
        when (val result = M2dReader.read(raw)) {
            is M2dReadResult.Success -> MissionDocument.fromEnvelope(result.envelope)
            is M2dReadResult.Invalid -> Result.failure(
                IllegalArgumentException("m2d rejected: ${result.reason}"),
            )
        }
}