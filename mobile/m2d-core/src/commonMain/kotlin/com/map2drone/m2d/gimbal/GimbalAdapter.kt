package com.map2drone.m2d.gimbal

import kotlinx.coroutines.flow.Flow

/** Gimbal movement state. */
enum class GimbalState {
    IDLE,
    LOCKED,
    MOVING,
    FAULT,
}

/** Gimbal attitude snapshot. Pitch/yaw/roll in degrees. */
data class GimbalSnapshot(
    val state: GimbalState,
    val pitchDeg: Double,
    val yawDeg: Double,
    val rollDeg: Double = 0.0,
)

/** SDK-agnostic gimbal interface. */
interface GimbalAdapter {
    val state: Flow<GimbalSnapshot>
    suspend fun setPitch(deg: Double): Result<Unit>
    suspend fun setYaw(deg: Double): Result<Unit>
}