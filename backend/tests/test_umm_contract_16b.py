"""Fase 16B — Web UMM contract repair.

Pins the repaired pipeline:

    compute_grid/compute_corridor
      → build_universal_mission (ONCE, at planning time)
      → response.umm (normative block)
      → Save Mission persists it verbatim inside grid_result_json
      → Reopen → Export /export/umm/m2d
      → null-free .m2d payload consumable by Flight's MissionDocument

Legacy compatibility: flat blobs (43 historical missions) keep parsing; the
waypoint_mode→altitude_mode corruption (H3) is fixed via explicit mapping.
"""

import json

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker

from app.core.auth import get_current_user_id
from app.core.database import Base, get_db
from app.core.migrations import ensure_migrations
from app.main import app
from app.models.schemas import Camera, Drone, User
from app.modules.mission.validation import parse_mission_blob

USER_ID = "16b-user-0000"
CAMERA_ID = "cam-16b"
DRONE_ID = "dji-p4rtk"

_POLYGON = {"type": "Polygon", "coordinates": [[
    [-5.99, 37.35], [-5.94, 37.35], [-5.94, 37.39], [-5.99, 37.39], [-5.99, 37.35],
]]}
_CENTERLINE = {"type": "LineString", "coordinates": [[-5.99, 37.36], [-5.965, 37.37], [-5.94, 37.38]]}


@pytest.fixture()
def client(tmp_path):
    engine = create_engine(f"sqlite:///{tmp_path / 'r16b.db'}", connect_args={"check_same_thread": False})
    Base.metadata.create_all(engine)
    ensure_migrations(engine)
    session_factory = sessionmaker(bind=engine, autocommit=False, autoflush=False)

    def _override():
        db = session_factory()
        try:
            yield db
        finally:
            db.close()

    db = session_factory()
    db.add(User(id=USER_ID, full_name="B", email="b@x.io", hashed_password="x"))
    db.add(Camera(id=CAMERA_ID, name="1\" CMOS 20 MP", sensor_width_mm=13.2, sensor_height_mm=8.8,
                  image_width_px=5472, image_height_px=3648, focal_length_mm=8.8, pixel_size_um=2.41))
    db.add(Drone(id=DRONE_ID, name="Phantom 4 RTK", manufacturer="DJI", weight_kg=1.4,
                 max_speed_ms=15.0, flight_time_min=30.0, max_altitude_m=6000.0, camera_id=CAMERA_ID))
    db.commit()
    db.close()

    app.dependency_overrides[get_db] = _override
    app.dependency_overrides[get_current_user_id] = lambda: USER_ID
    with TestClient(app) as c:
        yield c
    app.dependency_overrides.pop(get_db, None)
    app.dependency_overrides.pop(get_current_user_id, None)


def _grid(**over):
    p = {"polygon": _POLYGON, "altitude": 120.0, "overlap_frontal": 75.0, "overlap_lateral": 65.0,
         "camera_id": CAMERA_ID, "drone_id": DRONE_ID, "altitude_mode": "takeoff"}
    p.update(over)
    return p


def _corridor(**over):
    p = {"centerline": _CENTERLINE, "width_left": 80.0, "width_right": 80.0, "altitude": 100.0,
         "overlap_frontal": 75.0, "overlap_lateral": 65.0, "camera_id": CAMERA_ID,
         "drone_id": DRONE_ID, "altitude_mode": "takeoff"}
    p.update(over)
    return p


def _save_and_export(client, plan_resp, mission_type, polygon="", centerline="", name="16B Mission"):
    """Real pipeline: planner → Save Mission API → reopen → export .m2d."""
    assert plan_resp.status_code == 200, plan_resp.text
    result = plan_resp.json()
    proj = client.post("/api/v1/projects", json={"name": "P16B"}).json()
    saved = client.post(f"/api/v1/projects/{proj['id']}/missions", json={
        "name": name,
        "mission_type": mission_type,
        "polygon_geojson": polygon,
        "centerline_geojson": centerline,
        "waypoints_json": json.dumps(result["waypoints"]),
        "parameters_json": "{}",
        # Frontend persists the WHOLE engine response verbatim — now including umm.
        "grid_result_json": json.dumps(result),
    })
    assert saved.status_code == 200, saved.text
    row = client.get(f"/api/v1/missions/{saved.json()['id']}").json()
    blob = json.loads(row["grid_result_json"])
    body = {"mission": {**blob, "mission_id": row["lineage_id"], "name": row["name"]}}
    r = client.post("/api/v1/export/umm/m2d", json=body)
    assert r.status_code == 200, r.text[:400]
    return result.get("umm"), json.loads(r.content)


# ── H4: planning endpoints build the single normative UMM ────────────────────


def test_grid_planning_builds_normative_umm(client):
    resp = client.post("/api/v1/planning/grid", json=_grid())
    umm = resp.json()["umm"]
    assert umm is not None
    assert umm["mission_type"] == "grid"
    assert umm["schema_version"] == "1.0"
    par = umm["parameters"]
    assert par["altitude_mode"] == "takeoff"
    assert par["overlap_frontal"] == 75.0 and par["overlap_lateral"] == 65.0
    assert par["drone_id"] == DRONE_ID and par["camera_id"] == CAMERA_ID
    # Typed waypoints carry per-waypoint speed from the engine recommendation.
    wps = umm["waypoints"]
    assert len(wps) > 0
    assert all(w["speed_mps"] == par["speed_ms"] for w in wps)
    assert all(w["curve_size_m"] == 0.0 for w in wps)  # straight grid


def test_grid_capture_plan_time_is_complete(client):
    resp = client.post("/api/v1/planning/grid", json=_grid())
    cp = resp.json()["umm"]["capture_plan"]
    ci = resp.json()["capture_interval"]
    assert cp["mode"] == "TIME"
    assert cp["scientific_interval_s"] == pytest.approx(ci["ideal_interval_s"])
    assert cp["commercial_interval_s"] == ci["recommended_interval_s"] > 0
    assert cp["photo_spacing_m"] == pytest.approx(ci["actual_photo_spacing_m"])
    assert cp["status"] == ci["status"] == "VALID"


def test_profiles_come_from_real_rows(client):
    resp = client.post("/api/v1/planning/grid", json=_grid())
    umm = resp.json()["umm"]
    assert umm["drone_profile"]["id"] == DRONE_ID
    assert umm["drone_profile"]["name"] == "Phantom 4 RTK"
    cam = umm["camera_profile"]
    assert cam["id"] == CAMERA_ID
    assert cam["sensor_width_mm"] == 13.2
    assert cam["resolution_width_px"] == 5472


def test_corridor_umm_has_geometry_turn_plan_and_curve_sizes(client):
    resp = client.post("/api/v1/planning/corridor", json=_corridor(
        turn_radius={"mode": "AUTO", "mission_type": "LINEAR_CORRIDOR"}))
    umm = resp.json()["umm"]
    assert umm["mission_type"] == "linear_corridor"
    geo = umm["geometry"]
    assert geo["centerline_geojson"]["type"] == "LineString"
    trr = umm["turn_radius_result"]
    assert trr["mode"] == "AUTO" and trr["radius_m"] > 0
    tp = umm["turn_plan"]
    assert tp is not None and tp["radius_m"] == pytest.approx(trr["radius_m"])
    # H2: per-waypoint curve sizes copied from the engine plan, never recomputed.
    pcs = trr["per_waypoint_curve_size"]
    wps = umm["waypoints"]
    applied = {int(k): v for k, v in pcs.items()}
    for idx, value in applied.items():
        assert wps[idx]["curve_size_m"] == pytest.approx(float(value))
    assert any(w["curve_size_m"] > 0 for w in wps)


# ── H3: altitude modes ────────────────────────────────────────────────────────


@pytest.mark.parametrize("mode,expected", [("takeoff", "takeoff"), ("ground", "ground")])
@pytest.mark.parametrize("kind,path", [
    ("area", "/api/v1/planning/grid"),
    ("corridor", "/api/v1/planning/corridor"),
])
def test_altitude_modes_pass_through_normatively(client, kind, path, mode, expected):
    body = _grid(altitude_mode=mode) if kind == "area" else _corridor(altitude_mode=mode)
    resp = client.post(path, json=body)
    assert resp.status_code == 200, resp.text
    assert resp.json()["umm"]["parameters"]["altitude_mode"] == expected


def test_legacy_waypoint_mode_maps_to_altitude_not_passthrough(client):
    blob = {"waypoints": [{"latitude": 37.3, "longitude": -5.9, "altitude": 100, "heading": 90}],
            "total_distance": 10.0, "estimated_time_sec": 5.0}
    blob["waypoint_mode"] = "vertex"
    assert parse_mission_blob(dict(blob)).parameters.altitude_mode == "takeoff"
    blob["waypoint_mode"] = "terrain"
    assert parse_mission_blob(dict(blob)).parameters.altitude_mode == "ground"
    blob["waypoint_mode"] = "photo"
    assert parse_mission_blob(dict(blob)).parameters.altitude_mode == "takeoff"


# ── Full pipeline: Save → Reopen → Export produces a Flight-ready payload ────


def _assert_null_free(node, path="payload"):
    if isinstance(node, dict):
        for k, v in node.items():
            assert v is not None, f"{path}.{k} is null"
            _assert_null_free(v, f"{path}.{k}")
    elif isinstance(node, list):
        for i, v in enumerate(node):
            _assert_null_free(v, f"{path}[{i}]")


def test_area_pipeline_export_is_null_free_and_flight_ready(client):
    umm, env = _save_and_export(client, client.post("/api/v1/planning/grid", json=_grid()), "AREA_GRID")
    p = env["payload"]
    _assert_null_free(p)
    assert p["name"] == "16B Mission"
    assert p["mission_id"]
    assert p["capture_plan"]["mode"] == "TIME"
    assert p["drone_profile"]["name"] == "Phantom 4 RTK"
    assert p["camera_profile"]["sensor_width_mm"] == 13.2
    assert p["parameters"]["altitude_mode"] == "takeoff"
    assert all(w["speed_mps"] > 0 for w in p["waypoints"])
    assert umm["metrics"]["gsd_cm"] == p["metrics"]["gsd_cm"]


def test_curved_corridor_export_carries_real_curve_sizes(client):
    _, env = _save_and_export(
        client,
        client.post("/api/v1/planning/corridor", json=_corridor(
            turn_radius={"mode": "AUTO", "mission_type": "LINEAR_CORRIDOR"})),
        "LINEAR_CORRIDOR",
    )
    p = env["payload"]
    _assert_null_free(p)
    assert p["turn_plan"]["radius_m"] > 0
    pcs = p["turn_radius_result"]["per_waypoint_curve_size"]
    assert pcs
    for idx, value in pcs.items():
        assert p["waypoints"][int(idx)]["curve_size_m"] == pytest.approx(value)


def test_double_export_stability_with_normative_umm(client):
    resp = client.post("/api/v1/planning/grid", json=_grid())
    result = resp.json()
    proj = client.post("/api/v1/projects", json={"name": "P16B-stab"}).json()
    saved = client.post(f"/api/v1/projects/{proj['id']}/missions", json={
        "name": "16B Stable",
        "mission_type": "AREA_GRID",
        "polygon_geojson": json.dumps(_POLYGON),
        "waypoints_json": json.dumps(result["waypoints"]),
        "parameters_json": "{}",
        "grid_result_json": json.dumps(result),
    }).json()
    row = client.get(f"/api/v1/missions/{saved['id']}").json()
    blob = json.loads(row["grid_result_json"])
    body = {"mission": {**blob, "mission_id": row["lineage_id"], "name": row["name"]}}
    e1 = json.loads(client.post("/api/v1/export/umm/m2d", json=body).content)
    e2 = json.loads(client.post("/api/v1/export/umm/m2d", json=body).content)
    assert e1["sha256"] == e2["sha256"]
    assert e1["mission"]["lineage_id"] == e2["mission"]["lineage_id"]


# ── Legacy adapter ────────────────────────────────────────────────────────────


def test_nested_umm_identity_row_wins_over_block(client):
    data = {
        "umm": {"mission_type": "grid", "schema_version": "1.0", "name": "stale",
                "parameters": {"altitude_m": 120}, "waypoints": [], "metrics": {}},
        "mission_id": "row-id", "name": "row-name",
    }
    mission = parse_mission_blob(data)
    assert mission.mission_id == "row-id"
    assert mission.name == "row-name"
    assert mission.parameters.altitude_m == 120


def test_legacy_flat_blobs_keep_parsing_without_umm():
    legacy = {
        "waypoints": [{"latitude": 1.0, "longitude": 1.0, "altitude": 120, "heading": 90}],
        "total_distance": 900.0, "estimated_time_sec": 60.0, "battery_count": 1,
        "gsd": 2.5, "footprint_width": 100.0, "footprint_height": 70.0,
        "line_spacing": 50.0, "photo_spacing": 25.0, "num_lines": 4, "photo_count": 18,
        "capture_interval": {"recommended_interval_s": 3, "ideal_interval_s": 2.6,
                             "actual_photo_spacing_m": 20.0, "status": "VALID"},
    }
    mission = parse_mission_blob(dict(legacy))
    # The parser is an adapter, not a second builder: it never synthesizes a
    # rich capture_plan from the legacy block — Flight's reader derives TIME
    # from capture_interval as its documented legacy fallback (Fase 16A).
    assert mission.capture_plan is None
    assert mission.capture_interval == legacy["capture_interval"]
    assert mission.parameters.altitude_mode == "takeoff"  # no waypoint_mode at all
