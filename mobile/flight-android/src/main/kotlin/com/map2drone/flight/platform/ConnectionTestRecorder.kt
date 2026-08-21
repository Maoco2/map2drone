package com.map2drone.flight.platform

import com.map2drone.dji.bridge.DjiStubVirtualStickState
import com.map2drone.flight.session.LogSink
import com.map2drone.m2d.log.M2dLogWriter
import com.map2drone.m2d.log.PlatformMetadata
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

/**
 * Fase 13B-HW — records a diagnostic ``.m2dlog`` of the DJI CONNECTION TEST:
 * a `TAG_PLATFORM` record (generation/model/firmware), throttled `TAG_TEL`
 * telemetry samples and `TAG_EVENT` records for SDK phase, connection
 * (including disconnect/reconnect), product and normalized errors.
 *
 * Pure state machine over [ConnectionTestUiState] with no Android/DJI
 * dependencies, so it is deterministically unit-testable on the JVM. The
 * produced file is a valid ``.m2dlog`` readable by [com.map2drone.m2d.log.M2dLogReader].
 */
class ConnectionTestRecorder(
    private val metadata: () -> PlatformMetadata?,
    private val logSink: LogSink,
    private val clock: () -> Long = System::currentTimeMillis,
    private val samplePeriodMs: Long = 1000,
) {
    private var writer: M2dLogWriter? = null
    private var startedAt = 0L
    private var prevPhase: String? = null
    private var prevConnection: String? = null
    private var prevError: String? = null
    private var prevCapabilityProbe: String? = null
    private var prevVirtualStick: String? = null
    private var prevVsCommandStatus: String? = null
    private var prevVsCommandReason: String? = null
    private var prevVsCommandSeq: Int = 0
    private var platformLogged = false
    private var lastTelemetryAt = -1L

    /** Opens a new diagnostic session. */
    fun start() {
        if (writer != null) return
        startedAt = clock()
        val random = SecureRandom()
        val sessionId = ByteArray(16) { random.nextInt(256).toByte() }
        writer = M2dLogWriter(
            sessionId = sessionId,
            lineageId = "dji-diagnostic!!".encodeToByteArray(),
            missionVersion = 0,
            payloadSha256 = MessageDigest.getInstance("SHA-256")
                .digest("map2drone-dji-diagnostic".encodeToByteArray()),
            startedAtMs = startedAt,
            samplePeriodMs = samplePeriodMs.toInt(),
        )
        metadata()?.let { writePlatformIfNeeded(it) }
    }

    /** Feeds a snapshot of the connection test; records transitions and samples. */
    fun onState(s: ConnectionTestUiState) {
        val w = writer ?: return
        metadata()?.let { writePlatformIfNeeded(it) }
        val dt = clock() - startedAt
        if (s.phaseLabel != prevPhase) {
            w.writeEvent(EVENT_SDK_PHASE, "sdk:${s.phaseLabel}", dt)
            prevPhase = s.phaseLabel
        }
        if (s.connectionLabel != prevConnection) {
            w.writeEvent(EVENT_CONNECTION, "connection:${s.connectionLabel}", dt)
            prevConnection = s.connectionLabel
        }
        if (s.lastError != null && s.lastError != prevError) {
            w.writeEvent(EVENT_ERROR, "error:${s.lastError}", dt)
            prevError = s.lastError
        }
        if (s.capabilityProbe.isNotEmpty()) {
            val key = s.capabilityProbe.joinToString(";") {
                "${it.capability.name}=${it.status.name}/${it.source.name}"
            }
            if (key != prevCapabilityProbe) {
                w.writeEvent(EVENT_CAPABILITY_PROBE, "capprobe:$key", dt)
                prevCapabilityProbe = key
            }
        }
        val vs = s.virtualStick
        if (vs.lastAction != null) {
            val key = "${vs.lastAction}|${vs.lastOutcome}|${vs.lastErrorCode}|${vs.anomaly}|${vs.rollbackPerformed}"
            if (key != prevVirtualStick) {
                val code = when (vs.lastAction) {
                    "CHECK" -> EVENT_VS_AVAILABILITY
                    "ENABLE" -> EVENT_VS_ENABLE
                    else -> EVENT_VS_DISABLE
                }
                w.writeEvent(code, vsEventMessage(vs), dt)
                prevVirtualStick = key
            }
        }
        val vc = s.virtualStickCommand
        val statusChanged = vc.status != prevVsCommandStatus
        if (statusChanged) {
            when (vc.status) {
                "CONFIGURING" -> w.writeEvent(
                    EVENT_VS_STREAM_START,
                    "vs:start:modes=${vc.modes ?: "-"}",
                    dt,
                )
                "STREAMING" -> w.writeEvent(
                    EVENT_VS_CONFIG,
                    "vs:config:modes=${vc.modes ?: "-"}",
                    dt,
                )
                "EMERGENCY", "IDLE" -> if (vc.lastReason != null) {
                    val code = if (vc.lastReason == "PILOT_OVERRIDE") {
                        EVENT_VS_PILOT_OVERRIDE
                    } else {
                        EVENT_VS_WATCHDOG
                    }
                    w.writeEvent(
                        code,
                        "vs:end:reason=${vc.lastReason}:state=${vc.status}:" +
                            "disable=${vc.disableConfirmed ?: "-"}:anomaly=${vc.anomaly ?: "-"}",
                        dt,
                    )
                }
            }
            prevVsCommandStatus = vc.status
            prevVsCommandReason = vc.lastReason
        } else if (vc.lastReason != null && vc.lastReason != prevVsCommandReason) {
            val code = if (vc.lastReason == "PILOT_OVERRIDE") {
                EVENT_VS_PILOT_OVERRIDE
            } else {
                EVENT_VS_WATCHDOG
            }
            w.writeEvent(
                code,
                "vs:end:reason=${vc.lastReason}:state=${vc.status}:" +
                    "disable=${vc.disableConfirmed ?: "-"}:anomaly=${vc.anomaly ?: "-"}",
                dt,
            )
            prevVsCommandReason = vc.lastReason
        }
        if (vc.sequence > prevVsCommandSeq) {
            w.writeEvent(
                EVENT_VS_COMMAND,
                "vs:cmd:seq=${vc.sequence}:outcome=${vc.lastOutcome ?: "-"}:" +
                    "p=${fmt(vc.lastPitch)}:r=${fmt(vc.lastRoll)}:y=${fmt(vc.lastYaw)}:" +
                    "v=${fmt(vc.lastVerticalThrottle)}:clamped=${vc.lastClamped}:" +
                    "code=${vc.lastErrorCode ?: "-"}:desc=${vc.lastErrorDescription ?: "-"}",
                dt,
            )
            prevVsCommandSeq = vc.sequence
        }
        val t = s.telemetry
        if (t != null && dt - lastTelemetryAt >= samplePeriodMs) {
            w.writeTelemetry(t, dt)
            lastTelemetryAt = dt
        }
    }

    /** Closes the session, saves the file and returns its path (null if never started). */
    fun stop(): String? {
        val w = writer ?: return null
        writer = null
        val bytes = w.finish()
        return logSink.save("dji-diag_${startedAt}.m2dlog", bytes)
    }

    private fun writePlatformIfNeeded(m: PlatformMetadata) {
        if (platformLogged) return
        writer?.writePlatform(m, clock() - startedAt)
        platformLogged = true
    }

    /** Compact virtual-stick event message with the before/after precondition snapshots. */
    private fun vsEventMessage(vs: VirtualStickUiState): String =
        "vs:${vs.lastAction}:${vs.lastOutcome}:" +
            "before=${snapshotString(vs.before)}:" +
            "after=${snapshotString(vs.after)}:" +
            "code=${vs.lastErrorCode ?: "-"}:desc=${vs.lastErrorDescription ?: "-"}:" +
            "anomaly=${vs.anomaly ?: "-"}:rollback=${vs.rollbackPerformed}"

    /** Renders a precondition snapshot as a flat, secret-free string. */
    private fun snapshotString(s: DjiStubVirtualStickState?): String {
        if (s == null) return "disconnected"
        return "rc=${s.rcConnected}:mode=${s.flightMode ?: "-"}:armed=${s.isArmed}:flying=${s.isFlying}:" +
            "gps=${s.gpsStatus.name}:sats=${s.satelliteCount ?: "-"}:home=${s.homePointSet}:" +
            "avail=${s.available ?: "-"}:enabled=${s.enabled ?: "-"}:adv=${s.advancedEnabled ?: "-"}:" +
            "rp=${s.rollPitchControlMode ?: "-"}:yaw=${s.yawControlMode ?: "-"}:" +
            "vert=${s.verticalControlMode ?: "-"}:coord=${s.coordinateSystem ?: "-"}"
    }

    /** Renders a nullable float as a compact string for command events. */
    private fun fmt(v: Float?): String = v?.let { String.format(Locale.US, "%.2f", it) } ?: "-"

    companion object {
        const val EVENT_SDK_PHASE = 0x2010
        const val EVENT_CONNECTION = 0x2011
        const val EVENT_PRODUCT = 0x2012
        const val EVENT_ERROR = 0x2013
        const val EVENT_HOME = 0x2014
        const val EVENT_CAPABILITY_PROBE = 0x2015
        const val EVENT_VS_AVAILABILITY = 0x2016
        const val EVENT_VS_ENABLE = 0x2017
        const val EVENT_VS_DISABLE = 0x2018
        const val EVENT_VS_STREAM_START = 0x2019
        const val EVENT_VS_COMMAND = 0x201A
        const val EVENT_VS_WATCHDOG = 0x201B
        const val EVENT_VS_CONFIG = 0x201C
        const val EVENT_VS_PILOT_OVERRIDE = 0x201D
    }
}