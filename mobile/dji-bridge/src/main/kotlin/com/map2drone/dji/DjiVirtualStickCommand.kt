package com.map2drone.dji

/**
 * Fase 13C-C — normalized virtual-stick command types. No DJI classes: these
 * mirror the MSDK V4 `dji.common.flightcontroller.virtualstick.*` values so the
 * domain (session, envelope, scripts) is deterministic and testable on the JVM.
 *
 * Safety invariant (approved 13C-C): `(0,0,0,0)` is NEVER called "neutral". It
 * is the explicit `ZERO_VELOCITY_COMMAND` and only means "hold" when the modes
 * are VELOCITY / ANGULAR_VELOCITY / VELOCITY — the ONLY configuration this
 * phase is allowed to stream with. Any other mode combination must be rejected
 * by the session before a single command is sent.
 */

/** Mirrors `RollPitchControlMode` (VELOCITY / ANGLE). */
enum class DjiVirtualStickRollPitchMode {
    VELOCITY,
    ANGLE,
}

/** Mirrors `YawControlMode` (ANGULAR_VELOCITY / ANGLE). */
enum class DjiVirtualStickYawMode {
    ANGULAR_VELOCITY,
    ANGLE,
}

/** Mirrors `VerticalControlMode` (VELOCITY / POSITION). */
enum class DjiVirtualStickVerticalMode {
    VELOCITY,
    POSITION,
}

/** Mirrors `FlightCoordinateSystem` (GROUND / BODY). */
enum class DjiVirtualStickCoordinateSystem {
    GROUND,
    BODY,
}

/** The four virtual-stick modes applied before any command is emitted. */
data class DjiVirtualStickModes(
    val rollPitch: DjiVirtualStickRollPitchMode = DjiVirtualStickRollPitchMode.VELOCITY,
    val yaw: DjiVirtualStickYawMode = DjiVirtualStickYawMode.ANGULAR_VELOCITY,
    val vertical: DjiVirtualStickVerticalMode = DjiVirtualStickVerticalMode.VELOCITY,
    val coordinateSystem: DjiVirtualStickCoordinateSystem = DjiVirtualStickCoordinateSystem.GROUND,
) {
    companion object {
        /**
         * The only modes 13C-C is allowed to stream with: under these modes
         * `(0,0,0,0)` is a real hold (`ZERO_VELOCITY_COMMAND`) and the envelope
         * clamps velocities. The session refuses any other combination.
         */
        val VELOCITY_CONTROL = DjiVirtualStickModes()
    }
}

/**
 * One virtual-stick setpoint, mirroring `FlightControlData(pitch, roll, yaw,
 * verticalThrottle)`. Meaning of each field depends on [DjiVirtualStickModes]:
 * VELOCITY = m/s, ANGLE = degrees, ANGULAR_VELOCITY = deg/s, POSITION = meters.
 */
data class DjiVirtualStickCommand(
    val pitch: Float,
    val roll: Float,
    val yaw: Float,
    val verticalThrottle: Float,
) {
    companion object {
        /**
         * The explicit hold command for VELOCITY_CONTROL modes. Never named
         * "neutral": it is zero VELOCITY on every axis.
         */
        val ZERO_VELOCITY_COMMAND = DjiVirtualStickCommand(0f, 0f, 0f, 0f)
    }
}

/** Timing + envelope limits for a command stream (13C-C §3.1–3.5). */
data class DjiVirtualStickCommandConfig(
    val modes: DjiVirtualStickModes = DjiVirtualStickModes.VELOCITY_CONTROL,
    /** Send frequency (DJI requires 5–25 Hz; default 10 Hz = 100 ms period). */
    val sendRateHz: Int = 10,
    /** Per-command wait for the DJI callback before counting a failure. */
    val commandTimeoutMs: Long = 500,
    /** Max time since the last ACCEPTED command before EMERGENCY. */
    val heartbeatTimeoutMs: Long = 600,
    /** Consecutive rejected/timeout commands before EMERGENCY. */
    val maxConsecutiveFailures: Int = 3,
    /** Envelope: horizontal velocity clamp (m/s) when VELOCITY. */
    val maxHorizontalSpeedMps: Float = 3f,
    /** Envelope: vertical velocity clamp (m/s) when VELOCITY. */
    val maxVerticalSpeedMps: Float = 1f,
    /** Envelope: yaw rate clamp (deg/s) when ANGULAR_VELOCITY. */
    val maxYawRateDegPerSec: Float = 30f,
    /** Envelope: pitch/roll angle clamp (degrees) when ANGLE. */
    val maxPitchRollAngleDeg: Float = 10f,
) {
    /** Period between sends. */
    val sendPeriodMs: Long get() = 1000L / sendRateHz

    companion object {
        /**
         * Fase 13C-D — reduced envelope for the controlled hover (plan §4):
         * horizontal ≤ 0.5 m/s, vertical ≤ 0.3 m/s, yaw ≤ 15 °/s, and only two
         * consecutive failures tolerated before EMERGENCY. Same modes/timing as
         * the default (VELOCITY_CONTROL, 10 Hz, 500/600 ms).
         */
        val MOVEMENT = DjiVirtualStickCommandConfig(
            maxHorizontalSpeedMps = 0.5f,
            maxVerticalSpeedMps = 0.3f,
            maxYawRateDegPerSec = 15f,
            maxConsecutiveFailures = 2,
        )
    }
}

/** Normalized outcome of one low-level `sendVirtualStickFlightControlData`. */
data class DjiStubVirtualStickCommandResult(
    /** Sequence number assigned by the session; -1 when unassigned. */
    val sequence: Int = -1,
    /** True when the FC accepted the command (DJI callback error == null). */
    val accepted: Boolean = false,
    /** Exact DJI error code; null on success. */
    val djiErrorCode: Int? = null,
    /** Exact DJI error description; null on success. */
    val djiErrorDescription: String? = null,
    /** True when the envelope clamped the command before it was sent. */
    val clamped: Boolean = false,
    /** Normalized (post-clamp) values actually sent; null when the bridge replied. */
    val pitch: Float? = null,
    val roll: Float? = null,
    val yaw: Float? = null,
    val verticalThrottle: Float? = null,
)

/**
 * Fase 13C-C §3.2 — pure envelope that clamps every command BEFORE the bridge
 * ever sees it. The bridge never observes an out-of-limit value. Clamping only
 * applies in the velocity modes (VELOCITY / ANGULAR_VELOCITY / VELOCITY); the
 * safety-critical `ZERO_VELOCITY_COMMAND` is always within limits.
 */
object DjiVirtualStickEnvelope {

    fun clamp(config: DjiVirtualStickCommandConfig, command: DjiVirtualStickCommand): DjiVirtualStickCommand {
        val rp = config.modes.rollPitch
        val yaw = config.modes.yaw
        val vert = config.modes.vertical
        return DjiVirtualStickCommand(
            pitch = when (rp) {
                DjiVirtualStickRollPitchMode.VELOCITY -> clamp(command.pitch, config.maxHorizontalSpeedMps)
                DjiVirtualStickRollPitchMode.ANGLE -> clamp(command.pitch, config.maxPitchRollAngleDeg)
            },
            roll = when (rp) {
                DjiVirtualStickRollPitchMode.VELOCITY -> clamp(command.roll, config.maxHorizontalSpeedMps)
                DjiVirtualStickRollPitchMode.ANGLE -> clamp(command.roll, config.maxPitchRollAngleDeg)
            },
            yaw = when (yaw) {
                DjiVirtualStickYawMode.ANGULAR_VELOCITY -> clamp(command.yaw, config.maxYawRateDegPerSec)
                DjiVirtualStickYawMode.ANGLE -> clamp(command.yaw, 180f)
            },
            verticalThrottle = when (vert) {
                DjiVirtualStickVerticalMode.VELOCITY -> clamp(command.verticalThrottle, config.maxVerticalSpeedMps)
                DjiVirtualStickVerticalMode.POSITION -> command.verticalThrottle
            },
        )
    }

    private fun clamp(value: Float, limit: Float): Float = when {
        value > limit -> limit
        value < -limit -> -limit
        else -> value
    }
}

/**
 * Fase 13C-C §5 (Fase B, P1) — fixed command scripts. Executed ONLY with motors
 * off and after explicit approval for the physical test; the session defaults to
 * a heartbeat-only source so no non-zero setpoint is ever sent before a later
 * test authorizes it.
 */
object DjiVirtualStickScripts {

    /**
     * 13C-C-P1 "motors off" acceptance script (~18 s, GROUND + VELOCITY): starts
     * with a ZERO hold, then tests ONE axis at a time, returning to
     * [DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND] between every non-zero
     * setpoint, and ends on ZERO. Validates ONLY that the FC accepts the command
     * stream (motors off → no movement).
     */
    val P1_MOTORS_OFF: List<ScriptSegment> = listOf(
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND),
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand(pitch = 1.0f, roll = 0f, yaw = 0f, verticalThrottle = 0f)),
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND),
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand(pitch = 0f, roll = -1.0f, yaw = 0f, verticalThrottle = 0f)),
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND),
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand(pitch = 0f, roll = 0f, yaw = 15.0f, verticalThrottle = 0f)),
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND),
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand(pitch = 0f, roll = 0f, yaw = 0f, verticalThrottle = 0.5f)),
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND),
    )

    /**
     * Fase 13C-D-P1 — controlled hover + minimal movement script (~20 s,
     * GROUND + VELOCITY, one axis at a time, ZERO between every setpoint).
     * Impulses of ±0.5 m/s (1 s) and yaw ±15 °/s (1 s), always returning to
     * [DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND]. Vertical is NOT included
     * (deferred to D-2). Motors ARMED and airborne; requires the movement guard.
     */
    val HOVER_MOVEMENT_MINIMAL: List<ScriptSegment> = listOf(
        ScriptSegment(durationMs = 3000, command = DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND),
        ScriptSegment(durationMs = 1000, command = DjiVirtualStickCommand(pitch = 0.5f, roll = 0f, yaw = 0f, verticalThrottle = 0f)),
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND),
        ScriptSegment(durationMs = 1000, command = DjiVirtualStickCommand(pitch = -0.5f, roll = 0f, yaw = 0f, verticalThrottle = 0f)),
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND),
        ScriptSegment(durationMs = 1000, command = DjiVirtualStickCommand(pitch = 0f, roll = 0.5f, yaw = 0f, verticalThrottle = 0f)),
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND),
        ScriptSegment(durationMs = 1000, command = DjiVirtualStickCommand(pitch = 0f, roll = -0.5f, yaw = 0f, verticalThrottle = 0f)),
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND),
        ScriptSegment(durationMs = 1000, command = DjiVirtualStickCommand(pitch = 0f, roll = 0f, yaw = 15.0f, verticalThrottle = 0f)),
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND),
        ScriptSegment(durationMs = 1000, command = DjiVirtualStickCommand(pitch = 0f, roll = 0f, yaw = -15.0f, verticalThrottle = 0f)),
        ScriptSegment(durationMs = 2000, command = DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND),
    )
}

/** One fixed-duration segment of a [DjiVirtualStickScripts] script. */
data class ScriptSegment(
    val durationMs: Long,
    val command: DjiVirtualStickCommand,
)