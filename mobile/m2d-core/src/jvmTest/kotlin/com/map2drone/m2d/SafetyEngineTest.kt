package com.map2drone.m2d

import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.geometry.Coordinate
import com.map2drone.m2d.rtk.RtkSnapshot
import com.map2drone.m2d.rtk.RtkStatus
import com.map2drone.m2d.safety.SafetyAction
import com.map2drone.m2d.safety.SafetyContext
import com.map2drone.m2d.safety.SafetyEngine
import com.map2drone.m2d.safety.SafetyState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SafetyEngineTest {

    private fun telemetry(
        lat: Double = 37.10,
        lon: Double = -3.60,
        battery: Double = 95.0,
        altitudeAgl: Double = 100.0,
    ): TelemetrySnapshot = TelemetrySnapshot(
        timestampMs = 100,
        latitude = lat,
        longitude = lon,
        altitudeMslMeters = altitudeAgl + 10.0,
        altitudeAglMeters = altitudeAgl,
        headingDeg = 0.0,
        groundSpeedMps = 6.8,
        batteryPercent = battery,
        gpsStatus = GpsStatus.RTK_FIXED,
        rtk = RtkSnapshot(RtkStatus.RTK_FIXED),
        isArmed = true,
        mode = "AUTO",
    )

    private val context = SafetyContext(
        minBatteryPercent = 20.0,
        criticalBatteryPercent = 10.0,
        maxDistanceFromHomeMeters = 1000.0,
        maxAltitudeMeters = 120.0,
        home = Coordinate(37.10, -3.60),
    )

    @Test
    fun nominalFlightIsNoAction() {
        val engine = SafetyEngine(context).addDefaultRules()
        val decision = engine.evaluate(telemetry())
        assertEquals(SafetyAction.NONE, decision.action)
        assertEquals(SafetyState.NOMINAL, decision.state)
    }

    @Test
    fun lowBatteryTriggersCritical() {
        val engine = SafetyEngine(context).addDefaultRules()
        val decision = engine.evaluate(telemetry(battery = 15.0))
        assertEquals(SafetyState.CRITICAL, decision.state)
        assertEquals(SafetyAction.PAUSE, decision.action)
    }

    @Test
    fun criticalBatteryTriggersAbort() {
        val engine = SafetyEngine(context).addDefaultRules()
        val decision = engine.evaluate(telemetry(battery = 5.0))
        assertEquals(SafetyState.ABORT, decision.state)
        assertEquals(SafetyAction.ABORT, decision.action)
        assertTrue(decision.triggeredBy.any { it.ruleId == "battery" })
    }

    @Test
    fun beyondMaxDistanceAborts() {
        val engine = SafetyEngine(context).addDefaultRules()
        val decision = engine.evaluate(telemetry(lat = 37.20, lon = -3.60))
        assertEquals(SafetyAction.ABORT, decision.action)
    }

    @Test
    fun aboveMaxAltitudeAborts() {
        val engine = SafetyEngine(context).addDefaultRules()
        val decision = engine.evaluate(telemetry(altitudeAgl = 150.0))
        assertEquals(SafetyAction.ABORT, decision.action)
    }

    @Test
    fun geofenceBreachAborts() {
        val fenced = context.copy(
            geofence = com.map2drone.m2d.safety.Geofence(
                centerLatitude = 37.10,
                centerLongitude = -3.60,
                radiusMeters = 200.0,
                maxAltitudeMeters = 120.0,
            ),
        )
        val engine = SafetyEngine(fenced)
        engine.addRule(com.map2drone.m2d.safety.GeofenceRule())
        val decision = engine.evaluate(telemetry(lat = 37.11, lon = -3.60))
        assertEquals(SafetyAction.ABORT, decision.action)
        assertTrue(decision.triggeredBy.any { it.ruleId == "geofence" })
    }

    @Test
    fun strongestRuleWins() {
        val engine = SafetyEngine(context).addDefaultRules()
        // Battery ABORT + distance WARNING → ABORT must win.
        val decision = engine.evaluate(telemetry(battery = 5.0, lat = 37.15, lon = -3.60))
        assertEquals(SafetyState.ABORT, decision.state)
        assertEquals(SafetyAction.ABORT, decision.action)
    }

    @Test
    fun currentActionIsAuthoritativeGate() {
        val engine = SafetyEngine(context).addDefaultRules()
        assertEquals(SafetyAction.NONE, engine.currentAction())
        engine.evaluate(telemetry(battery = 5.0))
        assertEquals(SafetyAction.ABORT, engine.currentAction())
    }
}