"""Fase 16C — capture-mode contract coverage (TIME / DISTANCE / NONE).

Pins the full Web → Save → Reopen → Export chain for every capture mode,
the producer-side coherence gate, and the negative contract surface:

  * explicit ``capture_mode`` on planning requests (Literal-validated);
  * DISTANCE reuses the Capture Interval engine's
    ``required_photo_spacing_m`` verbatim — never a second calculation;
  * NONE is a normative plan and must NOT be upgraded by legacy blocks;
  * invalid modes / non-positive intervals / missing required fields /
    incoherent combinations are rejected or tolerated exactly where the
    contract says so.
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

USER_ID = "16c-user-0000"
CAMERA_ID = "cam-16c"
DRONE_ID = "dji-p4rtk"

_POLYGON = {"type": "Polygon", "coordinates": [[
    [-5.99, 37.35], [-5.94, 37.35], [-5.94, 37.39], [-5.99, 37.39], [-5.99, 37.35],
]]}
_CENTERLINE = {"type": "LineString", "coordinates": [[-5.99, 37.36], [-5.965, 37.37], [-5.94, 37.38]]}


@pytest.fixture()
def client(tmp_path):
    engine = create_engine(f"sqlite:///{tmp_path / 'r16c.db'}", connect_args={"check_same_thread": False})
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
    db.add(User(id=USER_ID, full_name="C", email="c@x.io", hashed_password="x"))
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
    p = {"centerline": _CENTERLINE, "width_left": 60.0, "width_right": 60.0, "altitude": 100.0,
         "overlap_frontal": 75.0, "overlap_lateral": 65.0, "camera_id": CAMERA_ID,
         "drone_id": DRONE_ID, "altitude_mode": "takeoff"}
    p.update(over)
    return p


def _full_chain(client, plan_resp, mission_type, polygon="", centerline="", name="16C Mission"):
    """planner → Save Mission API → reopen → double export .m2d."""
    assert plan_resp.status_code == 200, plan_resp.text
    result = plan_resp.json()
    proj = client.post("/api/v1/projects", json={"name": "P16C"}).json()
    saved = client.post(f"/api/v1/projects/{proj['id']}/missions", json={
        "name": name,
        "mission_type": mission_type,
        "polygon_geojson": polygon,
        "centerline_geojson": centerline,
        "waypoints_json": json.dumps(result["waypoints"]),
        "parameters_json": "{}",
        "grid_result_json": json.dumps(result),
    })
    assert saved.status_code == 200, saved.text
    row = client.get(f"/api/v1/missions/{saved.json()['id']}").json()
    blob = json.loads(row["grid_result_json"])
    body = {"mission": {**blob, "mission_id": row["lineage_id"], "name": row["name"]}}
    e1 = json.loads(client.post("/api/v1/export/umm/m2d", json=body).content)
    e2 = json.loads(client.post("/api/v1/export/umm/m2d", json=body).content)
    return result.get("umm"), e1, e2


# ── Web generation of each mode ───────────────────────────────────────────────


def test_default_request_keeps_time_regression(client):
    resp = client.post("/api/v1/planning/grid", json=_grid())
    umm = resp.json()["umm"]
    assert umm["capture_plan"]["mode"] == "TIME"
    assert umm["parameters"]["capture_mode"] == "TIME"


def test_grid_capture_mode_none_is_normative_even_with_camera(client):
    time_resp = client.post("/api/v1/planning/grid", json=_grid()).json()
    none_resp = client.post("/api/v1/planning/grid", json=_grid(capture_mode="NONE")).json()
    cp = none_resp["umm"]["capture_plan"]
    assert cp["mode"] == "NONE"
    assert none_resp["umm"]["parameters"]["capture_mode"] == "NONE"
    # The engine still reports its interval; the user's choice governs the plan.
    assert none_resp["capture_interval"] is not None
    # Physics untouched: identical waypoints to the TIME plan.
    assert [w["latitude"] for w in none_resp["waypoints"]] == [w["latitude"] for w in time_resp["waypoints"]]
    assert len(none_resp["waypoints"]) > 0


def test_corridor_capture_mode_distance_reuses_engine_spacing(client):
    resp = client.post("/api/v1/planning/corridor", json=_corridor(capture_mode="DISTANCE"))
    assert resp.status_code == 200, resp.text
    data = resp.json()
    ci = data["capture_interval"]
    cp = data["umm"]["capture_plan"]
    assert cp["mode"] == "DISTANCE"
    # EXACT copy of the engine value — no second calculation anywhere.
    assert cp["photo_spacing_m"] == pytest.approx(ci["required_photo_spacing_m"])
    assert cp["status"] == ci["status"] == "VALID"
    # TIME-specific fields stay empty for a DISTANCE plan (the exported .m2d
    # drops them entirely under the null-free contract).
    assert cp["scientific_interval_s"] is None and cp["commercial_interval_s"] is None


def test_distance_without_camera_uses_engine_assumptions(client):
    # 16A finding: the engine emits an interval block even without a camera
    # (conservative assumed footprint). DISTANCE therefore still produces a
    # coherent plan; the builder rejects only an unusable spacing value.
    nocam = _corridor(capture_mode="DISTANCE")
    nocam.pop("camera_id")
    resp = client.post("/api/v1/planning/corridor", json=nocam)
    assert resp.status_code == 200, resp.text
    cp = resp.json()["umm"]["capture_plan"]
    assert cp["mode"] == "DISTANCE"
    assert cp["photo_spacing_m"] > 0


def test_builder_rejects_unusable_distance_spacing():
    from app.modules.mission.builder import _capture_plan_from_block

    with pytest.raises(ValueError, match="DISTANCE"):
        _capture_plan_from_block(None, "DISTANCE")
    with pytest.raises(ValueError, match="required_photo_spacing_m"):
        _capture_plan_from_block({"required_photo_spacing_m": None, "status": "ERROR"}, "DISTANCE")
    with pytest.raises(ValueError, match="required_photo_spacing_m"):
        _capture_plan_from_block({"required_photo_spacing_m": 0.0, "status": "ERROR"}, "DISTANCE")


@pytest.mark.parametrize("bad", ["SIDEBAR", "time", "", 3])
def test_invalid_capture_mode_value_rejected_by_schema(client, bad):
    resp = client.post("/api/v1/planning/grid", json=_grid(capture_mode=bad))
    assert resp.status_code == 422


# ── Full chain per mode: Save → Reopen → Export (double, stable) ──────────────


def _assert_null_free(node):
    if isinstance(node, dict):
        for v in node.values():
            assert v is not None
            _assert_null_free(v)
    elif isinstance(node, list):
        for v in node:
            assert v is not None, f"{v} is null"


def test_none_full_chain_exports_normative_plan(client):
    umm, e1, e2 = _full_chain(
        client,
        client.post("/api/v1/planning/grid", json=_grid(capture_mode="NONE")),
        "AREA_GRID", json.dumps(_POLYGON), name="NONE chain",
    )
    p = e1["payload"]
    _assert_null_free(p)
    assert p["capture_plan"] == {"mode": "NONE", "status": "NONE"}
    assert p["parameters"]["capture_mode"] == "NONE"
    assert p["name"] == "NONE chain"
    # Double export stability without changes.
    assert e1["sha256"] == e2["sha256"]
    assert e1["mission"]["lineage_id"] == e2["mission"]["lineage_id"]
    assert e1["mission"]["version"] == e2["mission"]["version"] == 1
    assert umm["capture_plan"]["mode"] == "NONE"


def test_distance_full_chain_preserves_persisted_spacing_exactly(client):
    _, e1, e2 = _full_chain(
        client,
        client.post("/api/v1/planning/corridor", json=_corridor(capture_mode="DISTANCE")),
        "LINEAR_CORRIDOR", "", json.dumps(_CENTERLINE), name="DISTANCE chain",
    )
    p1, p2 = e1["payload"], e2["payload"]
    _assert_null_free(p1)
    assert p1["capture_plan"]["mode"] == "DISTANCE"
    # The persisted distance survives parse → dump → export bit-exact.
    assert p1["capture_plan"]["photo_spacing_m"] == p2["capture_plan"]["photo_spacing_m"]
    assert p1["capture_plan"]["photo_spacing_m"] == 24.976
    assert e1["sha256"] == e2["sha256"]


def test_time_full_chain_still_green(client):
    plan = client.post("/api/v1/planning/grid", json=_grid())
    _, e1, _ = _full_chain(client, plan, "AREA_GRID", json.dumps(_POLYGON))
    p = e1["payload"]
    _assert_null_free(p)
    assert p["capture_plan"]["mode"] == "TIME"
    assert p["capture_plan"]["scientific_interval_s"] > 0
    assert p["capture_plan"]["commercial_interval_s"] > 0


# ── Producer gate: incoherent plans can never leave the backend ───────────────


def _blob_with_capture_plan(plan_block, **extra_wp):
    wp = {"latitude": 37.3, "longitude": -5.9, "altitude_m": 100, "heading_deg": 90,
          "speed_mps": 5, "curve_size_m": 0}
    wp.update(extra_wp)
    blob = {
        "waypoints": [wp],
        "total_distance": 10.0,
        "estimated_time_sec": 5.0,
        "capture_plan": plan_block,
    }
    return {"mission": blob}


@pytest.mark.parametrize("plan_block,fragment", [
    ({"mode": "TIME", "scientific_interval_s": -3.0}, "scientific_interval_s"),
    ({"mode": "TIME", "commercial_interval_s": 0}, "commercial_interval_s"),
    ({"mode": "DISTANCE", "photo_spacing_m": -1.0}, "photo_spacing_m"),
    ({"mode": "TIME"}, "TIME requires"),
    ({"mode": "DISTANCE"}, "DISTANCE requires"),
])
def test_export_rejects_non_positive_intervals_and_missing_required_fields(client, plan_block, fragment):
    resp = client.post("/api/v1/export/umm/m2d", json=_blob_with_capture_plan(plan_block))
    assert resp.status_code == 400, resp.text
    assert fragment in resp.json()["detail"]


def test_export_accepts_explicit_none_and_absent_plan(client):
    ok_none = client.post("/api/v1/export/umm/m2d", json=_blob_with_capture_plan({"mode": "NONE"}))
    assert ok_none.status_code == 200
    legacy = {"mission": {"waypoints": [_blob_with_capture_plan({})["mission"]["waypoints"][0]],
                          "total_distance": 1.0, "estimated_time_sec": 1.0}}
    ok_absent = client.post("/api/v1/export/umm/m2d", json=legacy)
    assert ok_absent.status_code == 200


# ── Consumer tolerance (parser) for malformed blobs ───────────────────────────


def test_parser_drops_malformed_capture_plan_blocks_tolerantly():
    blob = {"waypoints": [{"latitude": 1.0, "longitude": 1.0, "altitude": 120, "heading": 90}],
            "total_distance": 10.0, "estimated_time_sec": 5.0,
            "capture_plan": {"mode": "WARP_SPEED"}}
    mission = parse_mission_blob(dict(blob))
    assert mission.capture_plan is None  # malformed block dropped, no crash

    blob["capture_plan"] = "garbage"
    assert parse_mission_blob(dict(blob)).capture_plan is None


def test_parser_keeps_valid_distance_and_none_plans():
    base = {"waypoints": [], "total_distance": 10.0, "estimated_time_sec": 5.0}
    d = parse_mission_blob({**base, "capture_plan": {"mode": "DISTANCE", "photo_spacing_m": 20.5, "status": "VALID"}})
    assert d.capture_plan.mode.value == "DISTANCE"
    assert d.capture_plan.photo_spacing_m == 20.5
    n = parse_mission_blob({**base, "capture_plan": {"mode": "NONE"}})
    assert n.capture_plan.mode.value == "NONE"


def test_legacy_flat_blob_without_capture_plan_unchanged():
    legacy = {"waypoints": [{"latitude": 1.0, "longitude": 1.0, "altitude": 120, "heading": 90}],
              "total_distance": 900.0, "estimated_time_sec": 60.0,
              "capture_interval": {"recommended_interval_s": 3}}
    mission = parse_mission_blob(dict(legacy))
    assert mission.capture_plan is None  # adapter does NOT synthesize plans
    assert mission.capture_interval["recommended_interval_s"] == 3
