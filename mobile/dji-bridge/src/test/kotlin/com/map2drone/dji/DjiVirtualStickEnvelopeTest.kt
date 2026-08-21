package com.map2drone.dji

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Fase 13C-C §3.2 — the envelope is a pure clamp applied BEFORE the bridge sees
 * a command. It only clamps under the velocity modes; the safety-critical
 * [DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND] is always within limits.
 */
class DjiVirtualStickEnvelopeTest {

    private val config = DjiVirtualStickCommandConfig()

    @Test
    fun `clamps horizontal velocity to the envelope`() {
        val out = DjiVirtualStickEnvelope.clamp(
            config,
            DjiVirtualStickCommand(pitch = 100f, roll = -100f, yaw = 0f, verticalThrottle = 0f),
        )
        assertEquals(3f, out.pitch)
        assertEquals(-3f, out.roll)
    }

    @Test
    fun `clamps vertical velocity to the envelope`() {
        val out = DjiVirtualStickEnvelope.clamp(
            config,
            DjiVirtualStickCommand(pitch = 0f, roll = 0f, yaw = 0f, verticalThrottle = 10f),
        )
        assertEquals(1f, out.verticalThrottle)
    }

    @Test
    fun `clamps yaw angular velocity to the envelope`() {
        val out = DjiVirtualStickEnvelope.clamp(
            config,
            DjiVirtualStickCommand(pitch = 0f, roll = 0f, yaw = 90f, verticalThrottle = 0f),
        )
        assertEquals(30f, out.yaw)
    }

    @Test
    fun `zero velocity command is never clamped`() {
        val out = DjiVirtualStickEnvelope.clamp(config, DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND)
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, out)
    }

    @Test
    fun `within limits is unchanged`() {
        val cmd = DjiVirtualStickCommand(pitch = 1f, roll = -1f, yaw = 15f, verticalThrottle = 0.5f)
        assertEquals(cmd, DjiVirtualStickEnvelope.clamp(config, cmd))
    }

    @Test
    fun `angle mode clamps pitch roll to max angle`() {
        val angleConfig = config.copy(
            modes = DjiVirtualStickModes(rollPitch = DjiVirtualStickRollPitchMode.ANGLE),
        )
        val out = DjiVirtualStickEnvelope.clamp(
            angleConfig,
            DjiVirtualStickCommand(pitch = 45f, roll = -45f, yaw = 0f, verticalThrottle = 0f),
        )
        assertEquals(10f, out.pitch)
        assertEquals(-10f, out.roll)
    }

    @Test
    fun `position vertical mode is not clamped`() {
        val posConfig = config.copy(
            modes = DjiVirtualStickModes(vertical = DjiVirtualStickVerticalMode.POSITION),
        )
        val out = DjiVirtualStickEnvelope.clamp(
            posConfig,
            DjiVirtualStickCommand(pitch = 0f, roll = 0f, yaw = 0f, verticalThrottle = 15f),
        )
        assertEquals(15f, out.verticalThrottle)
    }

    @Test
    fun `p1 script starts and ends with zero velocity and respects limits`() {
        val script = DjiVirtualStickScripts.P1_MOTORS_OFF
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, script.first().command)
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, script.last().command)
        script.forEach { segment ->
            val clamped = DjiVirtualStickEnvelope.clamp(config, segment.command)
            assertEquals(clamped, segment.command, "P1 script is inside the envelope")
        }
        assertTrue(script.any { it.command.pitch > 0f }, "P1 contains a positive pitch setpoint")
        assertTrue(script.any { it.command.yaw > 0f }, "P1 contains a positive yaw setpoint")
        assertTrue(script.any { it.command.roll < 0f }, "P1 contains a negative roll setpoint")
        assertTrue(script.any { it.command.verticalThrottle > 0f }, "P1 contains a positive vertical setpoint")
    }

    @Test
    fun `p1 script returns to zero between every axis`() {
        val commands = DjiVirtualStickScripts.P1_MOTORS_OFF.map { it.command }
        assertEquals(9, commands.size)
        // Axis order: ZERO, PITCH, ZERO, ROLL, ZERO, YAW, ZERO, VERTICAL, ZERO.
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, commands[0])
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, commands[2])
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, commands[4])
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, commands[6])
        assertEquals(DjiVirtualStickCommand.ZERO_VELOCITY_COMMAND, commands[8])
        assertTrue(commands[1].pitch > 0f && commands[1].roll == 0f && commands[1].yaw == 0f && commands[1].verticalThrottle == 0f, "segment 1 = pitch")
        assertTrue(commands[3].roll < 0f && commands[3].pitch == 0f && commands[3].yaw == 0f, "segment 3 = roll")
        assertTrue(commands[5].yaw > 0f && commands[5].pitch == 0f && commands[5].roll == 0f, "segment 5 = yaw")
        assertTrue(commands[7].verticalThrottle > 0f && commands[7].pitch == 0f && commands[7].roll == 0f && commands[7].yaw == 0f, "segment 7 = vertical")
    }

    @Test
    fun `scripted source walks segments by duration`() = runTest {
        var t = 0L
        val source = ScriptedSource(
            segments = listOf(
                ScriptSegment(100, DjiVirtualStickCommand(1f, 0f, 0f, 0f)),
                ScriptSegment(100, DjiVirtualStickCommand(0f, 1f, 0f, 0f)),
            ),
            now = { t },
        )
        assertEquals(DjiVirtualStickCommand(1f, 0f, 0f, 0f), source.next(0))
        t = 50
        assertEquals(DjiVirtualStickCommand(1f, 0f, 0f, 0f), source.next(1))
        t = 120
        assertEquals(DjiVirtualStickCommand(0f, 1f, 0f, 0f), source.next(2))
        t = 230
        assertNull(source.next(3))
    }

    @Test
    fun `empty script exhausts immediately`() = runTest {
        val source = ScriptedSource(emptyList())
        assertNull(source.next(0))
    }
}
