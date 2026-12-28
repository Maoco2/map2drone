"""Materialize tangent survey turnarounds in the grid's rotated metre frame."""

import math

from shapely.geometry import LineString, Polygon, box

from app.modules.planning.core.distance import calculate_path_distance
from app.schemas.schemas import WaypointSchema


def continuous_grid(req, lines, plan, speed, to_geo, provider, sample_interval, boundary):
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

    def add(x, y, heading):
        if points and math.hypot(x - points[-1][0], y - points[-1][1]) < 1.99:
            raise ValueError("Puntos de giro demasiado próximos. Revisa la separación o el radio.")
        if len(points) >= 200:
            raise ValueError("Más de 200 puntos con giros y relieve. Divide el área.")
        points.append((x, y, heading % 360))

    for i, line in enumerate(lines):
        y, h = line["y_rot"], line["heading"]
        a, b = line["entry_x_rot"], line["exit_x_rot"]
        sign = 1 if b > a else -1
        # Collinear controls isolate the straight passes from Fly's curve smoothing.
        step = min(40, sample_interval) if ground else 40
        n = max(3, math.ceil(abs(b - a) / step))
        for j in range(n + 1):
            add(a + (b - a) * j / n, y, h)
        if i == len(lines) - 1:
            break
        nxt, turn = lines[i + 1], plan.turns[i]
        r = turn.radius_m
        gap = nxt["y_rot"] - y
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
        # Put both tangencies beyond the longer pass. Never cut into the capture lines.
        c = nxt["entry_x_rot"]
        pad = max(4, turn.clearance_m)
        # Include protrusions between passes, not just the two endpoints.
        xmin, _, xmax, _ = polygon.bounds
        strip = polygon.intersection(box(xmin - 1, y, xmax + 1, y + gap))
        edge = strip.bounds[2 if sign == 1 else 0]
        x = edge + sign * pad
        start = len(points) - 1

        def extend(x0, x1, level, heading):
            count = max(1, math.ceil(abs(x1 - x0) / step))
            for k in range(1, count):
                add(x0 + (x1 - x0) * k / count, level, heading)

        extend(b, x, y, h)
        count = max(2, math.ceil(math.pi * r / (2 * min(step, 7))))
        for half in (0, 1):
            for k in range(count + 1):
                angle = (half + k / count) * math.pi / 2
                offset = gap - r if half else r
                add(x + sign * r * math.sin(angle), y + offset - r * math.cos(angle), h - sign * math.degrees(angle))
            if not half:
                m = max(1, math.ceil((gap - 2 * r) / step))
                for j in range(1, m):
                    add(x + sign * r, y + r + j * (gap - 2 * r) / m, h - sign * 90)
        extend(x, c, y + gap, nxt["heading"])
        spans.append((start, len(points)))
        turn.extension_before_m, turn.extension_after_m = abs(x - b), abs(x - c)
        turn.metadata.update(
            start_index=start, end_index=len(points), outside_m=abs(x - (max(b, c) if sign == 1 else min(b, c))) + r
        )

    coords = [to_geo(x, y) for x, y, _ in points]
    features = []
    for i, (lo, hi) in enumerate(spans):
        if LineString([(x, y) for x, y, _ in points[lo : hi + 1]]).intersects(interior):
            raise ValueError("El giro invade el área de captura. Divide la rejilla o cambia la orientación.")
        path = coords[lo : hi + 1]
        turn = plan.turns[i]
        turn.turn_distance_m = calculate_path_distance(path)
        turn.turn_duration_s = turn.turn_distance_m / speed
        feature = dict(
            type="Feature", properties=dict(kind="turn_arc", turn=i), geometry=dict(type="LineString", coordinates=path)
        )
        turn.geometry = dict(type="FeatureCollection", features=[feature])
        features.append(feature)
    plan.geometry = dict(type="FeatureCollection", features=features)
    plan.per_waypoint_curve_size = {}
    reference = None
    heights = [None] * len(points)
    if ground:
        samples = provider.get_elevations(
            [(req.home_latitude, req.home_longitude)] + [(lat, lon) for lon, lat in coords]
        )
        if len(samples) != len(coords) + 1 or any(
            z is None or not math.isfinite(z) or z == 0 or not -500 < z < 9000 for z in samples
        ):
            raise ValueError("DEM incompleto o ambiguo en despegue, líneas o giros. No se generó la ruta.")
        reference, *heights = samples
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
        profile="lito-tangent-v1",
        height_reference="takeoff",
        home_elevation_m=reference,
        home_latitude=req.home_latitude,
        home_longitude=req.home_longitude,
    )
