from types import SimpleNamespace

import pytest
from fastapi import HTTPException
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker

from app.api.v1 import endpoints as api
from app.core.database import Base
from app.models.schemas import Camera, Drone
from app.schemas.schemas import CameraResponse, CorridorRequest, GridRequest


def test_lito_existing_catalog_and_plans(monkeypatch):
    engine = create_engine("sqlite://")
    sessions = sessionmaker(engine)
    monkeypatch.setattr(api, "engine", engine)
    monkeypatch.setattr(api, "SessionLocal", sessions)
    Base.metadata.create_all(engine)
    with sessions.begin() as db:
        db.add(Camera(id="custom", name="Custom"))
    api.init_db()
    api.init_db()
    with sessions() as db:
        assert db.get(Camera, "custom").name == "Custom"
        drone = db.get(Drone, "dji-lito-x1")
        camera = CameraResponse.model_validate(db.get(Camera, drone.camera_id))
        assert camera.timed_intervals_s == [2, 3, 5, 7, 10, 15, 20, 30, 60]
        args = dict(drone_id=drone.id, altitude=80, overlap_frontal=85, overlap_lateral=70, capture_mode="TIME")
        ring = [[-6, 37], [-5.996, 37], [-5.996, 37.003], [-6, 37.003], [-6, 37]]
        grid = api.calculate_grid(GridRequest(**args, polygon=dict(type="Polygon", coordinates=[ring])), db)
        corridor = api.calculate_corridor(
            CorridorRequest(
                **args,
                centerline=dict(type="LineString", coordinates=ring[:2]),
                width_left=80,
                width_right=80,
            ),
            db,
        )
        for plan in (grid, corridor):
            assert plan.gsd == pytest.approx(2.8429, abs=0.0001)
            assert plan.line_spacing == pytest.approx(32 if plan is corridor else 34.39, abs=0.01)
            assert plan.recommended_speed_ms == 6
            assert plan.capture_interval.recommended_interval_s == 2
            assert plan.capture_interval.effective_front_overlap >= 85
            assert plan.umm["camera_profile"]["name"] == camera.name
            assert all(w["speed_mps"] == 6 for w in plan.umm["waypoints"])


@pytest.mark.parametrize("corridor", [False, True])
def test_lito_joint_speed_and_capture(corridor, monkeypatch):
    from app.core.seed_data import LITO_CAMERA, LITO_DRONE

    engine = create_engine("sqlite://")
    Base.metadata.create_all(engine)
    with sessionmaker(engine)() as db:
        db.add(Camera(**LITO_CAMERA))
        db.flush()
        db.add(Drone(**LITO_DRONE))
        db.flush()
        provider = SimpleNamespace(get_elevations=lambda pts: [500.0] * len(pts))
        module = "corridor" if corridor else "planning"
        monkeypatch.setattr(f"app.modules.{module}.engine.create_provider", lambda: provider)
        options = dict(
            drone_id="dji-lito-x1",
            altitude_mode="ground",
            altitude=100,
            overlap_frontal=75,
            overlap_lateral=75,
            capture_mode="TIME",
            turn_radius=dict(mode="AUTO", safety_factor=1.25, max_lateral_acceleration_ms2=4.5, turn_clearance_m=4),
        )
        ring = [[-6, 37], [-5.996, 37], [-5.996, 37.003], [-6, 37.003], [-6, 37]]
        if corridor:
            req = CorridorRequest(
                **options, centerline=dict(type="LineString", coordinates=ring[:2]), width_left=80, width_right=80
            )
            calculate = api.calculate_corridor
        else:
            req = GridRequest(**options, polygon=dict(type="Polygon", coordinates=[ring]))
            calculate = api.calculate_grid
        plan = calculate(req, db)
        # 160 m / 5 passes gives 32 m and 12 m of usable radius after clearance.
        speed = 6 if corridor else 7
        assert plan.recommended_speed_ms == speed
        assert plan.turn_radius_result["status"] == "VALID"
        for turn in plan.turn_radius_result["turns"]:
            assert turn["safe_radius_m"] <= turn["available_radius_m"]
            assert turn["turn_speed_ms"] == speed
        assert plan.capture_interval.recommended_interval_s == 3
        assert plan.capture_interval.effective_front_overlap >= 75
        assert plan.photo_spacing == speed * 3
        assert plan.umm["capture_plan"]["commercial_interval_s"] == 3
        assert plan.umm["metrics"]["photo_count"] == plan.photo_count
        assert all(w["speed_mps"] == speed for w in plan.umm["waypoints"])
        faster = calculate(req.model_copy(update={"turn_radius": None}), db)
        assert faster.recommended_speed_ms == 8
        assert faster.capture_interval.recommended_interval_s == 3
        assert faster.photo_count < plan.photo_count
        assert faster.estimated_time_sec < plan.estimated_time_sec
        with pytest.raises(HTTPException, match="velocidad entera"):
            calculate(req.model_copy(update={"altitude": 20, "overlap_frontal": 95}), db)
        with pytest.raises(HTTPException, match="radio mínimo"):
            calculate(req.model_copy(update={"turn_radius": dict(mode="AUTO", turn_clearance_m=20)}), db)

@pytest.mark.parametrize("ground", [False, True])
def test_continuous_grid(ground, monkeypatch):
    from app.core.seed_data import LITO_CAMERA, LITO_DRONE

    engine = create_engine("sqlite://")
    Base.metadata.create_all(engine)
    with sessionmaker(engine)() as db:
        db.add(Camera(**LITO_CAMERA))
        db.flush()
        db.add(Drone(**LITO_DRONE))
        db.flush()
        provider = SimpleNamespace(get_elevations=lambda pts: [500 + 1000 * (lat - 37) for lat, lon in pts])
        monkeypatch.setattr("app.modules.planning.engine.create_provider", lambda: provider)
        ring = [[-6, 37], [-5.9988, 37], [-5.9988, 37.00058], [-6, 37.00058], [-6, 37]]
        req = GridRequest(
            polygon=dict(type="Polygon", coordinates=[ring]), drone_id="dji-lito-x1", rotation_deg=0,
            altitude=80, overlap_frontal=75, overlap_lateral=75, capture_mode="TIME",
            altitude_mode="ground" if ground else "takeoff", home_latitude=36.999, home_longitude=-6,
            turn_radius=dict(mode="AUTO", safety_factor=1.25, max_lateral_acceleration_ms2=4.5,
                             turn_clearance_m=4, fly_continuous=True),
        )
        result = api.calculate_grid(req, db)
        tr = result.umm["parameters"]["turn_radius_result"]
        assert tr["fly_route"]["height_reference"] == "takeoff"
        assert 6 < len(result.waypoints) <= 200
        assert result.estimated_time_sec == pytest.approx(result.total_distance / result.recommended_speed_ms, abs=0.1)
        for wp in result.umm["waypoints"]:
            assert not wp.get("curve_size_m")
            assert wp["altitude_m"] == pytest.approx(80 + wp["terrain_elevation_m"] - 499 if ground else 80)
        from shapely.geometry import LineString, Polygon

        interior = Polygon(ring).buffer(-1e-9)
        for t in tr["turns"]:
            arc = LineString(t["geometry"]["features"][0]["geometry"]["coordinates"])
            assert not arc.intersects(interior)
            assert t["metadata"]["outside_m"] >= t["radius_m"] + 3.99
            assert t["radius_m"] >= t["safe_radius_m"]
            assert t["metadata"]["end_index"] > t["metadata"]["start_index"] + 3
        native_req = req.model_copy(update={"turn_radius": dict(req.turn_radius, fly_native=True)})
        native = api.calculate_grid(native_req, db)
        data = native.umm["parameters"]["turn_radius_result"]
        assert data["fly_route"]["profile"] == "lito-native-v1"
        assert data["fly_route"]["turn_controls"] == 0
        assert len(native.waypoints) == 4 * len(data["turns"]) + 2
        assert data["fly_route"]["line_guards"] == 2 * len(data["turns"])
        from pyproj import Geod
        geod = Geod(ellps="WGS84")
        for turn in data["turns"]:
            meta = turn["metadata"]
            assert meta["end_index"] == meta["start_index"] + 1
            for j, delta in [(meta["start_index"], -1), (meta["end_index"], 1)]:
                a, b = native.waypoints[j], native.waypoints[j + delta]
                assert geod.inv(a.longitude, a.latitude, b.longitude, b.latitude)[2] == pytest.approx(19, abs=0.1)
                assert a.latitude == pytest.approx(b.latitude, abs=1e-9)
                if ground:
                    assert b.elevation_msnm == pytest.approx(500 + 1000 * (b.latitude - 37))
            assert meta["outside_m"] >= turn["radius_m"] + 3.99
        for wp in native.umm["waypoints"]:
            assert wp["altitude_m"] == pytest.approx(80 + wp["terrain_elevation_m"] - 499 if ground else 80)
        for rotation in (0, None):
            dual_req = native_req.model_copy(update={"grid_type": "cross", "rotation_deg": rotation})
            dual = api.calculate_grid(dual_req, db)
            turns = dual.umm["parameters"]["turn_radius_result"]
            profile = turns["fly_route"]
            link = profile["cross"]
            assert (link["second_angle_deg"] - dual.sweep_deg) % 180 == pytest.approx(90, abs=0.1)
            assert turns["turn_count"] == dual.num_lines - 2
            assert profile["line_guards"] == 2 * turns["turn_count"]
            assert len(dual.flight_lines_geojson["features"]) == dual.num_lines
            assert link["end_index"] > link["start_index"]
            start = dual.waypoints[link["start_index"]]
            end = dual.waypoints[link["end_index"]]
            assert link["distance_m"] == pytest.approx(
                geod.inv(start.longitude, start.latitude, end.longitude, end.latitude)[2], abs=0.01
            )
            if ground:
                assert end.altitude - start.altitude == pytest.approx(end.elevation_msnm - start.elevation_msnm)
            assert dual.total_distance > result.total_distance
            assert dual.photo_count > result.photo_count
            assert dual.capture_interval.effective_front_overlap >= 75
            for wp in dual.waypoints:
                if ground:
                    assert wp.altitude == pytest.approx(80 + wp.elevation_msnm - 499)
            for turn in turns["turns"]:
                j = turn["metadata"]["start_index"]
                assert j + 1 == turn["metadata"]["end_index"] < len(dual.waypoints) - 1
                assert j < link["start_index"] or j > link["end_index"]
        if ground:
            sample = provider.get_elevations
            provider.get_elevations = lambda pts: sample(pts)[:-1] + [600]
            with pytest.raises(Exception, match="Ground"):
                api.calculate_grid(native_req, db)
            provider.get_elevations = sample
        for lon, lat in ring[:4]:
            rotated = api.calculate_grid(req.model_copy(update={"home_latitude": lat, "home_longitude": lon}), db)
            ends = [pt for f in rotated.flight_lines_geojson["features"] for pt in f["geometry"]["coordinates"]]
            nearest = min(ends, key=lambda pt: (pt[0] - lon) ** 2 + (pt[1] - lat) ** 2)
            first = rotated.waypoints[0]
            assert [first.longitude, first.latitude] == pytest.approx(nearest)
            assert rotated.total_distance == pytest.approx(result.total_distance, abs=0.05)
            for t in rotated.turn_radius_result["turns"]:
                arc = LineString(t["geometry"]["features"][0]["geometry"]["coordinates"])
                assert not arc.intersects(interior)
        manual = req.model_copy(update={"turn_radius": dict(req.turn_radius, mode="MANUAL", manual_radius_m=6)})
        explicit = api.calculate_grid(manual, db)
        assert explicit.turn_radius_result["radius_m"] == 6
        assert explicit.recommended_speed_ms == 4
        if ground:
            with pytest.raises(HTTPException, match="despegue"):
                api.calculate_grid(req.model_copy(update={"home_latitude": None}), db)
            provider.get_elevations = lambda pts: [0] * len(pts)
            with pytest.raises(HTTPException, match="DEM"):
                api.calculate_grid(req, db)


@pytest.mark.parametrize("rough", [False, True])
def test_lito_27ha_ground(rough, monkeypatch):
    import math

    from app.core.seed_data import LITO_CAMERA, LITO_DRONE

    engine = create_engine("sqlite://")
    Base.metadata.create_all(engine)
    with sessionmaker(engine)() as db:
        db.add(Camera(**LITO_CAMERA))
        db.flush()
        db.add(Drone(**LITO_DRONE))
        db.flush()
        scale = 111320 * math.cos(math.radians(37))
        dx, dy = 300 / scale, 225 / 111320
        ring = [[-6 + x * dx, 37 + y * dy] for x, y in [(-1,-1), (1,-1), (1,1), (-1,1), (-1,-1)]]

        calls = []

        def dem(pts):
            calls.append(len(pts))
            return [500 + (lat - 37) * 4000 + (5 * math.sin((lon + 6) * scale / 15) if rough else 0)
                    for lat, lon in pts]

        monkeypatch.setattr("app.modules.planning.engine.create_provider", lambda: SimpleNamespace(get_elevations=dem))
        req = GridRequest(
            polygon=dict(type="Polygon", coordinates=[ring]), drone_id="dji-lito-x1", rotation_deg=0,
            altitude=100, overlap_frontal=75, overlap_lateral=75, capture_mode="TIME",
            altitude_mode="ground", home_latitude=37, home_longitude=-6,
            turn_radius=dict(mode="AUTO", safety_factor=1.25, max_lateral_acceleration_ms2=4.5,
                             turn_clearance_m=4, fly_continuous=True),
        )
        result = api.calculate_grid(req, db)
        tr = result.umm["parameters"]["turn_radius_result"]
        stats = tr["fly_route"]
        count = len(result.waypoints)
        if not rough:
            small = [[-6 + x * 171 / scale, 37 + y * 143.45 / 111320]
                     for x, y in [(-1,-1), (1,-1), (1,1), (-1,1), (-1,-1)]]
            small_req = req.model_copy(update={
                "polygon": dict(type="Polygon", coordinates=[small]), "grid_type": "cross",
                "altitude": 80, "rotation_deg": None, "turn_radius": dict(req.turn_radius, fly_native=True)
            })
            dual = api.calculate_grid(small_req, db)
            assert len(dual.waypoints) <= 200
            assert dual.turn_radius_result["fly_route"]["cross"]["distance_m"] >= 2
            assert dual.capture_interval.effective_front_overlap >= 75
            assert all(abs(w.altitude - 80 - (w.latitude - 37) * 4000) < 0.001 for w in dual.waypoints)
            trial = small_req.model_copy(update={"altitude": 100, "home_longitude": -6 + 130 / scale})
            for angle in (0, 90):
                fixed = api.calculate_grid(trial.model_copy(update={"rotation_deg": angle}), db)
                assert fixed.line_spacing > 0
                assert fixed.turn_radius_result["fly_route"]["cross"]["distance_m"] < 25
            best = api.calculate_grid(trial, db)
            original = api.calculate_grid(trial.model_copy(update={"rotation_deg": 170}), db)
            profile = best.turn_radius_result["fly_route"]
            link = profile["cross"]
            assert profile["auto"]["routes_compared"] >= profile["auto"]["compared"]
            assert link["distance_m"] < 25
            assert link["distance_m"] < original.turn_radius_result["fly_route"]["cross"]["distance_m"]
            assert len(best.waypoints) < len(original.waypoints)
            assert best.line_spacing == original.line_spacing
            assert best.capture_interval.effective_front_overlap == original.capture_interval.effective_front_overlap
            assert all(abs(w.altitude - 100 - (w.latitude - 37) * 4000) < 0.001 for w in best.waypoints)
            native = api.calculate_grid(req.model_copy(update={
                "rotation_deg": None, "turn_radius": dict(req.turn_radius, fly_native=True)
            }), db)
            assert native.turn_radius_result["fly_route"]["turn_controls"] == 0
            assert len(native.waypoints) < count
            assert native.capture_interval.effective_front_overlap >= req.overlap_frontal
            assert native.turn_radius_result["fly_route"]["start_distance_m"] < 20
            for w in native.waypoints:
                assert w.altitude == pytest.approx(100 + (w.latitude - 37) * 4000, abs=0.001)
        assert "auto" not in stats
        calls.clear()
        auto = api.calculate_grid(req.model_copy(update={"rotation_deg": None}), db)
        assert len(calls) == 1
        summary = auto.umm["parameters"]["turn_radius_result"]["fly_route"]["auto"]
        assert summary["compared"] >= 2
        assert summary["home_distance_m"] > 0
        assert summary["profile_change_m"] > 0
        assert auto.sweep_deg == (90 if rough else 0)
        assert len(auto.waypoints) <= min(count, 200)
        assert auto.capture_interval.effective_front_overlap >= req.overlap_frontal
        assert auto.line_spacing <= auto.footprint_width * 0.95 * 0.25 + 0.01
        assert auto.turn_radius_result["status"] == "VALID"
        assert auto.estimated_time_sec <= result.estimated_time_sec * 1.02
        assert stats["sampled_points"] > 200
        assert stats["max_interpolation_error_m"] <= 1
        assert (count > 200) == rough
        assert any("200 por KMZ" in w for w in result.warnings) == rough
        assert count == len(result.umm["waypoints"])
        for turn in tr["turns"]:
            lo, hi = (turn["metadata"][k] for k in ("start_index", "end_index"))
            path = turn["geometry"]["features"][0]["geometry"]["coordinates"]
            assert path == [[wp.longitude, wp.latitude] for wp in result.waypoints[lo:hi+1]]


def test_ground_interpolation_keeps_ridges_and_dips():
    from app.modules.planning.continuous import simplify_ground

    z = [500, 501, 502, 511, 504, 505, 500, 507, 508, 509, 510]
    keep, error = simplify_ground(z, [])
    assert {0, 1, 3, 6, 9, 10}.issubset(keep)
    for a, b in zip(keep, keep[1:]):
        for j in range(a, b):
            assert abs(z[a] + (z[b] - z[a]) * (j-a)/(b-a) - z[j]) <= 1


def test_turn_controls_keep_terrain_breakpoints():
    from app.modules.planning.continuous import simplify_ground

    controls = {3: [4, 6, 8, 10, 12, 14]}
    elevations = [100.0] * 19
    keep, _ = simplify_ground(elevations, [(3, 15)], controls=controls)
    assert keep == [0, 1, 2, 3, 4, 6, 8, 10, 12, 14, 15, 16, 17, 18]
    elevations[7] += 3
    keep, error = simplify_ground(elevations, [(3, 15)], controls=controls)
    assert 7 in keep and error <= 1


def test_orientation_compares_rotated_edges_and_round_trip_home():
    from app.modules.planning.orientation import candidate_angles, rank_grid

    angles = candidate_angles([(0, 0), (10, 5), (9, 7), (-1, 2)])
    assert 26.5651 in angles and 116.5651 in angles
    req = SimpleNamespace(home_latitude=37, home_longitude=-6)

    def score(lon):
        route = SimpleNamespace(
            total_distance=100, recommended_speed_ms=5,
            waypoints=[SimpleNamespace(latitude=37, longitude=x, altitude=80) for x in (lon, lon + 0.001)],
        )
        return rank_grid(req, route)[0]

    assert score(-6) < score(-5.99)


@pytest.mark.parametrize("n", [3, 4, 9, 12])
def test_native_home_preserves_rows(n):
    from app.modules.planning.continuous import start_native_grid

    for i in range(n):
        for x in (0, 50, 100):
            rows = [dict(y_rot=j * 30, heading=90, entry_x_rot=0, exit_x_rot=100,
                         entry_lat=j * .00027, exit_lat=j * .00027, entry_lng=0, exit_lng=.0009,
                         seg_len=100) for j in range(n)]
            start_native_grid(rows, i * .00027, x * .000009, x, 20)
            assert rows[0]["y_rot"] == i * 30
            if x != 50 or n % 2 == 0:
                assert rows[0]["entry_x_rot"] == x
            for a, b in zip(rows, rows[1:]):
                assert 0 < abs(a["y_rot"] - b["y_rot"]) <= 60
                assert abs(a["heading"] - b["heading"]) == 180
            for j in range(n):
                spans = sorted(sorted([r["entry_x_rot"], r["exit_x_rot"]]) for r in rows if r["y_rot"] == j * 30)
                assert spans in ([[0, 100]], [[0, 50], [50, 100]])


def test_native_guard_reuse():
    from app.modules.planning.continuous import native_offsets

    for length in (38, 76, 200):
        samples = list(native_offsets(length, True, True, 19))
        assert [x for x, anchor in samples if anchor] == sorted({0, 19, length - 19, length})
        assert len(set(x for x, _ in samples)) == len(samples)
    with pytest.raises(ValueError, match="19 m"):
        list(native_offsets(39, True, True, 19))


def test_cross_link_ground_profile():
    from app.modules.planning.continuous import simplify_ground

    heights = [101.42, 100.43, 99.37, 98.48, 97.61, 96.71, 96.24, 96.08, 96.16, 96.20, 96.11, 95.44, 94.61, 95.13]
    kept, error = simplify_ground(heights, [])
    assert kept[:2] == [0, 1] and kept[-2:] == [12, 13]
    assert len(kept) < len(heights)
    for a, b in zip(kept, kept[1:]):
        for i in range(a + 1, b):
            estimate = heights[a] + (heights[b] - heights[a]) * (i - a) / (b - a)
            assert abs(heights[i] - estimate) <= error + 1e-8
    assert error <= 1
