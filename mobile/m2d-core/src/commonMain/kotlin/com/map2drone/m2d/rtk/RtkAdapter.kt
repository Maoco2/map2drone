package com.map2drone.m2d.rtk

import kotlinx.coroutines.flow.Flow

/** RTK fix state. */
enum class RtkStatus {
    NONE,
    SINGLE,
    FLOAT,
    RTK_FIXED,
}

/** RTK snapshot with baseline and accuracy when available. */
data class RtkSnapshot(
    val status: RtkStatus,
    val baselineMeters: Double? = null,
    val accuracyCm: Double? = null,
)

/** SDK-agnostic RTK interface (DJI / Simulator / Future). */
interface RtkAdapter {
    val status: Flow<RtkSnapshot>
}