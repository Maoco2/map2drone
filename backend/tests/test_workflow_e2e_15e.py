"""Fase 15E — E2E workflow integration tests (Web baseline).

Full operator flow against an isolated database (never the real
``map2drone.db``; ``get_db``/``get_current_user_id`` are overridden):

  create project → create mission (Área / Corredor) → generate plan →
  save → reopen → edit → save again → export .m2d twice with stable
  lineage/version/sha.

Legacy compatibility is covered too: missions saved without the
``centerline_geojson`` column value still reopen via the
``grid_result_json.geometry.centerline_geojson`` fallback.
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

USER_ID = "wf-user-0000-0000"
CAMERA_ID = "cam-wf-20mp"
DRONE_ID = "dji-p4rtk"

_POLYGON = {
    "type": "Polygon",
    "coordinates": [
        [
            [-5.99, 37.35],
            [-5.94, 37.35],
            [-5.94, 37.39],
            [-5.99, 37.39],
            [-5.99, 37.35],
        ]
    ],
}

_CENTERLINE = {
    "type": "LineString",
    "coordinates": [[-5.99, 37.36], [-5.965, 37.37], [-5.94, 37.38]],
}


@pytest.fixture()
def client(tmp_path):
    engine = create_engine(
        f"sqlite:///{tmp_path / 'wf.db'}", connect_args={"check_same_thread": False}
    )
    Base.metadata.create_all(engine)
    ensure_migrations(engine)
    session_factory = sessionmaker(bind=engine, autocommit=False, autoflush=False)

    def _override_get_db():
        db = session_factory()
        try:
            yield db
        finally:
            db.close()

    db = session_factory()
    db.add(User(id=USER_ID, full_name="WF", email="wf@x.io", hashed_password="x"))
    db.add(Camera(id=CAMERA_ID, name="20MP", sensor_width_mm=13.2, sensor_height_mm=8.8,
                  image_width_px=5472, image_height_px=3648, focal_length_mm=8.8,
                  pixel_size_um=2.41))
    db.add(Drone(id=DRONE_ID, name="Phantom 4 RTK", manufacturer="DJI", weight_kg=1.4,
                 max_speed_ms=15.0, flight_time_min=30.0, max_altitude_m=6000.0,
                 camera_id=CAMERA_ID))
    db.commit()
    db.close()

    app.dependency_overrides[get_db] = _override_get_db
    app.dependency_overrides[get_current_user_id] = lambda: USER_ID
    with TestClient(app) as c:
        yield c
    app.dependency_overrides.pop(get_db, None)
    app.dependency_overrides.pop(get_current_user_id, None)


def _grid_payload(**overrides) -> dict:
    payload = {
        "polygon": _POLYGON,
        "altitude": 120.0,
        "overlap_frontal": 75.0,
        "overlap_lateral": 65.0,
        "camera_id": CAMERA_ID,
        "drone_id": DRONE_ID,
        "altitude_mode": "takeoff",
    }
    payload.update(overrides)
    return payload


def _corridor_payload(**overrides) -> dict:
    payload = {
        "centerline": _CENTERLINE,
        "width_left": 60.0,
        "width_right": 60.0,
        "altitude": 100.0,
        "overlap_frontal": 75.0,
        "overlap_lateral": 65.0,
        "camera_id": CAMERA_ID,
        "drone_id": DRONE_ID,
        "altitude_mode": "takeoff",
    }
    payload.update(overrides)
    return payload


def _create_project(client, name: str) -> dict:
    resp = client.post("/api/v1/projects", json={"name": name})
    assert resp.status_code == 200, resp.text
    return resp.json()


def _save_mission(client, project_id: str, body: dict) -> dict:
    resp = client.post(f"/api/v1/projects/{project_id}/missions", json=body)
    assert resp.status_code == 200, resp.text
    return resp.json()


# ── Flujo Área ───────────────────────────────────────────────────────────────


def test_area_workflow_save_reopen_edit_export(client):
    project = _create_project(client, "CRA 1 YUMBO")

    # Generate (transient plan — nothing persisted yet).
    gen = client.post("/api/v1/planning/grid", json=_grid_payload())
    assert gen.status_code == 200, gen.text
    grid = gen.json()
    assert len(grid["waypoints"]) > 0

    # Save.
    saved = _save_mission(client, project["id"], {
        "name": "CALLE 15",
        "mission_type": "AREA_GRID",
        "polygon_geojson": json.dumps(_POLYGON),
        "parameters_json": json.dumps({
            "altitude": 120, "overlap_frontal": 75, "overlap_lateral": 65,
            "drone_id": DRONE_ID, "camera_id": CAMERA_ID, "altitude_mode": "takeoff",
        }),
        "waypoints_json": json.dumps(grid["waypoints"]),
        "grid_result_json": json.dumps(grid),
    })
    assert saved["lineage_id"], "lineage must be generated on first save"
    assert saved["mission_version"] == 1 and saved["parent_version"] is None

    # Reopen (browser reload equivalent).
    reopened = client.get(f"/api/v1/missions/{saved['id']}")
    assert reopened.status_code == 200, reopened.text
    mission = reopened.json()
    assert mission["mission_type"] == "AREA_GRID"
    params = json.loads(mission["parameters_json"])
    assert params["drone_id"] == DRONE_ID

    # Edit → save again: lineage/version stable.
    upd = client.put(f"/api/v1/missions/{saved['id']}", json={"name": "CALLE 15 EDIT"})
    assert upd.status_code == 200, upd.text
    edited = upd.json()
    assert edited["lineage_id"] == saved["lineage_id"]
    assert edited["mission_version"] == 1 and edited["parent_version"] is None

    # Export .m2d twice from the persisted UMM, anchoring the exporter lineage
    # to the real saved mission (same wiring the Web uses): stable
    # lineage/version/sha and lineage == mission.lineage_id.
    umm = json.loads(mission["grid_result_json"])
    body = {"mission": {**umm, "mission_id": saved["lineage_id"]}}
    r1 = client.post("/api/v1/export/umm/m2d", json=body)
    r2 = client.post("/api/v1/export/umm/m2d", json=body)
    assert r1.status_code == 200 and r2.status_code == 200
    e1, e2 = r1.json(), r2.json()
    assert e1["mission"]["lineage_id"] == e2["mission"]["lineage_id"]
    assert e1["mission"]["lineage_id"] == saved["lineage_id"]
    assert e1["mission"]["version"] == e2["mission"]["version"]
    assert e1["sha256"] == e2["sha256"]
    # Flat planner waypoints are preserved verbatim (canonical key names).
    assert len(e1["payload"]["waypoints"]) == len(umm["waypoints"])
    for got, expected in zip(e1["payload"]["waypoints"], umm["waypoints"]):
        assert got["latitude"] == pytest.approx(expected["latitude"])
        assert got["longitude"] == pytest.approx(expected["longitude"])
        assert got["altitude_m"] == pytest.approx(expected["altitude"])

    # Dirty-state protection data: editing planner inputs marks dirty in UI;
    # the exported file always equals the last saved UMM.
    assert e1["payload"]["metrics"]["photo_count"] == grid["photo_count"]


# ── Flujo Corredor ───────────────────────────────────────────────────────────


def test_corridor_workflow_save_reopen_export(client):
    project = _create_project(client, "VÍA FERREA")

    gen = client.post("/api/v1/planning/corridor", json=_corridor_payload())
    assert gen.status_code == 200, gen.text
    corridor = gen.json()
    centerline_in_plan = corridor.get("geometry", {}).get("centerline_geojson")
    assert centerline_in_plan, "corridor plan must embed its centerline"

    # Save WITH the dedicated centerline column (current Web behavior).
    saved = _save_mission(client, project["id"], {
        "name": "TRAMO 1",
        "mission_type": "LINEAR_CORRIDOR",
        "polygon_geojson": json.dumps(corridor["geometry"]["polygon_geojson"]),
        "centerline_geojson": json.dumps(centerline_in_plan),
        "parameters_json": json.dumps({
            "altitude": 100, "overlap_frontal": 75, "overlap_lateral": 65,
            "drone_id": DRONE_ID, "camera_id": CAMERA_ID, "altitude_mode": "takeoff",
            "width_left": 60, "width_right": 60,
        }),
        "waypoints_json": json.dumps(corridor["waypoints"]),
        "grid_result_json": json.dumps(corridor),
    })
    assert saved["lineage_id"] and saved["mission_version"] == 1

    reopened = client.get(f"/api/v1/missions/{saved['id']}").json()
    assert reopened["mission_type"] == "LINEAR_CORRIDOR"
    assert json.loads(reopened["centerline_geojson"])["type"] == "LineString"

    umm = json.loads(reopened["grid_result_json"])
    resp = client.post("/api/v1/export/umm/m2d", json={"mission": umm})
    assert resp.status_code == 200, resp.text


def test_legacy_corridor_centerline_fallback_from_grid_result(client):
    """Missions saved before 15B carry the centerline only inside
    grid_result_json.geometry — they must still be exportable."""
    project = _create_project(client, "LEGACY")

    gen = client.post("/api/v1/planning/corridor", json=_corridor_payload())
    corridor = gen.json()

    saved = _save_mission(client, project["id"], {
        "name": "LEGACY SIN COLUMNA",
        "mission_type": "linear_corridor",  # legacy type label
        "polygon_geojson": "",
        # No centerline column payload at all.
        "waypoints_json": json.dumps(corridor["waypoints"]),
        "parameters_json": "{}",
        "grid_result_json": json.dumps(corridor),
    })

    reopened = client.get(f"/api/v1/missions/{saved['id']}").json()
    # Column empty but fallback present inside the persisted plan.
    assert not reopened.get("centerline_geojson")
    umm = json.loads(reopened["grid_result_json"])
    assert umm["geometry"]["centerline_geojson"]["type"] == "LineString"

    resp = client.post("/api/v1/export/umm/m2d", json={"mission": umm})
    assert resp.status_code == 200, resp.text


def test_missing_project_and_mission_return_friendly_404(client):
    assert client.get("/api/v1/projects/no-such-project").status_code == 404
    assert client.get("/api/v1/missions/no-such-mission").status_code == 404
