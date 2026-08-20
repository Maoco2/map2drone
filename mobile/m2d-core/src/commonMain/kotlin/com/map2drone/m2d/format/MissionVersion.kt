package com.map2drone.m2d.format

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Provenance of a mission version (wire string is tolerant of future values). */
enum class M2dProducer(val wire: String) {
    MAP2DRONE_WEB(M2dConstants.PRODUCER_WEB),
    MAP2DRONE_FLIGHT(M2dConstants.PRODUCER_FLIGHT),
    UNKNOWN("UNKNOWN");

    companion object {
        fun fromWire(value: String?): M2dProducer =
            entries.firstOrNull { it.wire == value } ?: UNKNOWN
    }
}

/**
 * Immutable mission versioning (never overwrite). A modification produces a NEW
 * version: same lineage, ``version + 1``, ``parentVersion`` pointing at the
 * previous one, new ``modifiedAt`` / ``modificationReason``.
 */
@Serializable
data class MissionVersion(
    @SerialName("lineage_id") val lineageId: String,
    val version: Int,
    @SerialName("parent_version") val parentVersion: Int? = null,
    val producer: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("modified_at") val modifiedAt: String? = null,
    @SerialName("modification_reason") val modificationReason: String? = null,
) {
    val producerEnum: M2dProducer get() = M2dProducer.fromWire(producer)
    val isFirstVersion: Boolean get() = version == 1 && parentVersion == null
}