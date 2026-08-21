package com.map2drone.dji

import com.map2drone.dji.bridge.DjiStubCapability
import com.map2drone.dji.bridge.DjiStubCapabilityProbe
import com.map2drone.dji.bridge.DjiStubCapabilitySource
import com.map2drone.dji.bridge.DjiStubCapabilityStatus

/**
 * Raw, read-only observations gathered from the SDK/hardware for the Fase 13C-A
 * capability probe. Every field is a passive read (flags, current-state names,
 * component presence); nothing here can move the aircraft. A null field means
 * the value could not be read (no product connected, or the read was skipped).
 */
data class DjiProbeInput(
    val productConnected: Boolean,
    val productName: String? = null,
    val firmwareVersion: String? = null,
    val virtualStickAvailable: Boolean? = null,
    val virtualStickEnabled: Boolean? = null,
    val waypoint1StateName: String? = null,
    val waypoint2StateName: String? = null,
    val cameraPresent: Boolean? = null,
    val gimbalPresent: Boolean? = null,
    /** Capability -> error message when the underlying SDK read threw. */
    val failedReads: Map<DjiStubCapability, String> = emptyMap(),
)

/**
 * Pure, deterministic classifier for the Fase 13C-A read-only flight-control
 * capability probe. No DJI classes, no Android, no hardware: the concrete V4
 * bridge gathers [DjiProbeInput] from passive SDK reads and this object turns
 * them into the 14 [DjiStubCapabilityProbe] rows shown on the DJI CONNECTION
 * TEST screen and recorded into the ``.m2dlog``.
 *
 * Movement-capable APIs (takeoff/landing/RTH) are classified
 * [DjiStubCapabilityStatus.REQUIRES_MOVEMENT_TEST] with DOC_CONFIRMED evidence
 * because they exist in MSDK V4.18 but must not be executed during this audit.
 */
object DjiCapabilityProbe {

    private val apis: Map<DjiStubCapability, String> = mapOf(
        DjiStubCapability.VIRTUAL_STICK_AVAILABLE to
            "FlightController.isVirtualStickControlModeAvailable",
        DjiStubCapability.VIRTUAL_STICK_ENABLED to
            "FlightController.getVirtualStickModeEnabled",
        DjiStubCapability.WAYPOINT_1 to
            "MissionControl.waypointMissionOperator.currentState",
        DjiStubCapability.WAYPOINT_2 to
            "MissionControl.waypointV2MissionOperator.currentState",
        DjiStubCapability.TAKEOFF to "FlightController.startTakeoff",
        DjiStubCapability.LANDING to "FlightController.startLanding",
        DjiStubCapability.RTH to "FlightController.startGoHome",
        DjiStubCapability.YAW_CONTROL to "virtual stick YawControlMode",
        DjiStubCapability.HORIZONTAL_CONTROL to "virtual stick RollPitchControlMode",
        DjiStubCapability.VERTICAL_CONTROL to "virtual stick VerticalControlMode",
        DjiStubCapability.CAMERA_COMMAND to "BaseProduct.camera",
        DjiStubCapability.TIME_INTERVAL_CAPTURE to "Camera.setIntervalShootPhotoSettings",
        DjiStubCapability.DISTANCE_INTERVAL_NATIVE to
            "Waypoint 1.0 shootPhotoDistanceInterval (legacy)",
        DjiStubCapability.GIMBAL_COMMAND to "BaseProduct.gimbal",
    )

    /** Classifies all 14 capabilities in [DjiStubCapability] order. */
    fun evaluate(input: DjiProbeInput): List<DjiStubCapabilityProbe> =
        DjiStubCapability.entries.map { capability ->
            input.failedReads[capability]?.let { message ->
                probe(
                    capability = capability,
                    status = DjiStubCapabilityStatus.ERROR,
                    source = DjiStubCapabilitySource.UNKNOWN,
                    evidence = "read failed: $message",
                )
            } ?: classify(capability, input)
        }

    private fun classify(capability: DjiStubCapability, input: DjiProbeInput): DjiStubCapabilityProbe =
        when (capability) {
            DjiStubCapability.VIRTUAL_STICK_AVAILABLE ->
                when (input.virtualStickAvailable) {
                    true -> probe(capability, SUPPORTED, HW, "isVirtualStickControlModeAvailable()=true on ${productLabel(input)}")
                    false -> probe(
                        capability,
                        REQUIRES_HARDWARE_TEST,
                        HW,
                        "isVirtualStickControlModeAvailable()=false (needs RC link + GPS + motors off)",
                    )
                    null -> noProductOrUnread(capability)
                }

            DjiStubCapability.VIRTUAL_STICK_ENABLED ->
                when (input.virtualStickEnabled) {
                    true -> probe(capability, SUPPORTED, HW, "getVirtualStickModeEnabled()=true")
                    false -> probe(
                        capability,
                        SUPPORTED,
                        HW,
                        "getVirtualStickModeEnabled()=false (read-only; enabling deferred to 13C-B)",
                    )
                    null -> noProductOrUnread(capability)
                }

            DjiStubCapability.WAYPOINT_1 ->
                if (input.waypoint1StateName == "NOT_SUPPORTED") {
                    probe(capability, UNSUPPORTED, HW, "WaypointMissionOperator.currentState=NOT_SUPPORTED")
                } else if (!input.productConnected) {
                    probe(
                        capability,
                        UNSUPPORTED,
                        DOC,
                        "firmware does not support waypoint 1.0 (DJI docs + Mobile-SDK issue #509); HW state pending",
                    )
                } else {
                    probe(
                        capability,
                        REQUIRES_HARDWARE_TEST,
                        HW,
                        "currentState=${input.waypoint1StateName ?: "?"} (loadMission deferred)",
                    )
                }

            DjiStubCapability.WAYPOINT_2 ->
                when {
                    input.waypoint2StateName == "NOT_SUPPORTED" ->
                        probe(capability, UNSUPPORTED, HW, "WaypointV2MissionOperator.currentState=NOT_SUPPORTED")
                    input.productConnected && input.waypoint2StateName != null ->
                        probe(
                            capability,
                            REQUIRES_HARDWARE_TEST,
                            HW,
                            "currentState=${input.waypoint2StateName} (loadMission deferred — no waypoint mission loaded)",
                        )
                    else -> noProductOrUnread(capability)
                }

            DjiStubCapability.TAKEOFF ->
                probe(
                    capability,
                    REQUIRES_MOVEMENT_TEST,
                    DOC,
                    "API present in MSDK V4.18; real takeoff deferred (helipad protocol)",
                )

            DjiStubCapability.LANDING ->
                probe(
                    capability,
                    REQUIRES_MOVEMENT_TEST,
                    DOC,
                    "API present in MSDK V4.18; real landing deferred (helipad protocol)",
                )

            DjiStubCapability.RTH ->
                probe(
                    capability,
                    REQUIRES_MOVEMENT_TEST,
                    DOC,
                    "API present in MSDK V4.18; real RTH deferred (helipad protocol)",
                )

            DjiStubCapability.YAW_CONTROL -> virtualStickAxis(
                capability,
                input,
                "virtual stick YawControlMode (ANGLE / ANGULAR_VELOCITY)",
            )

            DjiStubCapability.HORIZONTAL_CONTROL -> virtualStickAxis(
                capability,
                input,
                "virtual stick RollPitchControlMode (VELOCITY / ANGLE); Air 2S spec ≈19 m/s Sport / 11 m/s Normal",
            )

            DjiStubCapability.VERTICAL_CONTROL -> virtualStickAxis(
                capability,
                input,
                "virtual stick VerticalControlMode (VELOCITY / POSITION)",
            )

            DjiStubCapability.CAMERA_COMMAND ->
                when (input.cameraPresent) {
                    true -> probe(capability, SUPPORTED, HW, "camera component present on ${productLabel(input)} (trigger commands deferred)")
                    false -> probe(capability, UNSUPPORTED, HW, "no camera component on connected product")
                    null -> noProductOrUnread(capability)
                }

            DjiStubCapability.TIME_INTERVAL_CAPTURE ->
                probe(
                    capability,
                    SUPPORTED,
                    DOC,
                    "API present (JPEG min 2 s, RAW min 10 s); minimum interval HW check deferred",
                )

            DjiStubCapability.DISTANCE_INTERVAL_NATIVE ->
                probe(
                    capability,
                    UNSUPPORTED,
                    DOC,
                    "no native distance-interval capture on Air 2S firmware (waypoint 1.0 legacy unsupported); app-side alternative planned",
                )

            DjiStubCapability.GIMBAL_COMMAND ->
                when (input.gimbalPresent) {
                    true -> probe(capability, SUPPORTED, HW, "gimbal component present on ${productLabel(input)} (command execution deferred)")
                    false -> probe(capability, UNSUPPORTED, HW, "no gimbal component on connected product")
                    null -> noProductOrUnread(capability)
                }
        }

    private fun virtualStickAxis(
        capability: DjiStubCapability,
        input: DjiProbeInput,
        detail: String,
    ): DjiStubCapabilityProbe = when (input.virtualStickAvailable) {
        true -> probe(capability, SUPPORTED, HW, detail)
        false -> probe(
            capability,
            REQUIRES_HARDWARE_TEST,
            HW,
            "virtual stick unavailable under current conditions ($detail)",
        )
        null -> noProductOrUnread(capability)
    }

    private fun noProductOrUnread(capability: DjiStubCapability): DjiStubCapabilityProbe =
        probe(
            capability,
            DjiStubCapabilityStatus.REQUIRES_HARDWARE_TEST,
            DjiStubCapabilitySource.UNKNOWN,
            "no aircraft connected / value not read",
        )

    private fun probe(
        capability: DjiStubCapability,
        status: DjiStubCapabilityStatus,
        source: DjiStubCapabilitySource,
        evidence: String,
    ): DjiStubCapabilityProbe = DjiStubCapabilityProbe(
        capability = capability,
        status = status,
        source = source,
        api = apis.getValue(capability),
        evidence = evidence,
    )

    private fun productLabel(input: DjiProbeInput): String =
        if (input.productConnected && input.productName != null) {
            "${input.productName} (${input.firmwareVersion ?: "firmware?"})"
        } else {
            "connected product"
        }

    private val SUPPORTED = DjiStubCapabilityStatus.SUPPORTED
    private val UNSUPPORTED = DjiStubCapabilityStatus.UNSUPPORTED
    private val REQUIRES_HARDWARE_TEST = DjiStubCapabilityStatus.REQUIRES_HARDWARE_TEST
    private val REQUIRES_MOVEMENT_TEST = DjiStubCapabilityStatus.REQUIRES_MOVEMENT_TEST
    private val DOC = DjiStubCapabilitySource.DOC_CONFIRMED
    private val HW = DjiStubCapabilitySource.HW_CONFIRMED
}
