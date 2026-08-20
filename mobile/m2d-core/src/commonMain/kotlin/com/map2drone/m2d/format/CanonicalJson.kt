package com.map2drone.m2d.format

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Canonical JSON, byte-identical to the backend contract:
 * ``json.dumps(payload, sort_keys=True, separators=(",", ":"), ensure_ascii=False)``
 * followed by UTF-8 encoding. This is what the ``sha256`` protects.
 */
object CanonicalJson {
    fun stringify(element: JsonElement): String = when (element) {
        is JsonNull -> "null"
        is JsonPrimitive -> if (element.isString) quote(element.content) else element.content
        is JsonObject -> {
            val keys = element.keys.sorted()
            "{" + keys.joinToString(",") { quote(it) + ":" + stringify(element[it]!!) } + "}"
        }
        is JsonArray -> "[" + element.map { stringify(it) }.joinToString(",") + "]"
    }

    fun sha256Hex(element: JsonElement): String = Hashing.sha256Hex(stringify(element).encodeToByteArray())

    private fun quote(s: String): String = buildString(s.length + 2) {
        append('"')
        for (ch in s) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u")
                    append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }
}