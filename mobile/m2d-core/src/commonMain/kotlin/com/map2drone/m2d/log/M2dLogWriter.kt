package com.map2drone.m2d.log

import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.flight.FlightCommand
import com.map2drone.m2d.mission.MissionPhase
import com.map2drone.m2d.rtk.RtkStatus
import com.map2drone.m2d.safety.SafetyState
import com.map2drone.m2d.format.Hashing

/**
 * ``.m2dlog`` writer: header + records + footer with body_sha256. Ties every
 * flight to the exact mission version (session_id / lineage_id /
 * mission_version / payload_sha256). Big-endian, checksummed, versioned.
 */
class M2dLogWriter(
    val sessionId: ByteArray,
    val lineageId: ByteArray,
    val missionVersion: Int,
    payloadSha256: ByteArray,
    val startedAtMs: Long,
    val samplePeriodMs: Int,
) {
    init {
        require(sessionId.size == 16) { "session_id must be 16 bytes" }
        require(lineageId.size == 16) { "lineage_id must be 16 bytes" }
        require(payloadSha256.size == 32) { "payload_sha256 must be 32 bytes" }
    }

    private val payloadSha256 = payloadSha256.copyOf()
    private val body = ByteArrayBuilder(8192)
    private var recordCountInternal = 0
    private var recordHeaderPos = -1

    init {
        writeHeader()
    }

    val recordCount: Int get() = recordCountInternal

    fun writeTelemetry(snapshot: TelemetrySnapshot, dtMs: Long) {
        startRecord(M2dLogCodes.TAG_TEL, dtMs)
        body.writeF64(snapshot.latitude)
        body.writeF64(snapshot.longitude)
        body.writeF64(snapshot.altitudeMslMeters)
        body.writeF64(snapshot.headingDeg)
        body.writeF64(snapshot.groundSpeedMps)
        body.writeU16((snapshot.batteryPercent * 100.0).toInt().coerceIn(0, 10000))
        body.writeByte(snapshot.gpsStatus.ordinal)
        body.writeByte(snapshot.rtk.status.ordinal)
        body.writeByte(if (snapshot.isArmed) 1 else 0)
        body.writeBytes(ByteArray(3)) // reserved, keeps TEL fixed at 48 B
        endRecord()
    }

    fun writeWaypointEntered(index: Int, dtMs: Long) {
        startRecord(M2dLogCodes.TAG_WAYPOINT_ENTER, dtMs)
        body.writeU32(index)
        endRecord()
    }

    fun writePhoto(photoIndex: Int, success: Boolean, dtMs: Long) {
        startRecord(M2dLogCodes.TAG_PHOTO, dtMs)
        body.writeU32(photoIndex)
        body.writeByte(if (success) 1 else 0)
        endRecord()
    }

    fun writeState(
        phase: MissionPhase,
        safety: SafetyState,
        gps: GpsStatus,
        rtk: RtkStatus,
        armed: Boolean,
        dtMs: Long,
    ) {
        startRecord(M2dLogCodes.TAG_STATE, dtMs)
        body.writeByte(phase.ordinal)
        body.writeByte(safety.ordinal)
        body.writeByte(gps.ordinal)
        body.writeByte(rtk.ordinal)
        body.writeByte(if (armed) 1 else 0)
        endRecord()
    }

    fun writeCommand(flight: FlightCommand, success: Boolean, dtMs: Long) {
        startRecord(M2dLogCodes.TAG_CMD, dtMs)
        body.writeU16(M2dLogCodes.commandCode(flight))
        body.writeByte(if (success) 1 else 0)
        endRecord()
    }

    fun writeEvent(code: Int, message: String, dtMs: Long) {
        startRecord(M2dLogCodes.TAG_EVENT, dtMs)
        body.writeU16(code)
        body.writeBytes(message.encodeToByteArray())
        endRecord()
    }

    /** Aircraft platform metadata, written once at session start (Fase 13B). */
    fun writePlatform(platform: PlatformMetadata, dtMs: Long) {
        startRecord(M2dLogCodes.TAG_PLATFORM, dtMs)
        body.writeBytes(platform.generation.encodeToByteArray())
        body.writeByte(0)
        body.writeBytes((platform.model ?: "").encodeToByteArray())
        body.writeByte(0)
        body.writeBytes((platform.firmwareVersion ?: "").encodeToByteArray())
        body.writeByte(0)
        endRecord()
    }

    /** Finish the log: append footer and return the complete bytes. */
    fun finish(): ByteArray {
        val bodyBytes = body.toByteArray()
        val footer = ByteArrayBuilder(36)
        footer.writeU32(recordCountInternal)
        footer.writeBytes(Hashing.sha256(bodyBytes))
        return bodyBytes + footer.toByteArray()
    }

    private fun writeHeader() {
        body.writeBytes(M2dLogCodes.MAGIC.encodeToByteArray())
        body.writeU16(M2dLogCodes.FORMAT_VERSION)
        body.writeBytes(sessionId)
        body.writeBytes(lineageId)
        body.writeU32(missionVersion)
        body.writeBytes(payloadSha256)
        body.writeU64(startedAtMs)
        body.writeU16(samplePeriodMs)
        body.writeBytes(ByteArray(7)) // reserved header bytes
    }

    private fun startRecord(tag: Int, dtMs: Long) {
        recordHeaderPos = body.size
        body.writeByte(tag)
        body.writeU16(0) // placeholder length, patched at endRecord
        body.writeU32(dtMs.toInt())
    }

    private fun endRecord() {
        val payloadLength = body.size - recordHeaderPos - 3
        body.patchU16At(recordHeaderPos + 1, payloadLength)
        recordCountInternal++
    }
}