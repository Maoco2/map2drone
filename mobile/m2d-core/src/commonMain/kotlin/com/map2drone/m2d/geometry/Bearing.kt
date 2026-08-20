package com.map2drone.m2d.geometry

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** In-house geodesy (haversine + initial bearing + destination), no GIS library. */
object Geodesy {
    const val EARTH_RADIUS_METERS: Double = 6_371_000.0

    private fun toRadians(degrees: Double): Double = degrees * PI / 180.0
    private fun toDegrees(radians: Double): Double = radians * 180.0 / PI

    /** Great-circle distance in meters (haversine). */
    fun haversineMeters(a: Coordinate, b: Coordinate): Double {
        val dLat = toRadians(b.latitude - a.latitude)
        val dLon = toRadians(b.longitude - a.longitude)
        val lat1 = toRadians(a.latitude)
        val lat2 = toRadians(b.latitude)
        val h = sin(dLat / 2.0).pow(2.0) +
            cos(lat1) * cos(lat2) * sin(dLon / 2.0).pow(2.0)
        return 2.0 * EARTH_RADIUS_METERS * asin(sqrt(h))
    }

    /** Initial bearing from a to b, in degrees [0, 360). */
    fun bearingDeg(a: Coordinate, b: Coordinate): Double {
        val lat1 = toRadians(a.latitude)
        val lat2 = toRadians(b.latitude)
        val dLon = toRadians(b.longitude - a.longitude)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        val deg = toDegrees(atan2(y, x))
        return (deg + 360.0) % 360.0
    }

    /** Point at bearing (degrees) and distance (meters) from origin. */
    fun destination(origin: Coordinate, bearingDeg: Double, distanceMeters: Double): Coordinate {
        val brng = toRadians(bearingDeg)
        val lat1 = toRadians(origin.latitude)
        val lon1 = toRadians(origin.longitude)
        val angular = distanceMeters / EARTH_RADIUS_METERS
        val lat2 = asin(sin(lat1) * cos(angular) + cos(lat1) * sin(angular) * cos(brng))
        val lon2 = lon1 + atan2(
            sin(brng) * sin(angular) * cos(lat1),
            cos(angular) - sin(lat1) * sin(lat2),
        )
        val lonDeg = (toDegrees(lon2) + 540.0) % 360.0 - 180.0
        return Coordinate(toDegrees(lat2), lonDeg)
    }
}