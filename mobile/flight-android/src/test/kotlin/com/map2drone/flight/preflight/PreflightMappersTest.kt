package com.map2drone.flight.preflight

import com.map2drone.flight.ui.components.PreflightState
import kotlin.test.Test
import kotlin.test.assertEquals

/** Fase 14C — operator-friendly mapping of the existing preflight domain. */
class PreflightMappersTest {

    private fun check(id: String, status: CheckStatus) =
        PreflightCheck(id = id, title = "T", status = status, message = "M")

    @Test
    fun `status maps to the four visual states`() {
        assertEquals(PreflightState.READY, CheckStatus.PASS.toPreflightState())
        assertEquals(PreflightState.WARNING, CheckStatus.WARNING.toPreflightState())
        assertEquals(PreflightState.BLOCKED, CheckStatus.FAIL.toPreflightState())
        assertEquals(PreflightState.NOT_APPLICABLE, CheckStatus.NOT_APPLICABLE.toPreflightState())
    }

    @Test
    fun `check ids map to friendly spanish titles`() {
        assertEquals("Misión", check("mission", CheckStatus.PASS).friendlyTitle())
        assertEquals("Límites de vuelo", check("mission-execution", CheckStatus.FAIL).friendlyTitle())
        assertEquals("Aeronave", check("aircraft", CheckStatus.PASS).friendlyTitle())
        assertEquals("GNSS", check("gps", CheckStatus.PASS).friendlyTitle())
        assertEquals("Home Point", check("home", CheckStatus.PASS).friendlyTitle())
        assertEquals("Batería", check("battery", CheckStatus.PASS).friendlyTitle())
        assertEquals("Seguridad", check("safety", CheckStatus.PASS).friendlyTitle())
    }

    @Test
    fun `details never expose internal codes`() {
        assertEquals("No habilitada", check("mission-execution", CheckStatus.FAIL).friendlyDetail())
        assertEquals("Formato, versión y checksum válidos", check("mission", CheckStatus.PASS).friendlyDetail())
        assertEquals("Nivel de batería crítico", check("battery", CheckStatus.FAIL).friendlyDetail())
    }

    @Test
    fun `all ready results in ready overall`() {
        val result = PreflightResult(
            checks = listOf(check("mission", CheckStatus.PASS), check("aircraft", CheckStatus.PASS)),
            canStart = true,
            warnings = emptyList(),
        )
        assertEquals(PreflightState.READY, result.overallState())
        assertEquals("Todo listo para volar", overallLabel(result.overallState()))
    }

    @Test
    fun `warnings result in warning overall but do not block`() {
        val result = PreflightResult(
            checks = listOf(check("gps", CheckStatus.WARNING)),
            canStart = true,
            warnings = listOf("gps"),
        )
        assertEquals(PreflightState.WARNING, result.overallState())
        assertEquals(true, result.canStart)
        assertEquals("Revisar advertencias", overallLabel(result.overallState()))
    }

    @Test
    fun `any fail blocks`() {
        val result = PreflightResult(
            checks = listOf(check("mission", CheckStatus.PASS), check("battery", CheckStatus.FAIL)),
            canStart = false,
            warnings = emptyList(),
        )
        assertEquals(PreflightState.BLOCKED, result.overallState())
        assertEquals("No se puede iniciar", overallLabel(result.overallState()))
    }
}
