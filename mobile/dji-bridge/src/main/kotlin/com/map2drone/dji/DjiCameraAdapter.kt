package com.map2drone.dji

import com.map2drone.m2d.camera.CameraAdapter
import com.map2drone.m2d.camera.CameraState
import com.map2drone.m2d.camera.CaptureEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Read-only DJI camera adapter. Fase 13B only surfaces the normalized capture
 * state from the [DjiSdkRuntime]; capture commands (shutter, interval, stop)
 * are intentionally NOT implemented — [AircraftError.NOT_IMPLEMENTED] until
 * Fase 13C enables photo capture.
 */
class DjiCameraAdapter(
    private val runtime: DjiSdkRuntime,
) : CameraAdapter {

    override val state: StateFlow<CameraState> = runtime.cameraState

    private val _captures = MutableSharedFlow<CaptureEvent>(extraBufferCapacity = 64)
    override val captures: Flow<CaptureEvent> = _captures.asSharedFlow()

    override suspend fun triggerShutter(): Result<Unit> = Result.failure(AircraftError.NOT_IMPLEMENTED)
    override suspend fun startIntervalCapture(intervalSeconds: Double): Result<Unit> = Result.failure(AircraftError.NOT_IMPLEMENTED)
    override suspend fun stopCapture(): Result<Unit> = Result.failure(AircraftError.NOT_IMPLEMENTED)
}