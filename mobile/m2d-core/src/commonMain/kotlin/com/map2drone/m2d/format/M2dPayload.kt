package com.map2drone.m2d.format

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * UUIDv5 (RFC 4122, SHA-1, DNS_URL namespace) in pure Kotlin — matches the
 * backend ``uuid.uuid5(uuid.NAMESPACE_URL, name)`` derivation.
 */
internal object UuidV5 {
    private val NAMESPACE_URL = byteArrayOf(
        0x6b.toByte(), 0xa7.toByte(), 0xb8.toByte(), 0x11.toByte(), 0x9d.toByte(), 0xad.toByte(), 0x11.toByte(), 0xd1.toByte(),
        0x80.toByte(), 0xb4.toByte(), 0x00.toByte(), 0xc0.toByte(), 0x4f.toByte(), 0xd4.toByte(), 0x30.toByte(), 0xc8.toByte(),
    )

    fun uuid5(name: String): String {
        val digest = Hashing.sha1(NAMESPACE_URL + name.encodeToByteArray())
        digest[6] = ((digest[6].toInt() and 0x0F) or 0x50).toByte()
        digest[8] = ((digest[8].toInt() and 0x3F) or 0x80).toByte()
        val hex = digest.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
    }
}

/** A validated canonical payload (the ``payload`` block of an envelope). */
class M2dPayload(val element: JsonElement) {
    val sha256: String get() = CanonicalJson.sha256Hex(element)
    fun toCanonicalString(): String = CanonicalJson.stringify(element)

    /** Stable lineage identity, mirroring the backend ``lineage_id_for``. */
    fun lineageId(): String {
        if (element is JsonObject) {
            val missionId = element["mission_id"]?.jsonPrimitive?.contentOrNull
            if (!missionId.isNullOrBlank()) return missionId
            val anchor = element["created_at"]?.jsonPrimitive?.contentOrNull
                ?: element["name"]?.jsonPrimitive?.contentOrNull
            if (!anchor.isNullOrBlank()) return UuidV5.uuid5("map2drone.m2d://$anchor")
        }
        return UuidV5.uuid5("map2drone.m2d://$sha256")
    }
}