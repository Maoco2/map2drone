package com.map2drone.m2d.camera

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Camera capture state. */
enum class CameraState {
    IDLE,
    CAPTURING_INTERVAL,
    CAPTURING_DISTANCE,
    TRIGGERING,
    FAULT,
}

/** A photo taken (or failed) during a flight session. */
data class CaptureEvent(
    val photoIndex: Int,
    val timestampMs: Long,
    val success: Boolean,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitudeMslMeters: Double? = null,
    val headingDeg: Double? = null,
)

/** SDK-agnostic camera interface. */
interface CameraAdapter {
    val state: StateFlow<CameraState>
    val captures: Flow<CaptureEvent>
    suspend fun triggerShutter(): Result<Unit>
    suspend fun startIntervalCapture(intervalSeconds: Double): Result<Unit>
    suspend fun stopCapture(): Result<Unit>
}