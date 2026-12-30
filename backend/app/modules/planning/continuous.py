"""Materialize tangent survey turnarounds in the grid's rotated metre frame."""

import math
from functools import partial

from pyproj import Geod
from shapely.geometry import LineString, Polygon, box

from app.modules.planning.core.distance import calculate_path_distance
from app.schemas.schemas import WaypointSchema


def orient_from_home(lines, lat, lon):
    """Choose the nearest of four legal starts without changing the sweep axis."""
    if lat is None and lon is None:
        return
    if lat is None or lon is None or not -90 <= lat <= 90 or not -180 <= lon <= 180:
        raise ValueError("Marca el despegue aproximado (Home) en el mapa.")
    geod = Geod(ellps="WGS84")
    _, index, side = min(
        (geod.inv(lon, lat, lines[i][f"{end}_lng"], lines[i][f"{end}_lat"])[2], i, end)
        for i in (0, len(lines) - 1)
        for end in ("entry", "exit")
    )
    if index:
        lines.reverse()
    if side == "exit":
        for line in lines:
            for suffix in ("x_rot", "lat", "lng"):
                a, b = f"entry_{suffix}", f"exit_{suffix}"
                line[a], line[b] = line[b], line[a]
            line["heading"] = (line["heading"] + 180) % 360


NATIVE_GUARD_M = 19.0


def start_native_grid(lines, lat, lon, home_x, photo_spacing):
    """Visit all rows, with at most one intervening row per exterior link."""
    geod = Geod(ellps="WGS84")
    n = len(lines)
    choices = []
    for i, row in enumerate(lines):
        a, b = row["entry_x_rot"], row["exit_x_rot"]
        for side in ("entry", "exit"):
            d = geod.inv(lon, lat, row[side + "_lng"], row[side + "_lat"])[2]
            choices.append((d, i, row[side + "_x_rot"], None))
        # An even sweep can close at the projection without repeating any strip.
        if n % 2 == 0 and min(a, b) + NATIVE_GUARD_M + 2 <= home_x <= max(a, b) - NATIVE_GUARD_M - 2:
            t = (home_x - a) / (b - a)
            anchor = {"x_rot": home_x}
            for key in ("lng", "lat"):
                v = row["entry_" + key]
                anchor[key] = v + t * (row["exit_" + key] - v)
            d = geod.inv(lon, lat, anchor["lng"], anchor["lat"])[2]
            choices.append((d, i, home_x, anchor))

    _, first, x, anchor = min(choices)
    if anchor:
        cycle = list(range(0, n, 2)) + list(range(1, n, 2))[::-1]
        k = cycle.index(first)
        order = cycle[k:] + cycle[:k + 1]
    else:
        # Fold the shorter side back, then finish with adjacent rows.
        step = -1 if first < n / 2 else 1
        near = list(range(first, -1 if step < 0 else n, step))
        order = near[::2] + near[1::2][::-1] + list(range(first - step, n if step < 0 else -1, -step))
    forward = x == min(lines[first]["entry_x_rot"], lines[first]["exit_x_rot"])
    route = []
    for j, i in enumerate(order):
        row = lines[i].copy()
        if (row["entry_x_rot"] < row["exit_x_rot"]) != forward:
            for key in ("x_rot", "lng", "lat"):
                a, b = "entry_" + key, "exit_" + key
                row[a], row[b] = row[b], row[a]
            row["heading"] = (row["heading"] + 180) % 360
        if anchor and i == first:
            for key, value in anchor.items():
                row[("entry_" if j == 0 else "exit_") + key] = value
            row["seg_len"] = abs(row["entry_x_rot"] - row["exit_x_rot"])
            row["num_photos"] = int(row["seg_len"] / photo_spacing)
        route.append(row)
        forward = not forward
    lines[:] = route


def native_offsets(length, incoming, outgoing, step):
    """Split the DEM grid at mandatory collinear controls, sampling each anchor once."""
    anchors = [0.0]
    if incoming:
        anchors.append(NATIVE_GUARD_M)
    if outgoing:
        target = length - NATIVE_GUARD_M
        if not incoming or not math.isclose(target, anchors[-1], abs_tol=1e-6):
            anchors.append(target)
    anchors.append(length)
    for a, b in zip(anchors, anchors[1:]):
        if b - a < 2:
            raise ValueError("Pasada demasiado corta para los controles de giro a 19 m.")
        n = min(math.ceil((b - a) / step), int((b - a) / 2)) if step else 1
        for j in range(n):
            yield a + (b - a) * j / n, j == 0
    yield length, True


def simplify_ground(heights, spans, tolerance=1.0, controls=None, native=False, fixed=None):
    """Simplify uniform spans between fixed geometric controls, including turn elevations."""
    keep = set()
    max_error = 0.0
    start = 0
    for end, following in [*spans, (len(heights) - 1, len(heights) - 1)]:
        # The first and last interior points isolate Fly's smoothing at either end.
        keep.update((start, end))
        if native:
            anchors = [start, *(fixed or {}).get(start, []), end]
            stack = list(zip(anchors, anchors[1:]))
        else:
            stack = [(start + 1, end - 1)]
        if following > end:
            anchors = [end, *(controls[end] if controls else range(end + 1, following)), following]
            stack.extend(zip(anchors, anchors[1:]))
        while stack:
            lo, hi = stack.pop()
            keep.update((lo, hi))
            if hi <= lo + 1:
                continue
            slope = (heights[hi] - heights[lo]) / (hi - lo)
            error, pivot = max((abs(heights[j] - (heights[lo] + slope * (j - lo))), j) for j in range(lo + 1, hi))
            if error > tolerance:
                stack.extend(((lo, pivot), (pivot, hi)))
            else:
                max_error = max(max_error, error)
        start = following
    return sorted(keep), max_error


def prepare_path(req, lines, plan, speed, to_geo, sample_interval, boundary):
    if not plan or plan.status != "VALID" or len(plan.turns) != len(lines) - 1 or not plan.turns:
        raise ValueError("Se requieren pasadas paralelas consecutivas con giros válidos.")
    ground = req.altitude_mode == "ground"
    if ground and (
        req.home_latitude is None
        or req.home_longitude is None
        or not -90 <= req.home_latitude <= 90
        or not -180 <= req.home_longitude <= 180
    ):
        raise ValueError("Indica las coordenadas del despegue real para Suelo.")
    polygon = Polygon(boundary)
    if not polygon.is_valid or polygon.is_empty:
        raise ValueError("El polígono de captura no es válido.")
    interior = polygon.buffer(-0.001)
    if interior.is_empty:
        raise ValueError("El área es demasiado estrecha.")
    points = []
    spans = []
    controls = {}

    def add(x, y, heading):
        if points and math.hypot(x - points[-1][0], y - points[-1][1]) < 1.99:
            raise ValueError("Puntos de giro demasiado próximos. Revisa la separación o el radio.")
        if len(points) >= 200000:
            raise ValueError("Más de 200 000 muestras de planificación. Divide el área.")
        points.append((x, y, heading % 360))

    native = (req.turn_radius or {}).get("fly_native") is True
    probes = []
    fixed = {}
    lines = [dict(line) for line in lines]
    if native:
        for line, nxt, turn in zip(lines, lines[1:], plan.turns):
            a, b, c = line["entry_x_rot"], line["exit_x_rot"], nxt["entry_x_rot"]
            y, yn = line["y_rot"], nxt["y_rot"]
            sign = 1 if b > a else -1
            xmin, _, xmax, _ = polygon.bounds
            strip = polygon.intersection(box(xmin - 1, min(y, yn), xmax + 1, max(y, yn)))
            edge = strip.bounds[2 if sign == 1 else 0]
            x = edge + sign * (max(4, turn.clearance_m) + turn.radius_m)
            line["exit_x_rot"] = nxt["entry_x_rot"] = x
            turn.extension_before_m, turn.extension_after_m = abs(x - b), abs(x - c)
            turn.metadata.update(outside_m=min(abs(x - b), abs(x - c)))

    for i, line in enumerate(lines):
        y, h = line["y_rot"], line["heading"]
        a, b = line["entry_x_rot"], line["exit_x_rot"]
        sign = 1 if b > a else -1
        # Collinear controls isolate the straight passes from Fly's curve smoothing.
        step = min(40, sample_interval) if ground else 40
        n = max(3, math.ceil(abs(b - a) / step))
        if native:
            first = len(points)
            fixed[first] = []
            length = abs(b - a)
            for offset, anchor in native_offsets(length, i > 0, i < len(lines) - 1, step if ground else None):
                if anchor and 0 < offset < length:
                    fixed[first].append(len(points))
                add(a + sign * offset, y, h)
        else:
            for j in range(n + 1):
                add(a + (b - a) * j / n, y, h)
        if i == len(lines) - 1:
            break
        nxt, turn = lines[i + 1], plan.turns[i]
        r = turn.radius_m
        side = 1 if nxt["y_rot"] > y else -1
        gap = abs(nxt["y_rot"] - y)
        next_y = nxt["y_rot"]
        if (
            turn.status != "VALID"
            or abs(turn.turn_speed_ms - speed) > 1e-5
            or r < turn.dynamic_radius_m * turn.metadata["safety_factor"] - 1e-5
            or r < turn.safe_radius_m - 1e-6
            or r > turn.available_radius_m + 1e-6
            or gap < 2 * r
            or abs(abs(h - nxt["heading"]) - 180) > 1e-5
        ):
            raise ValueError("Radio o velocidad incompatible con la conexión entre pasadas.")
        if native:
            lo = len(points) - 1
            spans.append((lo, lo + 1))
            controls[lo] = []
            # DEM-only samples on the connector and on both nominal 90° arcs.
            if ground:
                count = max(2, math.ceil(gap / min(step, 5)))
                for j in range(1, count):
                    dy = gap * j / count
                    probes.append((lo, b, y + side * dy, dy))
                    d = min(dy, gap - dy)
                    if d < r:
                        dx = r - math.sqrt(max(0, r * r - (r - d) ** 2))
                        probes.append((lo, b - sign * dx, y + side * dy, dy))
                for level, dy in ((y, 0), (next_y, gap)):
                    probes.append((lo, b - sign * r, level, dy))
            continue
        # Put both tangencies beyond the longer pass. Never cut into the capture lines.
        c = nxt["entry_x_rot"]
        pad = max(4, turn.clearance_m)
        # Include protrusions between passes, not just the two endpoints.
        xmin, _, xmax, _ = polygon.bounds
        strip = polygon.intersection(box(xmin - 1, min(y, next_y), xmax + 1, max(y, next_y)))
        edge = strip.bounds[2 if sign == 1 else 0]
        x = edge + sign * pad
        start = len(points) - 1

        def extend(x0, x1, level, heading):
            count = max(1, math.ceil(abs(x1 - x0) / step))
            for k in range(1, count):
                add(x0 + (x1 - x0) * k / count, level, heading)

        extend(b, x, y, h)
        # Preserve tangencies and cap chord deviation at 1.5 m and angular step at 45 degrees.
        segments = max(2, math.ceil(math.pi / (4 * math.acos(max(0, 1 - 1.5 / r)))))
        stride = max(1, math.ceil(math.pi * r / (2 * segments * min(step, 7)))) if ground else 1
        count = segments * stride
        controls[start] = []
        for half in (0, 1):
            for k in range(count + 1):
                if k % stride == 0:
                    controls[start].append(len(points))
                angle = (half + k / count) * math.pi / 2
                offset = gap - r if half else r
                add(
                    x + sign * r * math.sin(angle),
                    y + side * (offset - r * math.cos(angle)),
                    h - side * sign * math.degrees(angle),
                )
            if not half:
                m = max(1, math.ceil((gap - 2 * r) / step))
                for j in range(1, m):
                    add(x + sign * r, y + side * (r + j * (gap - 2 * r) / m), h - side * sign * 90)
        extend(x, c, next_y, nxt["heading"])
        spans.append((start, len(points)))
        turn.extension_before_m, turn.extension_after_m = abs(x - b), abs(x - c)
        turn.metadata.update(
            start_index=start, end_index=len(points), outside_m=abs(x - (max(b, c) if sign == 1 else min(b, c))) + r
        )

    coords = [to_geo(x, y) for x, y, _ in points]
    locations = ([(req.home_latitude, req.home_longitude)] + [(lat, lon) for lon, lat in coords]) if ground else []
    for _, x, y, _ in probes:
        lon, lat = to_geo(x, y)
        locations.append((lat, lon))
    return locations, partial(_finish_path, req, plan, speed, points, coords, spans, controls, interior, probes, fixed)


def _finish_path(req, plan, speed, points, coords, spans, controls, interior, probes, fixed, samples):
    native = (req.turn_radius or {}).get("fly_native") is True
    ground = req.altitude_mode == "ground"
    sample_count = len(points)
    max_error = None
    reference = None
    heights = [None] * len(points)
    if ground:
        if len(samples) != len(coords) + 1 + len(probes) or any(
            z is None or not math.isfinite(z) or z == 0 or not -500 < z < 9000 for z in samples
        ):
            raise ValueError("DEM incompleto o ambiguo en despegue, líneas o giros. No se generó la ruta.")
        reference = samples[0]
        heights = samples[1 : sample_count + 1]
        if any(not 0 < req.altitude + z - reference <= 500 for z in heights):
            raise ValueError("Altura relativa al despegue fuera de rango.")
        indices, max_error = simplify_ground(heights, spans, controls=controls, native=native, fixed=fixed)
        remap = {old: new for new, old in enumerate(indices)}
        if native:
            # Check the nominal curve against the adjacent linear altitude profiles.
            for (lo, x, _, dy), z in zip(probes, samples[sample_count + 1 :]):
                gap = abs(points[lo + 1][1] - points[lo][1])
                dx = abs(x - points[lo][0])
                expected = heights[lo] + (heights[lo + 1] - heights[lo]) * dy / gap
                if dx:
                    near = lo if dy < gap / 2 else lo + 1
                    other = indices[remap[near] + (-1 if near == lo else 1)]
                    expected += dx * (heights[other] - heights[near]) / abs(points[near][0] - points[other][0])
                if abs(z - expected) > 1 or not 0 < req.altitude + z - reference <= 500:
                    raise ValueError("Ground no admite este giro nativo. Usa giros con puntos auxiliares.")
                max_error = max(max_error, abs(z - expected))
        spans = [(remap[lo], remap[hi]) for lo, hi in spans]
        coords = [coords[i] for i in indices]
        points = [points[i] for i in indices]
        heights = [heights[i] for i in indices]
    features = []
    for i, (lo, hi) in enumerate(spans):
        if LineString([(x, y) for x, y, _ in points[lo : hi + 1]]).intersects(interior):
            raise ValueError("El giro invade el área de captura. Divide la rejilla o cambia la orientación.")
        path = coords[lo : hi + 1]
        turn = plan.turns[i]
        if native:
            for j, k in ((lo, lo - 1), (hi, hi + 1)):
                distance = abs(points[j][0] - points[k][0])
                if not math.isclose(distance, NATIVE_GUARD_M, abs_tol=1e-5):
                    raise ValueError("Ground requiere otro punto dentro de los 19 m. Usa giros con puntos auxiliares.")
                if distance <= turn.radius_m:
                    raise ValueError("Espacio insuficiente para anticipar el giro nativo.")
        turn.metadata.update(start_index=lo, end_index=hi)
        turn.turn_distance_m = calculate_path_distance(path)
        turn.turn_duration_s = turn.turn_distance_m / speed
        feature = dict(
            type="Feature", properties=dict(kind="turn_arc", turn=i), geometry=dict(type="LineString", coordinates=path)
        )
        turn.geometry = dict(type="FeatureCollection", features=[feature])
        features.append(feature)
    plan.geometry = dict(type="FeatureCollection", features=features)
    plan.per_waypoint_curve_size = {}
    route = []
    for (lon, lat), (_, _, heading), z in zip(coords, points, heights):
        alt = req.altitude if z is None else req.altitude + z - reference
        if not 0 < alt <= 500:
            raise ValueError("Altura relativa al despegue fuera de rango.")
        route.append(
            WaypointSchema(
                latitude=lat,
                longitude=lon,
                heading=heading,
                altitude=alt,
                elevation_msnm=z,
                agl=req.altitude if ground else None,
                action_type=-1,
            )
        )
    return route, dict(
        profile="lito-native-v1" if native else "lito-tangent-v1",
        **({"guard_distance_m": NATIVE_GUARD_M, "line_guards": sum(map(len, fixed.values()))} if native else {}),
        sampled_points=sample_count + len(probes),
        max_interpolation_error_m=max_error,
        turn_controls=sum(hi - lo - 1 for lo, hi in spans),
        height_reference="takeoff",
        home_elevation_m=reference,
        home_latitude=req.home_latitude,
        home_longitude=req.home_longitude,
    )
