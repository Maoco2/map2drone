package com.map2drone.dji

import com.map2drone.m2d.gimbal.GimbalAdapter
import com.map2drone.m2d.gimbal.GimbalSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull

/**
 * Read-only DJI gimbal adapter. Fase 13B only surfaces the normalized attitude
 * from the [DjiSdkRuntime]; gimbal control commands are intentionally NOT
 * implemented — [AircraftError.NOT_IMPLEMENTED] until Fase 13C.
 */
class DjiGimbalAdapter(
    private val runtime: DjiSdkRuntime,
) : GimbalAdapter {

    override val state: Flow<GimbalSnapshot> = runtime.gimbalState.filterNotNull()

    override suspend fun setPitch(deg: Double): Result<Unit> = Result.failure(AircraftError.NOT_IMPLEMENTED)
    override suspend fun setYaw(deg: Double): Result<Unit> = Result.failure(AircraftError.NOT_IMPLEMENTED)
}