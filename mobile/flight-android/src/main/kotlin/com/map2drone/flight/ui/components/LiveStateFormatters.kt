package com.map2drone.flight.ui.components

import com.map2drone.flight.live.AircraftLiveState
import com.map2drone.m2d.aircraft.GpsStatus

/** Fase 14E — display helpers for [AircraftLiveState] (operator-facing, Spanish). */

internal fun gnssLabel(status: GpsStatus?): String? = when (status) {
    GpsStatus.RTK_FIXED -> "RTK"
    GpsStatus.FIXED -> "Fijo"
    GpsStatus.SEARCH -> "Buscando"
    GpsStatus.NONE -> "Sin señal"
    null -> null
}

internal fun gnssTone(status: GpsStatus?): StatusTone = when (status) {
    GpsStatus.RTK_FIXED, GpsStatus.FIXED -> StatusTone.SUCCESS
    GpsStatus.SEARCH -> StatusTone.WARNING
    GpsStatus.NONE -> StatusTone.CRITICAL
    null -> StatusTone.NEUTRAL
}

internal fun batteryTone(percent: Double?): StatusTone = when {
    percent == null -> StatusTone.NEUTRAL
    percent > 20.0 -> StatusTone.SUCCESS
    percent > 10.0 -> StatusTone.WARNING
    else -> StatusTone.CRITICAL
}

internal fun connectedLabel(connected: Boolean?): String? = when (connected) {
    true -> "Conectado"
    false -> "Sin conexión"
    null -> null
}

internal fun rcLabel(rc: Boolean?): String? = when (rc) {
    true -> "OK"
    false -> "Sin enlace"
    null -> null
}

/**
 * The four compact system metrics consumed by Home's SystemStatusCard (GNSS, RC,
 * Battery, Status). Missing data → "—" with a neutral tone (never invented).
 */
fun AircraftLiveState.toSystemMetrics(): List<SystemMetric> = listOf(
    SystemMetric("GNSS", gnssLabel(gnssStatus) ?: "—", gnssTone(gnssStatus)),
    SystemMetric("RC", rcLabel(rcConnected) ?: "—", rcTone(rcConnected)),
    SystemMetric("Batería", batteryPercent?.let { "${it.toInt()}%" } ?: "—", batteryTone(batteryPercent)),
    SystemMetric("Estado", connectedLabel(connected) ?: "—", connectedTone(connected)),
)

internal fun rcTone(rc: Boolean?): StatusTone = when (rc) {
    true -> StatusTone.SUCCESS
    false -> StatusTone.CRITICAL
    null -> StatusTone.NEUTRAL
}

internal fun connectedTone(connected: Boolean?): StatusTone = when (connected) {
    true -> StatusTone.SUCCESS
    false -> StatusTone.CRITICAL
    null -> StatusTone.NEUTRAL
}
