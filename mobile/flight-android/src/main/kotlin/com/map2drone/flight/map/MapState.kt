package com.map2drone.flight.map

import com.map2drone.m2d.geometry.Coordinate

/**
 * Display-only map model. The route/geometry comes straight from
 * [MissionDocument] — nothing is recomputed; the projection below is purely
 * presentational (equirectangular fit to the screen).
 */
data class MapState(
    val waypoints: List<Coordinate>,
    val home: Coordinate?,
    val currentPosition: Coordinate?,
    val currentWaypointIndex: Int?,
    val nextWaypointIndex: Int?,
    val headingDeg: Double?,
) {
    companion object {
        fun of(
            waypoints: List<Coordinate>,
            home: Coordinate?,
            position: Coordinate?,
            currentWaypointIndex: Int?,
            nextWaypointIndex: Int?,
            headingDeg: Double?,
        ): MapState = MapState(
            waypoints = waypoints,
            home = home,
            currentPosition = position,
            currentWaypointIndex = currentWaypointIndex,
            nextWaypointIndex = nextWaypointIndex,
            headingDeg = headingDeg,
        )
    }
}

/** Fase 14E — the fit projection over every point the map renders. */
fun MapState.fitProjection(): MapProjection {
    val all = buildList {
        addAll(waypoints)
        home?.let { add(it) }
        currentPosition?.let { add(it) }
    }
    return MapProjection.fit(all)
}

/**
 * Equirectangular projection of lat/lon into a normalized [0..1]x[0..1] space
 * fitted to the mission bounds (display only).
 */
data class MapProjection(
    val minLon: Double,
    val maxLon: Double,
    val minLat: Double,
    val maxLat: Double,
) {
    val cosLat: Double = kotlin.math.cos(((minLat + maxLat) / 2.0).toRadiansSafe())

    fun contains(waypoints: List<Coordinate>): Boolean = waypoints.isNotEmpty()

    fun x(lon: Double): Double = (lon - minLon) / (maxLon - minLon).coerceAtLeast(1e-9)

    fun y(lat: Double): Double = 1.0 - (lat - minLat) / (maxLat - minLat).coerceAtLeast(1e-9)

    fun project(point: Coordinate): Pair<Double, Double> = x(point.longitude) to y(point.latitude)

    companion object {
        fun fit(points: List<Coordinate>): MapProjection {
            if (points.isEmpty()) {
                return MapProjection(-1.0, 1.0, -1.0, 1.0)
            }
            var minLon = Double.MAX_VALUE
            var maxLon = -Double.MAX_VALUE
            var minLat = Double.MAX_VALUE
            var maxLat = -Double.MAX_VALUE
            for (p in points) {
                if (p.longitude < minLon) minLon = p.longitude
                if (p.longitude > maxLon) maxLon = p.longitude
                if (p.latitude < minLat) minLat = p.latitude
                if (p.latitude > maxLat) maxLat = p.latitude
            }
            val lonSpan = (maxLon - minLon).coerceAtLeast(1e-5)
            val latSpan = (maxLat - minLat).coerceAtLeast(1e-5)
            minLon -= lonSpan * 0.08
            maxLon += lonSpan * 0.08
            minLat -= latSpan * 0.08
            maxLat += latSpan * 0.08
            return MapProjection(minLon, maxLon, minLat, maxLat)
        }
    }
}

internal fun Double.toRadiansSafe(): Double = this * kotlin.math.PI / 180.0