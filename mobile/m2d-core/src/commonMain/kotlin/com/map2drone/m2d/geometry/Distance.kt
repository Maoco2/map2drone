package com.map2drone.m2d.geometry

/** Distance in meters. */
@JvmInline
value class Distance(val meters: Double) {
    operator fun plus(other: Distance): Distance = Distance(meters + other.meters)
    operator fun minus(other: Distance): Distance = Distance(meters - other.meters)
    operator fun compareTo(other: Distance): Int = meters.compareTo(other.meters)
    operator fun times(factor: Double): Distance = Distance(meters * factor)

    companion object {
        val ZERO: Distance = Distance(0.0)
    }
}