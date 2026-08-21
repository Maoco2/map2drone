package com.map2drone.m2d.log

import com.map2drone.m2d.flight.FlightCommand

/** Binary tags and command codes of the ``.m2dlog`` contract (section H). */
object M2dLogCodes {
    const val MAGIC = "M2DL"
    const val FORMAT_VERSION = 1

    const val TAG_TEL = 0x01
    const val TAG_WAYPOINT_ENTER = 0x02
    const val TAG_PHOTO = 0x03
    const val TAG_STATE = 0x04
    const val TAG_CMD = 0x05
    const val TAG_EVENT = 0x06

    /** Reserved for future use — SAFETY and RTK travel today via EVENT. */
    const val TAG_SAFETY_RESERVED = 0x07
    const val TAG_RTK_RESERVED = 0x08

    /** Aircraft platform metadata (Fase 13B, additive). */
    const val TAG_PLATFORM = 0x09

    const val CMD_GOTO = 0x01
    const val CMD_SET_SPEED = 0x02
    const val CMD_SET_HEADING = 0x03
    const val CMD_TAKE_OFF = 0x04
    const val CMD_LAND = 0x05
    const val CMD_RTL = 0x06
    const val CMD_PAUSE = 0x07
    const val CMD_RESUME = 0x08
    const val CMD_HOVER = 0x09
    const val CMD_CAMERA_START_INTERVAL = 0x0A
    const val CMD_CAMERA_START_DISTANCE = 0x0B
    const val CMD_CAMERA_STOP = 0x0C
    const val CMD_CAMERA_TRIGGER = 0x0D
    const val CMD_GIMBAL_SET_PITCH = 0x0E
    const val CMD_GIMBAL_SET_YAW = 0x0F
    const val CMD_GIMBAL_SET_MODE = 0x10

    fun commandCode(flight: FlightCommand): Int = when (flight) {
        is FlightCommand.Aircraft -> when (flight.cmd) {
            is com.map2drone.m2d.flight.AircraftCommand.Goto -> CMD_GOTO
            is com.map2drone.m2d.flight.AircraftCommand.SetSpeed -> CMD_SET_SPEED
            is com.map2drone.m2d.flight.AircraftCommand.SetHeading -> CMD_SET_HEADING
            is com.map2drone.m2d.flight.AircraftCommand.TakeOff -> CMD_TAKE_OFF
            is com.map2drone.m2d.flight.AircraftCommand.Land -> CMD_LAND
            is com.map2drone.m2d.flight.AircraftCommand.RTL -> CMD_RTL
            is com.map2drone.m2d.flight.AircraftCommand.Pause -> CMD_PAUSE
            is com.map2drone.m2d.flight.AircraftCommand.Resume -> CMD_RESUME
            is com.map2drone.m2d.flight.AircraftCommand.Hover -> CMD_HOVER
        }
        is FlightCommand.Camera -> when (flight.cmd) {
            is com.map2drone.m2d.flight.CameraCommand.StartInterval -> CMD_CAMERA_START_INTERVAL
            is com.map2drone.m2d.flight.CameraCommand.StartDistance -> CMD_CAMERA_START_DISTANCE
            is com.map2drone.m2d.flight.CameraCommand.Stop -> CMD_CAMERA_STOP
            is com.map2drone.m2d.flight.CameraCommand.TriggerNow -> CMD_CAMERA_TRIGGER
        }
        is FlightCommand.Gimbal -> when (flight.cmd) {
            is com.map2drone.m2d.flight.GimbalCommand.SetPitch -> CMD_GIMBAL_SET_PITCH
            is com.map2drone.m2d.flight.GimbalCommand.SetYaw -> CMD_GIMBAL_SET_YAW
            is com.map2drone.m2d.flight.GimbalCommand.SetMode -> CMD_GIMBAL_SET_MODE
        }
    }
}