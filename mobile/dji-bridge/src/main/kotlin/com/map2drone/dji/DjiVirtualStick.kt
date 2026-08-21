package com.map2drone.dji

import com.map2drone.dji.bridge.DjiSdkBridge
import com.map2drone.dji.bridge.DjiStubVirtualStickResult

/**
 * Fase 13C-B — pure, deterministic orchestrator for virtual-stick enable/disable
 * over [DjiSdkBridge]. No DJI classes, no Android, no hardware: it drives the
 * bridge's low-level primitives (`readVirtualStickSnapshot()` +
 * `setVirtualStickModeEnabled()`) and enforces the 13C-B invariants:
 *
 *  - **Never sends movement data**: it never calls `sendVirtualStickFlightControlData`
 *    (that API is not even reachable through [DjiSdkBridge]).
 *  - **Flight-safety guard**: enabling while flying or with motors on is refused
 *    with [ERROR_BLOCKED_FLYING] before any SDK call.
 *  - **Exact callback + post-check**: after a DJI success, the enabled flag is
 *    re-read with `getVirtualStickModeEnabled()`; if it is not `true`, an
 *    immediate rollback to `false` is executed and the result is marked
 *    [ERROR_ENABLE_UNCONFIRMED].
 *  - **Disable is always attempted**: [disable] only fails on a real SDK error;
 *    it is reachable even after a partial failure (rollback path reuses it).
 */
object DjiVirtualStick {

    const val ERROR_NO_PRODUCT = "VS_ENABLE_NO_PRODUCT"
    const val ERROR_BLOCKED_FLYING = "VS_ENABLE_BLOCKED_FLYING"
    const val ERROR_DISCONNECTED = "VS_OP_DISCONNECTED"
    const val ERROR_ENABLE_UNCONFIRMED = "VS_ENABLE_UNCONFIRMED"
    const val ERROR_DISABLE_UNCONFIRMED = "VS_DISABLE_UNCONFIRMED"

    /** Read-only availability check: snapshot before/after, never a command. */
    suspend fun check(bridge: DjiSdkBridge): DjiStubVirtualStickResult {
        val snapshot = bridge.readVirtualStickSnapshot()
        return DjiStubVirtualStickResult(stateBefore = snapshot, stateAfter = snapshot)
    }

    /** Enables virtual-stick with flight-safety guard + post-check + rollback. */
    suspend fun enable(bridge: DjiSdkBridge): DjiStubVirtualStickResult {
        val before = bridge.readVirtualStickSnapshot()
            ?: return DjiStubVirtualStickResult(djiErrorDescription = ERROR_NO_PRODUCT)
        if (before.isArmed || before.isFlying) {
            return DjiStubVirtualStickResult(
                djiErrorDescription = ERROR_BLOCKED_FLYING,
                stateBefore = before,
                stateAfter = before,
                anomaly = "enable refused: flying=${before.isFlying}, armed=${before.isArmed}",
            )
        }
        val raw = bridge.setVirtualStickModeEnabled(true)
        if (raw.djiErrorCode != null || raw.djiErrorDescription != null) {
            return DjiStubVirtualStickResult(
                djiErrorCode = raw.djiErrorCode,
                djiErrorDescription = raw.djiErrorDescription,
                stateBefore = before,
            )
        }
        val after = bridge.readVirtualStickSnapshot()
            ?: return DjiStubVirtualStickResult(
                djiErrorDescription = ERROR_DISCONNECTED,
                stateBefore = before,
            )
        if (after.enabled != true) {
            val rollback = bridge.setVirtualStickModeEnabled(false)
            val rollbackOk = rollback.djiErrorCode == null && rollback.djiErrorDescription == null
            val rollbackDetail = if (rollbackOk) "" else "; rollback error=${rollback.djiErrorDescription}"
            return DjiStubVirtualStickResult(
                djiErrorDescription = ERROR_ENABLE_UNCONFIRMED,
                stateBefore = before,
                stateAfter = after,
                rollbackPerformed = rollbackOk,
                anomaly = "enable callback OK but post-check enabled!=true$rollbackDetail",
            )
        }
        return DjiStubVirtualStickResult(stateBefore = before, stateAfter = after)
    }

    /** Disables virtual-stick; always attempted, only fails on a real SDK error. */
    suspend fun disable(bridge: DjiSdkBridge): DjiStubVirtualStickResult {
        val before = bridge.readVirtualStickSnapshot()
        val raw = bridge.setVirtualStickModeEnabled(false)
        if (raw.djiErrorCode != null || raw.djiErrorDescription != null) {
            return DjiStubVirtualStickResult(
                djiErrorCode = raw.djiErrorCode,
                djiErrorDescription = raw.djiErrorDescription,
                stateBefore = before,
            )
        }
        val after = bridge.readVirtualStickSnapshot()
            ?: return DjiStubVirtualStickResult(
                djiErrorDescription = ERROR_DISCONNECTED,
                stateBefore = before,
            )
        if (after.enabled != false) {
            return DjiStubVirtualStickResult(
                djiErrorDescription = ERROR_DISABLE_UNCONFIRMED,
                stateBefore = before,
                stateAfter = after,
                anomaly = "disable callback OK but post-check enabled!=false",
            )
        }
        return DjiStubVirtualStickResult(stateBefore = before, stateAfter = after)
    }
}