package com.map2drone.m2d.format

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** The ``.m2d`` envelope: versioned mission metadata + canonical payload + checksum. */
@Serializable
data class M2dEnvelope(
    val format: String,
    @SerialName("format_version") val formatVersion: String,
    val mission: MissionVersion,
    val payload: JsonElement,
    val sha256: String,
) {
    fun filename(): String = M2dConstants.filename(mission.lineageId, mission.version)
}