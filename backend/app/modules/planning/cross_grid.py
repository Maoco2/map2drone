"""Join two independently validated survey sweeps without a fictitious U-turn."""
import math

from pyproj import Geod

from app.schemas.schemas import WaypointSchema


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
        # Continue from the last AGL waypoint by applying only the local change in terrain.
        for (lon, lat), z in zip(via, heights):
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
                                end_index=offset, distance_m=round(distance, 2))
        for key in ("sampled_points", "turn_controls", "line_guards"):
            if key in profile:
                profile[key] += info[key]
        profile["sampled_points"] += len(via)
        if ground:
            profile["max_interpolation_error_m"] = max(
                profile["max_interpolation_error_m"], info["max_interpolation_error_m"]
            )
        return route, profile

    return a + tail + [(lat, lon) for lon, lat in via], finish
