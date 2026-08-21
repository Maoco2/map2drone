package com.map2drone.flight.preflight

import com.map2drone.flight.ui.components.PreflightState

/**
 * Fase 14C — pure mapping of the existing preflight domain checks into friendly,
 * operator-facing rows (Spanish, no internal class names or codes). Testable on
 * the JVM without Compose.
 */
internal fun CheckStatus.toPreflightState(): PreflightState = when (this) {
    CheckStatus.PASS -> PreflightState.READY
    CheckStatus.WARNING -> PreflightState.WARNING
    CheckStatus.FAIL -> PreflightState.BLOCKED
    CheckStatus.NOT_APPLICABLE -> PreflightState.NOT_APPLICABLE
}

internal fun PreflightCheck.friendlyTitle(): String = when (id) {
    "mission" -> "Misión"
    "mission-execution" -> "Límites de vuelo"
    "waypoints" -> "Waypoints"
    "aircraft" -> "Aeronave"
    "battery" -> "Batería"
    "gps" -> "GNSS"
    "position" -> "Posición"
    "home" -> "Home Point"
    "rtk" -> "RTK"
    "safety" -> "Seguridad"
    else -> title
}

internal fun PreflightCheck.friendlyDetail(): String = when (id) {
    "mission" ->
        if (status == CheckStatus.PASS) "Formato, versión y checksum válidos"
        else "Integridad de la misión no válida"
    "mission-execution" ->
        if (status == CheckStatus.PASS) "Habilitada en esta plataforma"
        else "No habilitada"
    "waypoints" ->
        if (status == CheckStatus.PASS) "Waypoints presentes"
        else "La misión no tiene waypoints"
    "aircraft" ->
        if (status == CheckStatus.PASS) "Aeronave compatible"
        else "Aeronave no disponible o incompatible"
    "battery" -> when (status) {
        CheckStatus.PASS -> "Nivel suficiente"
        CheckStatus.WARNING -> "Sin telemetría todavía"
        else -> "Nivel de batería crítico"
    }
    "gps" -> when (status) {
        CheckStatus.PASS -> "Fijación disponible"
        CheckStatus.WARNING -> "Buscando señal"
        else -> "Sin fijación GNSS"
    }
    "position" -> when (status) {
        CheckStatus.PASS -> "Posición válida"
        CheckStatus.WARNING -> "Sin posición todavía"
        else -> "Posición no válida"
    }
    "home" ->
        if (status == CheckStatus.PASS) "Definido" else "No definido"
    "rtk" -> when (status) {
        CheckStatus.NOT_APPLICABLE -> "No requerido"
        CheckStatus.PASS -> "RTK fijo"
        else -> "RTK no fijo"
    }
    "safety" -> when (status) {
        CheckStatus.PASS -> "Nominal"
        CheckStatus.WARNING -> "Esperando telemetría"
        else -> "Condición de seguridad activa"
    }
    else -> message
}

/** Overall state derived from the existing `canStart` + warnings rule. */
internal fun PreflightResult.overallState(): PreflightState = when {
    !canStart -> PreflightState.BLOCKED
    warnings.isNotEmpty() -> PreflightState.WARNING
    else -> PreflightState.READY
}

/** Footer text for the overall state. */
internal fun overallLabel(state: PreflightState): String = when (state) {
    PreflightState.READY -> "Todo listo para volar"
    PreflightState.WARNING -> "Revisar advertencias"
    PreflightState.BLOCKED -> "No se puede iniciar"
    PreflightState.NOT_APPLICABLE -> "No aplicable"
}
