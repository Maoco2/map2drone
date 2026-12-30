"""
Map2Drone Planning Engine
Polygon-aware lawnmower algorithm with optimal sweep angle.
Flight lines are clipped to the polygon boundary and the sweep
angle is optimized to minimize total flight time.
Supports terrain-follow (AGL) altitude mode via SRTM DEM.
"""

import math
from typing import Optional, Sequence

from app.core.photogrammetry.capture_interval import (
    build_capture_interval_block,
    compute_minimum_plausible_agl,
)
from app.models.schemas import Drone
from app.modules.planning.continuous import orient_from_home, prepare_path, start_native_grid
from app.modules.planning.core.camera import get_camera_required
from app.modules.planning.core.metrics import calculate_mission_metrics
from app.modules.planning.core.photo_points import annotate_photo_points, photo_points_to_dicts
from app.modules.planning.core.photogrammetry import calc_footprint, calc_gsd
from app.modules.planning.core.spacing import calculate_line_spacing, calculate_photo_spacing
from app.modules.planning.core.speed import calculate_recommended_speed
from app.modules.planning.core.survey import plan_survey
from app.modules.planning.cross_grid import join_sweeps, orient_pair
from app.modules.planning.elevation import ElevationProvider, create_provider
from app.modules.planning.orientation import PendingGrid, choose_grid
from app.schemas.schemas import GridRequest, GridResponse, GSDRequest, GSDResponse, WaypointSchema

# ---------------------------------------------------------------------------
# Camera helpers
# ---------------------------------------------------------------------------

# `calc_gsd` / `calc_footprint` are re-exported from the Planning Core. They
# remain importable from here (`app.modules.planning.engine`) for
# backward compatibility with existing tests and callers.


def compute_gsd(req: GSDRequest, db_session) -> GSDResponse:
    camera = get_camera_required(db_session, req.camera_id)
    gsd = calc_gsd(req.altitude, camera.focal_length_mm, camera.pixel_size_um)
    fw, fh = calc_footprint(gsd, camera.image_width_px, camera.image_height_px)
    return GSDResponse(gsd=round(gsd, 4), footprint_width=round(fw, 2), footprint_height=round(fh, 2))


# ---------------------------------------------------------------------------
# Coordinate helpers
# ---------------------------------------------------------------------------


def _extract_polygon_coords(polygon: dict) -> list[list[float]]:
    raw = polygon.get("coordinates", [[]])[0]
    if not isinstance(raw, list):
        raise ValueError("Invalid polygon coordinates format")
    coords: list[list[float]] = []
    for p in raw:
        if isinstance(p, (list, tuple)) and len(p) >= 2:
            coords.append([float(p[0]), float(p[1])])
    if len(coords) < 3:
        raise ValueError("Polygon must have at least 3 valid coordinate pairs")
    return coords


def _lnglat_to_meters(coords: Sequence[Sequence[float]], center_lat: float, center_lon: float) -> list[list[float]]:
    deg_to_m = 111320.0
    cos_clat = math.cos(math.radians(center_lat))
    result = []
    for lng, lat in coords:
        dx = (lng - center_lon) * deg_to_m * cos_clat
        dy = (lat - center_lat) * deg_to_m
        result.append([dx, dy])
    return result


def _meters_to_lnglat(coords_m: Sequence[Sequence[float]], center_lat: float, center_lon: float) -> list[list[float]]:
    deg_to_m = 111320.0
    cos_clat = math.cos(math.radians(center_lat))
    result = []
    for x, y in coords_m:
        lng = x / (deg_to_m * cos_clat) + center_lon
        lat = y / deg_to_m + center_lat
        result.append([lng, lat])
    return result


def _rotate_points(points: Sequence[Sequence[float]], angle_deg: float) -> list[list[float]]:
    a = math.radians(angle_deg)
    c, s = math.cos(a), math.sin(a)
    return [[x * c - y * s, x * s + y * c] for x, y in points]


# ---------------------------------------------------------------------------
# Line-polygon intersection (horizontal scan lines in local frame)
# ---------------------------------------------------------------------------


def _horizontal_segments_inside(polygon_m: Sequence[Sequence[float]], y: float) -> list[tuple[float, float]]:
    """Return (x_start, x_end) pairs where a horizontal line at *y* is inside *polygon_m*."""
    xs: list[float] = []
    n = len(polygon_m)
    for i in range(n):
        x1, y1 = polygon_m[i]
        x2, y2 = polygon_m[(i + 1) % n]

        if abs(y2 - y1) < 1e-12:
            if abs(y - y1) < 1e-9:
                xs.append(x1)
                xs.append(x2)
            continue

        if (y1 <= y <= y2) or (y2 <= y <= y1):
            t = (y - y1) / (y2 - y1)
            x = x1 + t * (x2 - x1)
            xs.append(x)

    if len(xs) < 2:
        return []

    xs.sort()
    unique = [xs[0]]
    for x in xs[1:]:
        if abs(x - unique[-1]) > 1e-9:
            unique.append(x)
    return [(unique[i], unique[i + 1]) for i in range(0, len(unique) - 1, 2)]


# ---------------------------------------------------------------------------
# Optimal sweep angle
# ---------------------------------------------------------------------------


def _estimate_total_distance(
    polygon_m: Sequence[Sequence[float]],
    angle_deg: float,
    line_spacing_m: float,
    photo_spacing_m: float,
) -> float:
    """Quick distance estimate for a given sweep angle (used during optimisation)."""
    rot = _rotate_points(polygon_m, -angle_deg)
    ys = [p[1] for p in rot]
    min_y, max_y = min(ys), max(ys)
    range_y = max_y - min_y
    if range_y < 1e-6:
        return 0.0

    num_lines = max(2, int(range_y / line_spacing_m))
    total = 0.0
    prev_end: tuple[float, float] | None = None

    for i in range(num_lines):
        y = min_y + (i + 0.5) / num_lines * range_y
        segs = _horizontal_segments_inside(rot, y)
        if not segs:
            continue

        seg = segs[0]
        seg_len = seg[1] - seg[0]
        if seg_len < photo_spacing_m:
            continue

        if i % 2 == 0:
            sx, ex = seg[0], seg[1]
        else:
            sx, ex = seg[1], seg[0]

        total += abs(ex - sx)
        if prev_end is not None:
            dx = sx - prev_end[0]
            dy = y - prev_end[1]
            total += math.sqrt(dx * dx + dy * dy)
        prev_end = (ex, y)

    return total


def _find_optimal_angle(
    polygon_m: Sequence[Sequence[float]],
    line_spacing_m: float,
    photo_spacing_m: float,
) -> float:
    """Brute-force search for sweep angle that minimises flight distance."""
    candidates = list(range(0, 180, 10))  # coarse
    best_angle = 0.0
    best_dist = float("inf")
    for a in candidates:
        d = _estimate_total_distance(polygon_m, a, line_spacing_m, photo_spacing_m)
        if d < best_dist:
            best_dist = d
            best_angle = float(a)

    return best_angle


# ---------------------------------------------------------------------------
# Main grid algorithm
# ---------------------------------------------------------------------------


def _point_inside_polygon(x: float, y: float, polygon: Sequence[Sequence[float]]) -> bool:
    """Ray casting test."""
    inside = False
    n = len(polygon)
    j = n - 1
    for i in range(n):
        xi, yi = polygon[i]
        xj, yj = polygon[j]
        if ((yi > y) != (yj > y)) and (x < (xj - xi) * (y - yi) / (yj - yi) + xi):
            inside = not inside
        j = i
    return inside


# ---------------------------------------------------------------------------
# Scan line segment computation
# ---------------------------------------------------------------------------


def _flight_lines_to_geojson(segments: list[dict]) -> dict:
    """EPSG:4326 FeatureCollection of the grid scan lines (one per segment)."""
    features = []
    for i, seg in enumerate(segments):
        features.append(
            {
                "type": "Feature",
                "id": f"cl_{i}",
                "geometry": {
                    "type": "LineString",
                    "coordinates": [[seg["entry_lng"], seg["entry_lat"]], [seg["exit_lng"], seg["exit_lat"]]],
                },
                "properties": {"type": "scan", "line": i},
            }
        )
    return {"type": "FeatureCollection", "features": features}


def _compute_line_segments(
    poly_m: list[list[float]],
    sweep_deg: float,
    line_spacing_m: float,
    photo_spacing_m: float,
    center_lat: float,
    center_lon: float,
    strict_spacing: bool = False,
) -> tuple[list[dict], int]:
    """Compute scan line segments (entry/exit) for a given sweep angle.

    Returns (segments, num_lines) where each segment dict contains:
      entry_lat, entry_lng, exit_lat, exit_lng, heading, seg_len,
      num_photos, y_rot, entry_x_rot, exit_x_rot.
    """
    poly_rot = _rotate_points(poly_m, -sweep_deg)
    ys = [p[1] for p in poly_rot]
    min_y, max_y = min(ys), max(ys)
    range_y = max_y - min_y
    num_lines = max(2, int(range_y / line_spacing_m))
    if strict_spacing:
        num_lines = max(2, math.ceil(range_y / line_spacing_m))
        spacing = range_y / 2 if range_y <= line_spacing_m else line_spacing_m
    segments: list[dict] = []

    for i in range(num_lines):
        y = min_y + (i + 0.5) / num_lines * range_y
        if strict_spacing:
            y = (min_y + max_y) / 2 + (i - (num_lines - 1) / 2) * spacing
        segs = _horizontal_segments_inside(poly_rot, y)
        if strict_spacing and len(segs) != 1:
            raise ValueError("Divide el área en franjas simples para los giros continuos.")
        if not segs:
            continue
        seg = segs[0]
        seg_len = abs(seg[1] - seg[0])
        num_photos = max(1, int(seg_len / photo_spacing_m)) if seg_len >= photo_spacing_m else 0
        if seg_len < 1:
            continue

        if i % 2 == 0:
            entry_x, exit_x = seg[0], seg[1]
        else:
            entry_x, exit_x = seg[1], seg[0]

        entry_x_m, entry_y_m = _rotate_points([[entry_x, y]], sweep_deg)[0]
        entry_lng, entry_lat = _meters_to_lnglat([[entry_x_m, entry_y_m]], center_lat, center_lon)[0]
        exit_x_m, exit_y_m = _rotate_points([[exit_x, y]], sweep_deg)[0]
        exit_lng, exit_lat = _meters_to_lnglat([[exit_x_m, exit_y_m]], center_lat, center_lon)[0]

        heading = (90 - sweep_deg) % 360 if i % 2 == 0 else (90 - sweep_deg + 180) % 360

        segments.append(
            {
                "i": i,
                "entry_lat": entry_lat,
                "entry_lng": entry_lng,
                "exit_lat": exit_lat,
                "exit_lng": exit_lng,
                "heading": heading,
                "seg_len": seg_len,
                "num_photos": num_photos,
                "y_rot": y,
                "entry_x_rot": entry_x,
                "exit_x_rot": exit_x,
            }
        )

    return segments, num_lines


# ---------------------------------------------------------------------------
# Waypoint generation strategies
# ---------------------------------------------------------------------------


def _photo_waypoints_from_segments(
    segments: list[dict],
    sweep_deg: float,
    altitude: float,
    center_lat: float,
    center_lon: float,
    min_spacing_m: float = 0,
) -> list[WaypointSchema]:
    """Legacy mode: one waypoint per photo position."""
    wps: list[WaypointSchema] = []
    for seg in segments:
        n = seg["num_photos"]
        if n < 1:
            continue
        for j in range(n):
            frac = (j + 0.5) / n
            x_rot = seg["entry_x_rot"] + frac * (seg["exit_x_rot"] - seg["entry_x_rot"])
            x_m, y_m = _rotate_points([[x_rot, seg["y_rot"]]], sweep_deg)[0]
            lng, lat = _meters_to_lnglat([[x_m, y_m]], center_lat, center_lon)[0]
            if min_spacing_m > 0 and wps:
                dx = (lng - wps[-1].longitude) * 111320 * math.cos(math.radians(lat))
                dy = (lat - wps[-1].latitude) * 111320
                if math.sqrt(dx * dx + dy * dy) < min_spacing_m:
                    continue
            wps.append(
                WaypointSchema(
                    latitude=lat,
                    longitude=lng,
                    altitude=altitude,
                    heading=seg["heading"],
                    action_type=1,
                )
            )
    return wps


def _vertex_waypoints_from_segments(
    segments: list[dict],
    altitude: float,
) -> list[WaypointSchema]:
    """Takeoff mode: two waypoints per scan line (entry + exit). No photo actions."""
    wps: list[WaypointSchema] = []
    for seg in segments:
        wps.append(
            WaypointSchema(
                latitude=seg["entry_lat"],
                longitude=seg["entry_lng"],
                altitude=altitude,
                heading=seg["heading"],
                action_type=-1,
            )
        )
        wps.append(
            WaypointSchema(
                latitude=seg["exit_lat"],
                longitude=seg["exit_lng"],
                altitude=altitude,
                heading=seg["heading"],
                action_type=-1,
            )
        )
    return wps


def _terrain_waypoints_from_segments(
    segments: list[dict],
    sweep_deg: float,
    altitude: float,
    center_lat: float,
    center_lon: float,
    elevation_provider: Optional[ElevationProvider] = None,
    sample_interval_m: float = 10,
    elevation_threshold: float = 5,
    min_spacing_m: float = 0,
    ref_ground: Optional[float] = None,
) -> tuple[list[WaypointSchema], float, list[float]]:
    """Ground mode: vertex waypoints + additional waypoints at DEM break points.

    Returns (waypoints, ref_ground, ground_elevations) where ref_ground is the
    elevation used as the terrain reference for altitude calculation and
    ground_elevations is the raw DEM sample list for the conservative
    capture-interval footprint.
    """
    if not segments:
        return [], ref_ground or 0.0, []

    dem_samples: list[tuple[float, float, float]] = []

    for seg in segments:
        n = max(2, int(seg["seg_len"] / sample_interval_m))
        for j in range(n):
            frac = j / (n - 1)
            x_rot = seg["entry_x_rot"] + frac * (seg["exit_x_rot"] - seg["entry_x_rot"])
            x_m, y_m = _rotate_points([[x_rot, seg["y_rot"]]], sweep_deg)[0]
            lng, lat = _meters_to_lnglat([[x_m, y_m]], center_lat, center_lon)[0]
            dem_samples.append((lat, lng, seg["heading"]))

    pts = [(lat, lng) for lat, lng, _ in dem_samples]
    elevations = elevation_provider.get_elevations(pts) if elevation_provider else [0.0] * len(pts)

    if not elevations or max(elevations) <= 0:
        return _vertex_waypoints_from_segments(segments, altitude), ref_ground or 0.0, elevations

    if ref_ground is None:
        ref_ground = elevations[0]

    wps: list[WaypointSchema] = []
    sample_idx = 0

    for seg_idx, seg in enumerate(segments):
        n = max(2, int(seg["seg_len"] / sample_interval_m))
        last_break_elev = elevations[sample_idx]

        for j in range(n):
            lat, lng, hdg = dem_samples[sample_idx]
            elev = elevations[sample_idx]
            adj_alt = altitude + (elev - ref_ground)
            sample_idx += 1

            should_add = j == 0 or j == n - 1 or abs(elev - last_break_elev) > elevation_threshold
            if not should_add:
                continue

            if min_spacing_m > 0 and wps:
                dx = (lng - wps[-1].longitude) * 111320 * math.cos(math.radians(lat))
                dy = (lat - wps[-1].latitude) * 111320
                if j != 0 and j != n - 1 and math.sqrt(dx * dx + dy * dy) < min_spacing_m:
                    last_break_elev = elev
                    continue

            wps.append(
                WaypointSchema(
                    latitude=lat,
                    longitude=lng,
                    altitude=adj_alt,
                    heading=hdg,
                    action_type=-1,
                    elevation_msnm=elev,
                    agl=altitude,
                )
            )
            if j != n - 1:
                last_break_elev = elev

    return wps, ref_ground, elevations


# ---------------------------------------------------------------------------
# Main grid entry point
# ---------------------------------------------------------------------------


def compute_grid(req: GridRequest, db_session) -> GridResponse:
    camera = get_camera_required(db_session, req.camera_id)

    drone = None
    recommended_speed_ms = 10.0
    if req.drone_id:
        drone = db_session.query(Drone).filter(Drone.id == req.drone_id).first()

    # Shutter-limited speed (Planning Core)
    gsd = calc_gsd(req.altitude, camera.focal_length_mm, camera.pixel_size_um)
    recommended_speed_ms = calculate_recommended_speed(
        gsd,
        camera.shutter_speed_s,
        camera.shutter_type,
        drone_max_speed_ms=drone.max_speed_ms if drone else None,
    )

    # 1. Polygon in geographic coords
    poly_geo = _extract_polygon_coords(req.polygon)

    fw, fh = calc_footprint(gsd, camera.image_width_px, camera.image_height_px)

    line_spacing_m = calculate_line_spacing(fw, req.overlap_lateral)
    photo_spacing_m = calculate_photo_spacing(fh, req.overlap_frontal)

    if (req.turn_radius or {}).get("fly_continuous") is True and req.altitude_mode == "ground":
        margin = max(1.0, min(5.0, (req.dem_resolution_m or 30.0) * 0.17))
        line_spacing_m *= (req.altitude - margin) / req.altitude
    # 2. Convert to local metres
    lats = [p[1] for p in poly_geo]
    lons = [p[0] for p in poly_geo]
    center_lat = (min(lats) + max(lats)) / 2
    center_lon = (min(lons) + max(lons)) / 2
    poly_m = _lnglat_to_meters(poly_geo, center_lat, center_lon)

    continuous = (req.turn_radius or {}).get("fly_continuous") is True
    provider = create_provider() if req.altitude_mode == "ground" else None

    def prepare(angle, strategy="nearest"):
        return _grid_at_angle(
            req, camera, drone, recommended_speed_ms, gsd, fw, fh, line_spacing_m, photo_spacing_m,
            center_lat, center_lon, poly_m, angle, provider, strategy,
        )

    if continuous and req.rotation_deg is None:
        return choose_grid(req, poly_m, prepare, provider)
    angle = req.rotation_deg if req.rotation_deg is not None else _find_optimal_angle(
        poly_m, line_spacing_m, photo_spacing_m
    )
    pending = prepare(angle)
    return pending.finish(provider.get_elevations(pending.samples) if pending.samples else [])


def _grid_at_angle(
    req, camera, drone, recommended_speed_ms, gsd, fw, fh, line_spacing_m, photo_spacing_m,
    center_lat, center_lon, poly_m, sweep_deg, elevation_provider, strategy,
) -> PendingGrid | None:
    warnings: list[str] = []
    # 3b. For cross grid, generate both angles
    angle_a = sweep_deg
    angle_b = sweep_deg + 90 if req.grid_type == "cross" else None

    continuous = (req.turn_radius or {}).get("fly_continuous") is True
    if continuous and (req.drone_id != "dji-lito-x1" or req.camera_id != "cam-lito-x1-12mp"
                       or req.grid_type not in ("simple", "cross")
                       or req.turn_radius.get("mode") not in ("AUTO", "MANUAL")
                       or req.altitude_mode not in ("takeoff", "ground") or req.capture_mode != "TIME"):
        raise ValueError("Usa Lito X1, captura por tiempo y giros AUTO o MANUAL.")
    segments_a, lines_a = _compute_line_segments(
        poly_m,
        angle_a,
        line_spacing_m,
        photo_spacing_m,
        center_lat,
        center_lon,
        strict_spacing=continuous,
    )
    target_spacing = line_spacing_m
    if continuous:
        if len(req.polygon.get("coordinates", [])) != 1:
            raise ValueError("Usa un polígono simple sin huecos para los giros exteriores.")
        if len(segments_a) != lines_a or lines_a < 2:
            raise ValueError("Pasadas insuficientes o incompletas.")
        line_spacing_m = segments_a[1]["y_rot"] - segments_a[0]["y_rot"]
        orient_from_home(segments_a, req.home_latitude, req.home_longitude)
        if angle_b is None and req.home_latitude is not None and req.turn_radius.get("fly_native") is True:
            home = _lnglat_to_meters([[req.home_longitude, req.home_latitude]], center_lat, center_lon)
            start_native_grid(segments_a, req.home_latitude, req.home_longitude,
                              _rotate_points(home, -angle_a)[0][0], photo_spacing_m)
    all_segments = list(segments_a)
    total_lines = lines_a

    if angle_b is not None:
        segments_b, lines_b = _compute_line_segments(
            poly_m,
            angle_b,
            target_spacing,
            photo_spacing_m,
            center_lat,
            center_lon,
            strict_spacing=continuous,
        )
        if continuous:
            if len(segments_b) != lines_b or lines_b < 2:
                raise ValueError("Pasadas incompletas en el segundo barrido.")
            orient_from_home(segments_b, segments_a[-1]["exit_lat"], segments_a[-1]["exit_lng"])
            if strategy != "nearest":
                if not orient_pair(req, segments_a, segments_b, strategy):
                    return None
                all_segments = list(segments_a)
            spacing_b = abs(segments_b[1]["y_rot"] - segments_b[0]["y_rot"])
            line_spacing_m = min(line_spacing_m, spacing_b)
        all_segments.extend(segments_b)
        total_lines += lines_b

    # 4. Determine waypoint mode from altitude_mode
    wp_mode = {"takeoff": "vertex", "ground": "terrain"}.get(req.altitude_mode, "photo")

    # 4b. Create elevation provider for terrain mode
    dem_sample_interval = 10.0
    dem_elevation_threshold = 5.0
    if wp_mode == "terrain":
        # SRTM ~30m: sample every 20m, threshold 5m
        res = req.dem_resolution_m or 30.0
        dem_sample_interval = max(2.0, min(20.0, res * 0.67))
        dem_elevation_threshold = max(1.0, min(5.0, res * 0.17))

    # 5. Generate waypoints
    min_wp_spacing = line_spacing_m
    if wp_mode == "photo":
        waypoints = _photo_waypoints_from_segments(
            segments_a, angle_a, req.altitude, center_lat, center_lon, min_spacing_m=min_wp_spacing
        )
        if angle_b is not None:
            waypoints_b = _photo_waypoints_from_segments(
                segments_b, angle_b, req.altitude, center_lat, center_lon, min_spacing_m=min_wp_spacing
            )
            waypoints.extend(waypoints_b)
        photo_count = len(waypoints)
    elif wp_mode == "vertex" or continuous:
        waypoints = _vertex_waypoints_from_segments(segments_a, req.altitude)
        if angle_b is not None:
            waypoints_b = _vertex_waypoints_from_segments(segments_b, req.altitude)
            waypoints.extend(waypoints_b)
        photo_count = sum(s["num_photos"] for s in all_segments)
    else:  # "terrain"
        terrain_elevations: list[float] = []
        waypoints, ref_ground, elev_a = _terrain_waypoints_from_segments(
            segments_a,
            angle_a,
            req.altitude,
            center_lat,
            center_lon,
            elevation_provider=elevation_provider,
            sample_interval_m=dem_sample_interval,
            elevation_threshold=dem_elevation_threshold,
            min_spacing_m=min_wp_spacing,
        )
        terrain_elevations.extend(elev_a)
        if angle_b is not None:
            waypoints_b, _, elev_b = _terrain_waypoints_from_segments(
                segments_b,
                angle_b,
                req.altitude,
                center_lat,
                center_lon,
                elevation_provider=elevation_provider,
                sample_interval_m=dem_sample_interval,
                elevation_threshold=dem_elevation_threshold,
                min_spacing_m=min_wp_spacing,
                ref_ground=ref_ground,
            )
            waypoints.extend(waypoints_b)
            terrain_elevations.extend(elev_b)
        if not any(e > 0 for e in terrain_elevations):
            warnings.append(
                "Elevation data unavailable — Ground (AGL) mode used vertex waypoints "
                "at flight-line corners; the capture interval assumes the requested "
                "altitude since terrain relief could not be verified."
            )
        photo_count = sum(s["num_photos"] for s in all_segments)

    # Validate
    approx_wp = len(waypoints)
    if approx_wp > 200000:
        raise ValueError(
            f"Area too large: ~{approx_wp} waypoints estimated. "
            f"Increase altitude ({req.altitude}m) or reduce overlap "
            f"({req.overlap_frontal}%/{req.overlap_lateral}%)."
        )
    if len(waypoints) < 2:
        raise ValueError("Polygon too small for the selected parameters")

    # Universal capture interval recommendation (front overlap -> photo interval)
    # Terrain-follow waypoints track the reference ground at the requested AGL;
    # the conservative minimum footprint only subtracts a small DEM slop so the
    # requested front overlap is kept even where the drone gets closer to the
    # ground than the planned altitude.
    ci_agl = req.altitude
    if wp_mode == "terrain" and continuous:
        ci_agl = req.altitude - dem_elevation_threshold
    elif wp_mode == "terrain":
        ci_agl = compute_minimum_plausible_agl(
            requested_agl_m=req.altitude,
            ground_elevations=terrain_elevations if terrain_elevations else [],
            terrain_slop_m=dem_elevation_threshold,
        )
    gsd_ci = calc_gsd(ci_agl, camera.focal_length_mm, camera.pixel_size_um)
    _, fh_ci = calc_footprint(gsd_ci, camera.image_width_px, camera.image_height_px)

    cross = continuous and angle_b is not None
    survey = plan_survey(
        req=req, camera=camera, speed=recommended_speed_ms, footprint=fh_ci,
        line_spacing=line_spacing_m, waypoints=waypoints[:2 * lines_a] if cross else waypoints,
        mission_type="AREA_GRID",
        lengths=(s["seg_len"] for s in all_segments), photo_spacing=photo_spacing_m,
        photo_count=photo_count, waypoint_mode=wp_mode,
    )
    recommended_speed_ms = survey.speed
    ci = survey.capture
    turn_plan = survey.turns
    turn_radius_warnings = turn_plan.warnings if turn_plan else []
    photo_count = survey.photo_count
    photo_spacing_m = survey.photo_spacing

    locations = []
    finish_path = None
    if continuous:
        if (survey.photo_spacing > fh_ci * (1 - req.overlap_frontal / 100) + 1e-6
                or line_spacing_m > fw * ci_agl / req.altitude * (1 - req.overlap_lateral / 100) + 1e-6):
            raise ValueError("La orientación no cumple el traslape solicitado.")

        def to_geo(x, y):
            return _meters_to_lnglat(_rotate_points([[x, y]], angle_a), center_lat, center_lon)[0]

        locations, finish_path = prepare_path(
            req, segments_a, turn_plan, survey.speed, to_geo, dem_sample_interval,
            _rotate_points(poly_m, -angle_a),
        )

        if cross:
            second = plan_survey(
                req=req, camera=camera, speed=survey.speed, footprint=fh_ci,
                line_spacing=line_spacing_m, waypoints=waypoints[2 * lines_a:], mission_type="AREA_GRID",
                lengths=(s["seg_len"] for s in segments_b), photo_spacing=photo_spacing_m,
                photo_count=0, waypoint_mode=wp_mode,
            )
            if second.speed != survey.speed or abs(second.photo_spacing - photo_spacing_m) > 1e-6:
                raise ValueError("Los barridos requieren velocidades o intervalos diferentes.")

            def to_geo_b(x, y):
                return _meters_to_lnglat(_rotate_points([[x, y]], angle_b), center_lat, center_lon)[0]

            other = prepare_path(
                req, segments_b, second.turns, survey.speed, to_geo_b, dem_sample_interval,
                _rotate_points(poly_m, -angle_b),
            )
            locations, finish_path = join_sweeps(
                req, (locations, finish_path), other, turn_plan, second.turns,
                segments_a[-1], segments_b[0], dem_sample_interval, angle_b,
            )
            warnings.append("Rejilla cruzada experimental. Verifica en tierra el enlace entre barridos en DJI Fly.")

    def finish(samples):
        route, profile = finish_path(samples) if finish_path else (waypoints, None)
        if continuous:
            if len(route) > 200:
                warnings.append(
                    f"DJI Fly necesita dividir la misión. Quedaron {len(route)} puntos y caben 200 por KMZ."
                )
            extent = max(t.metadata["outside_m"] for t in turn_plan.turns)
            warnings.append(
                f"Giros exteriores hasta {extent:.1f} m más allá del extremo más largo de cada par. "
                "Revisa todo el recorrido."
            )
        tr = turn_plan.model_dump(mode="json") if turn_plan else None
        if continuous:
            tr["fly_route"] = profile
        wps_geo_heading = [(w.longitude, w.latitude, w.heading) for w in route]
        metrics = calculate_mission_metrics(
            wps_geo_heading,
            speed_mps=recommended_speed_ms,
            num_lines=total_lines,
            turn_plan=None if continuous else turn_plan,
            **({"turn_overhead_s_per_line": 0} if continuous else {}),
            drone_flight_time_min=drone.flight_time_min if drone else None,
        )
        total_distance = metrics.total_distance_m
        estimated_time_sec = metrics.total_time_s
        battery_count = metrics.battery_count

        # Authoritative output geometry + photo points (EPSG:4326)
        photo_points = photo_points_to_dicts(annotate_photo_points(route, recommended_speed_ms))

        return GridResponse(
            waypoints=route,
            total_distance=round(total_distance, 2),
            estimated_time_sec=round(estimated_time_sec, 1),
            photo_count=photo_count,
            battery_count=battery_count,
            gsd=round(gsd, 4),
            footprint_width=round(fw, 2),
            footprint_height=round(fh, 2),
            line_spacing=round(line_spacing_m, 2),
            photo_spacing=round(photo_spacing_m, 2),
            recommended_speed_ms=round(recommended_speed_ms, 2),
            speed_limiting_factor=survey.limiting_factor,
            sweep_deg=round(sweep_deg, 1),
            num_lines=total_lines,
            waypoint_mode=wp_mode,
            warnings=warnings,
            capture_interval=build_capture_interval_block(
                ci,
                planned_agl_m=req.altitude,
                terrain_follow=(wp_mode == "terrain"),
                assumed_agl_m=ci_agl,
                assumed_footprint_length_m=fh_ci,
            ),
            turn_radius_result=tr,
            turn_radius_warnings=turn_radius_warnings,
            flight_lines_geojson=_flight_lines_to_geojson(all_segments),
            photo_points=photo_points,
        )

    return PendingGrid(locations, finish)
