package com.map2drone.flight.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import com.map2drone.flight.map.MapCamera
import com.map2drone.flight.map.MapState
import com.map2drone.flight.map.fitProjection
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Lightweight mission map: route, waypoints, home, current/next waypoint and the
 * aircraft position. Pure Canvas — no map SDK, no network, no geometry
 * recomputation (the route is straight from the MissionDocument). Colors come
 * from the semantic map tokens.
 */
@Composable
fun MissionMap(map: MapState, camera: MapCamera = MapCamera(), modifier: Modifier = Modifier) {
    val colors = LocalMap2DroneColors.current
    val projection = remember(map) { map.fitProjection() }
    Canvas(modifier = modifier) {
        // Grid background.
        drawRect(colors.mapBackground)
        val step = 32f
        var gx = 0f
        while (gx < size.width) {
            drawLine(colors.mapGrid, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
            gx += step
        }
        var gy = 0f
        while (gy < size.height) {
            drawLine(colors.mapGrid, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
            gy += step
        }

        if (map.waypoints.size < 2) {
            drawCircle(colors.mapRoutePending, radius = 6f, center = center, style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
            return@Canvas
        }

        fun project(p: com.map2drone.m2d.geometry.Coordinate): Offset {
            val (nx, ny) = projection.project(p)
            val (tx, ty) = camera.transform(nx.toFloat(), ny.toFloat())
            return Offset(tx * size.width, ty * size.height)
        }

        val points = map.waypoints.map(::project)
        val currentIdx = map.currentWaypointIndex ?: -1

        // Pending route (grey), from the current waypoint onward.
        val pendingStart = maxOf(currentIdx, 0)
        if (pendingStart < points.lastIndex) {
            drawRoute(points.subList(pendingStart, points.size), colors.mapRoutePending)
        }
        // Completed route (green), up to and including the current waypoint.
        if (currentIdx >= 1) {
            drawRoute(points.subList(0, currentIdx + 1), colors.mapRouteDone)
        }

        // Waypoints.
        points.forEachIndexed { i, p ->
            when (i) {
                map.currentWaypointIndex -> drawCircle(colors.mapWaypointCurrent, radius = 7f, center = p)
                map.nextWaypointIndex -> drawCircle(colors.mapWaypointNext, radius = 7f, center = p, style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
                else -> drawCircle(colors.mapWaypoint, radius = 4f, center = p)
            }
        }

        // Home marker.
        map.home?.let {
            val homeP = project(it)
            drawCircle(colors.mapHome, radius = 6f, center = homeP)
            drawRect(colors.mapBackground, topLeft = Offset(homeP.x - 2f, homeP.y - 2f), size = androidx.compose.ui.geometry.Size(4f, 4f))
        }

        // Aircraft position (triangle rotated by heading).
        map.currentPosition?.let { pos ->
            val p = project(pos)
            val heading = map.headingDeg ?: 0.0
            rotate(degrees = heading.toFloat(), pivot = p) {
                val path = Path().apply {
                    moveTo(p.x, p.y - 14f)
                    lineTo(p.x - 9f, p.y + 9f)
                    lineTo(p.x + 9f, p.y + 9f)
                    close()
                }
                drawPath(path, colors.mapAircraft)
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRoute(
    points: List<Offset>,
    color: androidx.compose.ui.graphics.Color,
) {
    if (points.size < 2) return
    val path = Path()
    path.moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size) {
        path.lineTo(points[i].x, points[i].y)
    }
    drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f))
}
