"""Compare complete DJI Fly grids. Angles are degrees from the local east axis."""

import math
from dataclasses import dataclass
from typing import Callable

from pyproj import Geod
from shapely.geometry import Polygon

from app.schemas.schemas import GridResponse


@dataclass
class PendingGrid:
    samples: list[tuple[float, float]]
    finish: Callable[[list[float]], GridResponse]


def candidate_angles(polygon):
    shape = Polygon(polygon)
    if not shape.is_valid or shape.area <= 0:
        raise ValueError("El polígono de captura no es válido.")
    axes = {0.0, 90.0}
    for ring, limit in [(shape.minimum_rotated_rectangle.exterior, 1), (shape.exterior, 4)]:
        vertices = list(ring.coords)
        edges = [(x2 - x, y2 - y) for (x, y), (x2, y2) in zip(vertices, vertices[1:])]
        for dx, dy in sorted(edges, key=lambda e: -math.hypot(*e))[:limit]:
            angle = round(math.degrees(math.atan2(dy, dx)), 4) % 180
            axes.update((angle, round((angle + 90) % 180, 4)))
    return sorted(axes | set(range(0, 180, 10)))


def rank_grid(req, result):
    pts = result.waypoints
    geod = Geod(ellps="WGS84")
    home = 0.0
    if req.home_latitude is not None and req.home_longitude is not None:
        home = sum(
            geod.inv(req.home_longitude, req.home_latitude, p.longitude, p.latitude)[2] for p in (pts[0], pts[-1])
        )
    # Compare distances at planned speed, including terrain grades. Not a prediction of RTH behaviour.
    climb = 0.0
    extra = 0.0
    for a, b in zip(pts, pts[1:]):
        dz = abs(a.altitude - b.altitude)
        if dz:
            horizontal = geod.inv(a.longitude, a.latitude, b.longitude, b.latitude)[2]
            extra += math.hypot(horizontal, dz) - horizontal
            climb += dz
    seconds = (result.total_distance + home + extra) / result.recommended_speed_ms
    return seconds, len(pts), climb, home, result


def choose_grid(req, polygon, prepare, provider):
    prepared = []
    cross = req.grid_type == "cross"
    failures = []
    unique = {}
    angles = candidate_angles(polygon)
    strategies = ("nearest", "joint", "short") if cross else ("nearest",)
    for strategy, angle in ((s, a) for s in strategies for a in angles):
        try:
            candidate = prepare(angle, strategy)
            if candidate is None:
                continue
        except ValueError as exc:
            failures.append(str(exc))
            continue
        if len(unique) + len(candidate.samples) > 200000 and len(set(candidate.samples).union(unique)) > 200000:
            if strategy != "nearest":
                continue
            raise ValueError("Demasiadas muestras para comparar en AUTO. Fija el ángulo o divide el área.")
        prepared.append(candidate)
        unique.update(dict.fromkeys(candidate.samples))
    if unique:
        heights = provider.get_elevations(list(unique))
        if len(heights) != len(unique):
            raise ValueError("DEM incompleto al comparar orientaciones.")
        unique.update(zip(unique, heights))
    valid = []
    terrain_errors = []
    for candidate in prepared:
        try:
            result = candidate.finish([unique[p] for p in candidate.samples])
            valid.append(rank_grid(req, result))
        except ValueError as exc:
            terrain_errors.append(str(exc))
    if not valid:
        failures.extend(terrain_errors)
        raise ValueError(failures[-1] if failures else "No hay una orientación válida.")
    # Prefer one KMZ. Within 2% of the fastest eligible route, save points and vertical travel.
    eligible = [v for v in valid if v[1] <= 200] or valid
    if not cross and req.home_latitude is not None and (req.turn_radius or {}).get("fly_native"):
        geod = Geod(ellps="WGS84")
        for item in eligible:
            result = item[4]
            wp = result.waypoints[0]
            distance = geod.inv(req.home_longitude, req.home_latitude, wp.longitude, wp.latitude)[2]
            result.turn_radius_result["fly_route"]["start_distance_m"] = round(distance, 1)
        nearest = min(v[4].turn_radius_result["fly_route"]["start_distance_m"] for v in eligible)
        eligible = [v for v in eligible if v[4].turn_radius_result["fly_route"]["start_distance_m"] == nearest]
    fastest = min(v[0] for v in eligible)
    def preference(v):
        if cross:
            link = v[4].turn_radius_result["fly_route"]["cross"]["distance_m"]
            # Within the same time budget, trade one waypoint for at most one second of transit.
            return (v[0] + link / v[4].recommended_speed_ms + v[1], link, v[0], v[2], v[4].sweep_deg)
        return (v[1], v[2], v[0], v[4].sweep_deg)

    seconds, _, relief, home, best = min(
        (v for v in eligible if v[0] <= fastest * 1.02),
        key=preference,
    )
    best.turn_radius_result["fly_route"]["auto"] = dict(
        compared=len({v[4].sweep_deg for v in valid}),
        **({"routes_compared": len(valid)} if cross else {}),
        home_distance_m=round(home, 1) if req.home_latitude is not None else None,
        profile_change_m=round(relief, 1),
        comparison_seconds=round(seconds, 1),
    )
    return best
