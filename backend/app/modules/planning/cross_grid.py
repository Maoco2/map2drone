"""Join two independently validated survey sweeps without a fictitious U-turn."""
import math

from pyproj import Geod

from app.modules.planning.continuous import orient_from_home, simplify_ground
from app.schemas.schemas import WaypointSchema


def orient_pair(req, first, second, strategy):
    """Compare all legal sweep directions before sampling the promising pairs."""
    geod = Geod(ellps="WGS84")

    def point(line, side):
        return line[side + "_lng"], line[side + "_lat"]

    def directions(lines):
        for line in (lines[0], lines[-1]):
            for side in ("entry", "exit"):
                route = [item.copy() for item in lines]
                lon, lat = point(line, side)
                orient_from_home(route, lat, lon)
                yield route

    def home_distance(pt):
        if req.home_latitude is None:
            return 0.0
        return geod.inv(req.home_longitude, req.home_latitude, *pt)[2]

    choices = []
    options = list(directions(second))
    for a in directions(first):
        outbound = home_distance(point(a[0], "entry"))
        for b in options:
            link = geod.inv(*point(a[-1], "exit"), *point(b[0], "entry"))[2]
            if link < 2:
                continue
            total = outbound + link + home_distance(point(b[-1], "exit"))
            choices.append((total, link, a, b))
    if not choices:
        raise ValueError("No hay conexión válida entre barridos.")
    joint = min(choices, key=lambda x: (x[0], x[1]))
    short = min(choices, key=lambda x: (x[1], x[0]))
    _, _, a, b = joint if strategy == "joint" else short
    if (a == first and b == second) or (strategy == "short" and short == joint):
        return False
    first[:] = a
    second[:] = b
    return True


def join_sweeps(req, first, second, plan, other, last, entry, step, angle):
    a, finish_a = first
    b, finish_b = second
    geod = Geod(ellps="WGS84")
    start = last["exit_lng"], last["exit_lat"]
    end = entry["entry_lng"], entry["entry_lat"]
    heading, _, distance = geod.inv(*start, *end)
    if distance < 2:
        raise ValueError("Extremos de barridos demasiado próximos. Cambia la orientación.")
    ground = req.altitude_mode == "ground"
    n = math.ceil(distance / step) if ground else 1
    if n + len(a) + len(b) > 200000:
        raise ValueError("Demasiadas muestras en la rejilla cruzada.")
    via = geod.npts(*start, *end, n - 1) if n > 1 else []

    # One DEM datum for the entire flight. The second sweep does not sample Home again.
    tail = b[1:] if ground else b
    cut = len(a) + len(tail)

    def finish(samples):
        left, profile = finish_a(samples[:len(a)])
        right, info = finish_b(samples[:1] + samples[len(a):cut] if ground else [])
        heights = samples[cut:]
        ref = profile["home_elevation_m"]
        if ref != info["home_elevation_m"] or len(heights) != len(via):
            raise ValueError("Referencia DEM inconsistente entre barridos.")
        route = list(left)
        error = 0.0
        keep = None
        if ground and req.rotation_deg is None and heights:
            if any(not z or not math.isfinite(z) or not -500 < z < 9000
                   or not 0 < req.altitude + z - ref <= 500 for z in heights):
                raise ValueError("DEM o altura no válida en el enlace entre barridos.")
            # Equal geodesic intervals. Retain the two neighbouring samples to constrain Fly smoothing.
            terrain = [left[-1].elevation_msnm, *heights, right[0].elevation_msnm]
            indices, error = simplify_ground(terrain, [])
            keep = set(indices)
        # Continue from the last AGL waypoint by applying only the local change in terrain.
        for i, ((lon, lat), z) in enumerate(zip(via, heights), 1):
            if keep is not None and i not in keep:
                continue
            if not z or not math.isfinite(z) or not -500 < z < 9000 or not 0 < req.altitude + z - ref <= 500:
                raise ValueError("DEM o altura no válida en el enlace entre barridos.")
            route.append(WaypointSchema(
                latitude=lat, longitude=lon, heading=heading % 360, action_type=-1,
                altitude=left[-1].altitude + (z - left[-1].elevation_msnm), agl=req.altitude, elevation_msnm=z,
            ))
        offset = len(route)
        route.extend(right)
        for t in other.turns:
            for key in ("start_index", "end_index"):
                t.metadata[key] += offset
        for feature in other.geometry["features"]:
            feature["properties"]["turn"] += len(plan.turns)
        plan.turns.extend(other.turns)
        plan.turn_count = len(plan.turns)
        plan.geometry["features"].extend(other.geometry["features"])
        plan.warnings.extend(w for w in other.warnings if w not in plan.warnings)
        profile["cross"] = dict(second_angle_deg=round(angle % 180, 2), start_index=len(left)-1,
                                end_index=offset, distance_m=round(distance, 2),
                                samples=len(via), removed=len(via) - (offset - len(left)),
                                interpolation_error_m=error)
        for key in ("sampled_points", "turn_controls", "line_guards"):
            if key in profile:
                profile[key] += info[key]
        profile["sampled_points"] += len(via)
        if ground:
            profile["max_interpolation_error_m"] = max(
                profile["max_interpolation_error_m"], info["max_interpolation_error_m"], error
            )
        return route, profile

    return a + tail + [(lat, lon) for lon, lat in via], finish
