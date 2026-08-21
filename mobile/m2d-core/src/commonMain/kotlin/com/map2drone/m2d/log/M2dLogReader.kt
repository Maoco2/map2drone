package com.map2drone.m2d.log

import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.rtk.RtkSnapshot
import com.map2drone.m2d.rtk.RtkStatus

/** A parsed ``.m2dlog`` record. */
sealed interface FlightRecord {
    val tag: Int
    val dtMs: Long

    data class Telemetry(val snapshot: TelemetrySnapshot, override val dtMs: Long) : FlightRecord {
        override val tag: Int = M2dLogCodes.TAG_TEL
    }

    data class WaypointEntered(val index: Int, override val dtMs: Long) : FlightRecord {
        override val tag: Int = M2dLogCodes.TAG_WAYPOINT_ENTER
    }

    data class Photo(val photoIndex: Int, val success: Boolean, override val dtMs: Long) : FlightRecord {
        override val tag: Int = M2dLogCodes.TAG_PHOTO
    }

    data class State(
        val missionPhase: Int,
        val safetyState: Int,
        val gps: Int,
        val rtk: Int,
        val armed: Boolean,
        override val dtMs: Long,
    ) : FlightRecord {
        override val tag: Int = M2dLogCodes.TAG_STATE
    }

    data class Command(val code: Int, val success: Boolean, override val dtMs: Long) : FlightRecord {
        override val tag: Int = M2dLogCodes.TAG_CMD
    }

    data class Event(val code: Int, val message: String, override val dtMs: Long) : FlightRecord {
        override val tag: Int = M2dLogCodes.TAG_EVENT
    }

    data class Platform(
        val generation: String,
        val model: String?,
        val firmwareVersion: String?,
        override val dtMs: Long,
    ) : FlightRecord {
        override val tag: Int = M2dLogCodes.TAG_PLATFORM
    }
}

/** A fully validated flight log (header + records + footer). */
data class FlightLog(
    val formatVersion: Int,
    val sessionId: ByteArray,
    val lineageId: ByteArray,
    val missionVersion: Int,
    val payloadSha256: ByteArray,
    val startedAtMs: Long,
    val samplePeriodMs: Int,
    val records: List<FlightRecord>,
) {
    val recordCount: Int get() = records.size

    fun sessionIdHex(): String = sessionId.toHex()
    fun lineageIdHex(): String = lineageId.toHex()
    fun payloadSha256Hex(): String = payloadSha256.toHex()

    private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
}

sealed interface M2dLogResult {
    data class Success(val log: FlightLog) : M2dLogResult
    data class Invalid(val reason: String) : M2dLogResult
}

/** Reads and validates a ``.m2dlog`` (checksum + record count). */
object M2dLogReader {
    fun read(bytes: ByteArray): M2dLogResult {
        return try {
            val reader = ByteArrayReader(bytes)
            val magic = reader.readBytes(4).decodeToString()
            if (magic != M2dLogCodes.MAGIC) return M2dLogResult.Invalid("bad magic '$magic'")
            val formatVersion = reader.readU16()
            if (formatVersion != M2dLogCodes.FORMAT_VERSION) {
                return M2dLogResult.Invalid("unsupported format_version $formatVersion")
            }
            val sessionId = reader.readBytes(16)
            val lineageId = reader.readBytes(16)
            val missionVersion = reader.readU32()
            val payloadSha256 = reader.readBytes(32)
            val startedAtMs = reader.readU64()
            val samplePeriodMs = reader.readU16()
            reader.readBytes(7) // reserved header

            val records = mutableListOf<FlightRecord>()
            while (reader.remaining > 36) {
                records += readRecord(reader, startedAtMs)
            }

            // Footer: record_count u32 + body_sha256[32]
            val footerRecordCount = reader.readU32()
            val footerSha256 = reader.readBytes(32)

            if (footerRecordCount != records.size) {
                return M2dLogResult.Invalid("record_count mismatch: footer=$footerRecordCount, parsed=${records.size}")
            }
            val bodyBytes = bytes.copyOfRange(0, bytes.size - 36)
            val actual = com.map2drone.m2d.format.Hashing.sha256(bodyBytes)
            if (!footerSha256.contentEquals(actual)) {
                return M2dLogResult.Invalid("body_sha256 mismatch")
            }

            M2dLogResult.Success(
                FlightLog(
                    formatVersion = formatVersion,
                    sessionId = sessionId,
                    lineageId = lineageId,
                    missionVersion = missionVersion,
                    payloadSha256 = payloadSha256,
                    startedAtMs = startedAtMs,
                    samplePeriodMs = samplePeriodMs,
                    records = records,
                ),
            )
        } catch (e: Exception) {
            M2dLogResult.Invalid("cannot parse log: ${e.message}")
        }
    }

    private fun readRecord(reader: ByteArrayReader, startedAtMs: Long): FlightRecord {
        val tag = reader.readByte()
        val length = reader.readU16()
        val dtMs = reader.readU32().toLong()
        val payloadEnd = reader.position + length - 4
        val record: FlightRecord = when (tag) {
            M2dLogCodes.TAG_TEL -> {
                val latitude = reader.readF64()
                val longitude = reader.readF64()
                val altitudeMsl = reader.readF64()
                val heading = reader.readF64()
                val speed = reader.readF64()
                val batteryRaw = reader.readU16()
                val gps = reader.readByte()
                val rtk = reader.readByte()
                val armed = reader.readByte() == 1
                reader.readBytes(3) // reserved
                FlightRecord.Telemetry(
                    TelemetrySnapshot(
                        timestampMs = startedAtMs + dtMs,
                        latitude = latitude,
                        longitude = longitude,
                        altitudeMslMeters = altitudeMsl,
                        headingDeg = heading,
                        groundSpeedMps = speed,
                        batteryPercent = batteryRaw / 100.0,
                        gpsStatus = GpsStatus.entries.getOrElse(gps) { GpsStatus.NONE },
                        rtk = rtkSnapshotFromInt(rtk),
                        isArmed = armed,
                        mode = "",
                    ),
                    dtMs,
                )
            }
            M2dLogCodes.TAG_WAYPOINT_ENTER -> FlightRecord.WaypointEntered(reader.readU32(), dtMs)
            M2dLogCodes.TAG_PHOTO -> FlightRecord.Photo(reader.readU32(), reader.readByte() == 1, dtMs)
            M2dLogCodes.TAG_STATE -> FlightRecord.State(
                reader.readByte(),
                reader.readByte(),
                reader.readByte(),
                reader.readByte(),
                reader.readByte() == 1,
                dtMs,
            )
            M2dLogCodes.TAG_CMD -> FlightRecord.Command(reader.readU16(), reader.readByte() == 1, dtMs)
            M2dLogCodes.TAG_EVENT -> {
                val code = reader.readU16()
                val message = reader.readBytes(reader.remaining.coerceAtMost(payloadEnd - reader.position))
                    .decodeToString()
                FlightRecord.Event(code, message, dtMs)
            }
            M2dLogCodes.TAG_PLATFORM -> {
                val generation = reader.readCString()
                val model = reader.readCString()
                val firmware = reader.readCString()
                FlightRecord.Platform(generation, model.ifEmpty { null }, firmware.ifEmpty { null }, dtMs)
            }
            M2dLogCodes.TAG_SAFETY_RESERVED, M2dLogCodes.TAG_RTK_RESERVED -> {
                reader.readBytes(length - 4)
                FlightRecord.Event(tag, "[reserved tag]", dtMs)
            }
            else -> {
                reader.readBytes(length - 4)
                FlightRecord.Event(tag, "[unknown tag]", dtMs)
            }
        }
        // Defensive: advance to the declared payload end.
        val consumed = reader.position
        if (payloadEnd > consumed) reader.readBytes(payloadEnd - consumed)
        return record
    }

    private fun rtkSnapshotFromInt(value: Int): RtkSnapshot =
        RtkSnapshot(RtkStatus.entries.getOrElse(value) { RtkStatus.NONE })
}