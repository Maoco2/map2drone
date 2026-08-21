package com.map2drone.flight.session

import com.map2drone.m2d.aircraft.AircraftAdapter
import com.map2drone.m2d.camera.CameraAdapter
import com.map2drone.m2d.gimbal.GimbalAdapter

/** SDK-agnostic adapters that back a [FlightSession] on a real DJI platform. */
data class PlatformAdapters(
    val aircraft: AircraftAdapter,
    val camera: CameraAdapter,
    val gimbal: GimbalAdapter,
)