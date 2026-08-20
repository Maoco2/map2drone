package com.map2drone.m2d.flight

/** Concrete, SDK-agnostic aircraft commands sent to the [AircraftAdapter]. */
sealed interface AircraftCommand {
    data class Goto(
        val latitude: Double,
        val longitude: Double,
        val altitudeMslMeters: Double,
        val headingDeg: Double,
    ) : AircraftCommand

    data class SetSpeed(val speedMps: Double) : AircraftCommand
    data class SetHeading(val headingDeg: Double) : AircraftCommand
    data class TakeOff(val altitudeMeters: Double) : AircraftCommand
    data object Land : AircraftCommand
    data object RTL : AircraftCommand
    data object Pause : AircraftCommand
    data object Resume : AircraftCommand
    data object Hover : AircraftCommand
}

/** Concrete, SDK-agnostic camera commands sent to the [CameraAdapter]. */
sealed interface CameraCommand {
    data class StartInterval(val intervalSeconds: Double) : CameraCommand
    data class StartDistance(val spacingMeters: Double) : CameraCommand
    data object Stop : CameraCommand
    data object TriggerNow : CameraCommand
}

/** Concrete, SDK-agnostic gimbal commands sent to the [GimbalAdapter]. */
sealed interface GimbalCommand {
    data class SetPitch(val deg: Double) : GimbalCommand
    data class SetYaw(val deg: Double) : GimbalCommand
    data class SetMode(val mode: String) : GimbalCommand
}

/** A routed command ready to be dispatched to its adapter. */
sealed interface FlightCommand {
    val kind: FlightCommandKind

    data class Aircraft(val cmd: AircraftCommand) : FlightCommand {
        override val kind: FlightCommandKind = FlightCommandKind.AIRCRAFT
    }

    data class Camera(val cmd: CameraCommand) : FlightCommand {
        override val kind: FlightCommandKind = FlightCommandKind.CAMERA
    }

    data class Gimbal(val cmd: GimbalCommand) : FlightCommand {
        override val kind: FlightCommandKind = FlightCommandKind.GIMBAL
    }
}

enum class FlightCommandKind {
    AIRCRAFT,
    CAMERA,
    GIMBAL,
}