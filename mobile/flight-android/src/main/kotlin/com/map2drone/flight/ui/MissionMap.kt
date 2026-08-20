package com.map2drone.flight.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import com.map2drone.flight.map.MapProjection
import com.map2drone.flight.map.MapState

/**
 * Lightweight mission map: route, waypoints, home, current/next waypoint and the
 * simulated aircraft position. Pure Canvas — no map SDK, no network, no
 * geometry recomputation (the route is straight from the MissionDocument).
 */
@Composable
fun MissionMap(map: MapState, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val all = buildList {
            addAll(map.waypoints)
            map.home?.let { add(it) }
            map.currentPosition?.let { add(it) }
        }
        val projection = MapProjection.fit(all)

        // Grid background.
        drawRect(Color(0xFF0E1114))
        val gridColor = Color(0xFF1C222A)
        val step = 32f
        var gx = 0f
        while (gx < size.width) {
            drawLine(gridColor, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
            gx += step
        }
        var gy = 0f
        while (gy < size.height) {
            drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
            gy += step
        }

        if (map.waypoints.size < 2) {
            drawCircle(Color(0xFF55606A), radius = 6f, center = center, style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
            return@Canvas
        }

        fun project(p: com.map2drone.m2d.geometry.Coordinate): Offset {
            val (nx, ny) = projection.project(p)
            return Offset(nx.toFloat() * size.width, ny.toFloat() * size.height)
        }

        val points = map.waypoints.map(::project)
        val currentIdx = map.currentWaypointIndex ?: -1

        // Pending route (grey), from the current waypoint onward.
        val pendingStart = maxOf(currentIdx, 0)
        if (pendingStart < points.lastIndex) {
            drawRoute(points.subList(pendingStart, points.size), Color(0xFF55606A))
        }
        // Completed route (green), up to and including the current waypoint.
        if (currentIdx >= 1) {
            drawRoute(points.subList(0, currentIdx + 1), Color(0xFF2ECC71))
        }

        // Waypoints.
        points.forEachIndexed { i, p ->
            when (i) {
                map.currentWaypointIndex -> drawCircle(Color(0xFF3B82F6), radius = 7f, center = p)
                map.nextWaypointIndex -> drawCircle(Color(0xFF00D4FF), radius = 7f, center = p, style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
                else -> drawCircle(Color(0xFFD6DEE6), radius = 4f, center = p)
            }
        }

        // Home marker.
        map.home?.let {
            val homeP = project(it)
            drawCircle(Color.White, radius = 6f, center = homeP)
            drawRect(Color(0xFF0E1114), topLeft = Offset(homeP.x - 2f, homeP.y - 2f), size = androidx.compose.ui.geometry.Size(4f, 4f))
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
                drawPath(path, Color(0xFFF39C12))
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRoute(
    points: List<Offset>,
    color: Color,
) {
    if (points.size < 2) return
    val path = Path()
    path.moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size) {
        path.lineTo(points[i].x, points[i].y)
    }
    drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f))
}