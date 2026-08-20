package com.map2drone.m2d.safety

import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.geometry.Coordinate
import com.map2drone.m2d.geometry.Geodesy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Overall safety level. */
enum class SafetyState {
    NOMINAL,
    WARNING,
    CRITICAL,
    ABORT,
}

/** What the safety engine demands. */
enum class SafetyAction {
    NONE,
    WARN,
    REDUCE_SPEED,
    PAUSE,
    RTL,
    LAND,
    ABORT,
}

/** Static context for safety evaluation. */
data class SafetyContext(
    val minBatteryPercent: Double = 15.0,
    val criticalBatteryPercent: Double = 10.0,
    val maxDistanceFromHomeMeters: Double = 5000.0,
    val maxAltitudeMeters: Double = 120.0,
    val telemetryTimeoutMs: Long = 5000,
    val geofence: Geofence? = null,
    val home: Coordinate? = null,
)

/** Circular geofence around a center. */
data class Geofence(
    val centerLatitude: Double,
    val centerLongitude: Double,
    val radiusMeters: Double,
    val maxAltitudeMeters: Double,
)

/** A rule evaluates telemetry and proposes the strongest action it needs. */
interface SafetyRule {
    val id: String
    fun evaluate(telemetry: TelemetrySnapshot, context: SafetyContext): SafetyDecision
}

/** A safety decision: strongest action + the rules that triggered it. */
data class SafetyDecision(
    val state: SafetyState,
    val action: SafetyAction,
    val triggeredBy: List<RuleTrigger> = emptyList(),
) {
    companion object {
        val NOMINAL = SafetyDecision(SafetyState.NOMINAL, SafetyAction.NONE)
    }
}

/** Which rule triggered what, for diagnostics/logging. */
data class RuleTrigger(
    val ruleId: String,
    val message: String,
    val severity: SafetyState,
)

/**
 * Safety engine with EXPLICIT priority: SafetyEngine > User Command >
 * MissionEngine. It aggregates all rules into the strongest required action and
 * exposes it as the authoritative gate consumed by the FlightController.
 */
class SafetyEngine(private val context: SafetyContext = SafetyContext()) {
    private val rules = mutableListOf<SafetyRule>()
    private val _decision = MutableStateFlow(SafetyDecision.NOMINAL)
    val decision: StateFlow<SafetyDecision> = _decision.asStateFlow()

    fun addRule(rule: SafetyRule): SafetyEngine {
        rules.add(rule)
        return this
    }

    fun addDefaultRules(): SafetyEngine {
        addRule(BatteryRule())
        addRule(DistanceFromHomeRule())
        addRule(AltitudeRule())
        addRule(TelemetryLossRule())
        return this
    }

    /** Re-evaluate all rules and publish the strongest decision. */
    fun evaluate(telemetry: TelemetrySnapshot): SafetyDecision {
        val triggers = mutableListOf<RuleTrigger>()
        for (rule in rules) {
            rule.evaluate(telemetry, context).let { decision ->
                if (decision.action != SafetyAction.NONE) {
                    triggers += decision.triggeredBy
                }
            }
        }
        val strongest = triggers.maxWithOrNull(compareBy { severityRank(it.severity) })
        val decision = if (strongest == null) {
            SafetyDecision.NOMINAL
        } else {
            SafetyDecision(
                state = strongest.severity,
                action = actionForState(strongest.severity),
                triggeredBy = triggers,
            )
        }
        _decision.value = decision
        return decision
    }

    /** The strongest safety action currently demanded (authoritative gate). */
    fun currentAction(): SafetyAction = _decision.value.action

    private fun severityRank(state: SafetyState): Int = when (state) {
        SafetyState.NOMINAL -> 0
        SafetyState.WARNING -> 1
        SafetyState.CRITICAL -> 2
        SafetyState.ABORT -> 3
    }

    fun trigger(trigger: RuleTrigger) {
        val merged = SafetyDecision(
            state = trigger.severity,
            action = actionForState(trigger.severity),
            triggeredBy = _decision.value.triggeredBy + trigger,
        )
        _decision.value = merged
    }
}

/** Battery: WARNING below min, CRITICAL below critical, ABORT at 0. */
class BatteryRule : SafetyRule {
    override val id: String = "battery"
    override fun evaluate(telemetry: TelemetrySnapshot, context: SafetyContext): SafetyDecision {
        val battery = telemetry.batteryPercent
        val triggers = when {
            battery <= 0.0 -> listOf(RuleTrigger(id, "battery exhausted", SafetyState.ABORT))
            battery < context.criticalBatteryPercent -> listOf(
                RuleTrigger(id, "battery critically low ($battery%)", SafetyState.ABORT),
            )
            battery < context.minBatteryPercent -> listOf(
                RuleTrigger(id, "battery low ($battery%)", SafetyState.CRITICAL),
            )
            else -> emptyList()
        }
        return SafetyDecision(stateOf(triggers), actionForState(stateOf(triggers)), triggers)
    }
}

/** Distance from home: WARNING at 80% of max, CRITICAL at max, ABORT beyond. */
class DistanceFromHomeRule : SafetyRule {
    override val id: String = "max_distance"
    override fun evaluate(telemetry: TelemetrySnapshot, context: SafetyContext): SafetyDecision {
        val home = context.home ?: return SafetyDecision.NOMINAL
        val distance = Geodesy.haversineMeters(
            Coordinate(telemetry.latitude, telemetry.longitude),
            home,
        )
        val max = context.maxDistanceFromHomeMeters
        val triggers = when {
            distance > max -> listOf(RuleTrigger(id, "beyond max distance ($distance m)", SafetyState.ABORT))
            distance > max * 0.8 -> listOf(RuleTrigger(id, "approaching max distance ($distance m)", SafetyState.CRITICAL))
            distance > max * 0.6 -> listOf(RuleTrigger(id, "far from home ($distance m)", SafetyState.WARNING))
            else -> emptyList()
        }
        return SafetyDecision(stateOf(triggers), actionForState(stateOf(triggers)), triggers)
    }
}

/** Altitude: WARNING at 80% of max, CRITICAL at max, ABORT beyond (AGL preferred). */
class AltitudeRule : SafetyRule {
    override val id: String = "max_altitude"
    override fun evaluate(telemetry: TelemetrySnapshot, context: SafetyContext): SafetyDecision {
        val altitude = telemetry.altitudeAglMeters ?: telemetry.altitudeMslMeters
        val max = context.maxAltitudeMeters
        val triggers = when {
            altitude > max -> listOf(RuleTrigger(id, "above max altitude ($altitude m)", SafetyState.ABORT))
            altitude > max * 0.9 -> listOf(RuleTrigger(id, "approaching max altitude ($altitude m)", SafetyState.CRITICAL))
            else -> emptyList()
        }
        return SafetyDecision(stateOf(triggers), actionForState(stateOf(triggers)), triggers)
    }
}

/** Geofence (circular): breach → ABORT. */
class GeofenceRule : SafetyRule {
    override val id: String = "geofence"
    override fun evaluate(telemetry: TelemetrySnapshot, context: SafetyContext): SafetyDecision {
        val fence = context.geofence ?: return SafetyDecision.NOMINAL
        val distance = Geodesy.haversineMeters(
            Coordinate(telemetry.latitude, telemetry.longitude),
            Coordinate(fence.centerLatitude, fence.centerLongitude),
        )
        if (distance > fence.radiusMeters || telemetry.altitudeAglMeters?.let { it > fence.maxAltitudeMeters } == true) {
            val trigger = RuleTrigger(id, "geofence breach at $distance m", SafetyState.ABORT)
            return SafetyDecision(SafetyState.ABORT, SafetyAction.ABORT, listOf(trigger))
        }
        return SafetyDecision.NOMINAL
    }
}

/**
 * Telemetry loss: a gap larger than the timeout between two consecutive
 * snapshots in the stream means the flight controller stopped receiving
 * telemetry → ABORT (stale position). A continuous stream, regardless of how
 * long the mission runs, never trips this rule.
 */
class TelemetryLossRule(private val timeoutMs: Long = 5000) : SafetyRule {
    override val id: String = "telemetry_loss"

    private var lastSeenMs: Long = Long.MIN_VALUE

    override fun evaluate(telemetry: TelemetrySnapshot, context: SafetyContext): SafetyDecision {
        val timestamp = telemetry.timestampMs
        if (lastSeenMs != Long.MIN_VALUE && timestamp > lastSeenMs && timestamp - lastSeenMs > timeoutMs) {
            val trigger = RuleTrigger(id, "telemetry gap of ${timestamp - lastSeenMs}ms", SafetyState.ABORT)
            return SafetyDecision(SafetyState.ABORT, SafetyAction.ABORT, listOf(trigger))
        }
        lastSeenMs = maxOf(lastSeenMs, timestamp)
        return SafetyDecision.NOMINAL
    }
}

private fun stateOf(triggers: List<RuleTrigger>): SafetyState =
    triggers.maxWithOrNull(compareBy { severityRank(it.severity) })?.severity ?: SafetyState.NOMINAL

private fun severityRank(state: SafetyState): Int = when (state) {
    SafetyState.NOMINAL -> 0
    SafetyState.WARNING -> 1
    SafetyState.CRITICAL -> 2
    SafetyState.ABORT -> 3
}

private fun actionForState(state: SafetyState): SafetyAction = when (state) {
    SafetyState.NOMINAL -> SafetyAction.NONE
    SafetyState.WARNING -> SafetyAction.WARN
    SafetyState.CRITICAL -> SafetyAction.PAUSE
    SafetyState.ABORT -> SafetyAction.ABORT
}
