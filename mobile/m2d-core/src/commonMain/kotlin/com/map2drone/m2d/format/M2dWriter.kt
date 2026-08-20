package com.map2drone.m2d.format

import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * Builds and serializes ``.m2d`` envelopes. Version 1 is produced by Web; Flight
 * only creates NEW versions of an existing mission (never overwriting).
 */
object M2dWriter {
    private val json = Json {
        encodeDefaults = true
        explicitNulls = true
        prettyPrint = true
    }

    fun nowUtcIso(): String =
        Clock.System.now().toLocalDateTime(TimeZone.UTC).toString()

    /** First version of a mission (producer = MAP2DRONE_WEB by convention). */
    fun writeInitial(
        payload: JsonElement,
        producer: M2dProducer,
        createdAt: String = nowUtcIso(),
    ): M2dEnvelope {
        val payloadView = M2dPayload(payload)
        return M2dEnvelope(
            format = M2dConstants.FORMAT,
            formatVersion = M2dConstants.FORMAT_VERSION,
            mission = MissionVersion(
                lineageId = payloadView.lineageId(),
                version = 1,
                parentVersion = null,
                producer = producer.wire,
                createdAt = createdAt,
                modifiedAt = null,
                modificationReason = null,
            ),
            payload = payload,
            sha256 = payloadView.sha256,
        )
    }

    /**
     * Next version of an existing mission. The previous envelope is never
     * mutated; lineage is preserved, version increments, parent is linked.
     */
    fun writeNewVersion(
        previous: M2dEnvelope,
        newPayload: JsonElement,
        producer: M2dProducer,
        modificationReason: String,
        modifiedAt: String = nowUtcIso(),
    ): M2dEnvelope {
        val previousMission = previous.mission
        return M2dEnvelope(
            format = previous.format,
            formatVersion = previous.formatVersion,
            mission = MissionVersion(
                lineageId = previousMission.lineageId,
                version = previousMission.version + 1,
                parentVersion = previousMission.version,
                producer = producer.wire,
                createdAt = previousMission.createdAt,
                modifiedAt = modifiedAt,
                modificationReason = modificationReason,
            ),
            payload = newPayload,
            sha256 = M2dPayload(newPayload).sha256,
        )
    }

    fun serialize(envelope: M2dEnvelope): String = json.encodeToString(M2dEnvelope.serializer(), envelope)
}