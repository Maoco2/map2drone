"""Fase 15B — persistent editable mission foundation tests.

All round-trip/migration tests run against a fresh, isolated SQLite database
(never the real ``map2drone.db``). The two endpoint tests call the route
functions directly with an injected session so no server/startup side effect
touches the real DB.
"""

from __future__ import annotations

import json
import sqlite3

import pytest
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker

from app.core.database import Base
from app.core.migrations import ensure_migrations
from app.core.mission_types import MissionType, normalize_mission_type
from app.models.schemas import Camera, Mission, Project, User


@pytest.fixture()
def session_factory(tmp_path):
    engine = create_engine(f"sqlite:///{tmp_path / 'test.db'}", connect_args={"check_same_thread": False})
    Base.metadata.create_all(engine)
    ensure_migrations(engine)
    return sessionmaker(bind=engine, autocommit=False, autoflush=False)


def _project(db) -> Project:
    user = User(full_name="T", email=f"u-{uuid4()}@x.io", hashed_password="x")
    db.add(user)
    db.flush()
    proj = Project(name="P", user_id=user.id)
    db.add(proj)
    db.flush()
    return proj


def _camera(db) -> Camera:
    cam = Camera(
        name="1-inch",
        sensor_width_mm=13.2,
        sensor_height_mm=8.8,
        image_width_px=5472,
        image_height_px=3648,
        focal_length_mm=8.8,
        pixel_size_um=2.41,
    )
    db.add(cam)
    db.flush()
    return cam


def _mission_grid_payload() -> dict:
    return {
        "polygon": json.dumps({"type": "Polygon", "coordinates": [[[0, 0], [0, 1], [1, 1], [1, 0], [0, 0]]]}),
        "parameters": json.dumps(
            {
                "altitude": 120, "overlap_frontal": 75, "overlap_lateral": 65,
                "drone_id": "d1", "camera_id": "c1", "altitude_mode": "takeoff",
            },
        ),
        "waypoints": json.dumps([{"latitude": 1.0, "longitude": 1.0, "altitude": 120, "heading": 90}]),
        "grid_result": json.dumps({"total_distance": 1000.0, "photo_count": 10}),
    }


def _mission_corridor_payload() -> dict:
    centerline = {"type": "LineString", "coordinates": [[-3.6, 37.1], [-3.55, 37.1], [-3.5, 37.1]]}
    return {
        "centerline": json.dumps(centerline),
        "polygon": json.dumps(
            {"type": "Polygon", "coordinates": [[[-3.6, 37.0], [-3.5, 37.0], [-3.5, 37.2], [-3.6, 37.2], [-3.6, 37.0]]]}
        ),
        "parameters": json.dumps(
            {
                "altitude": 100, "overlap_frontal": 75, "overlap_lateral": 65,
                "drone_id": "d1", "camera_id": "c1", "altitude_mode": "takeoff",
                "width_left": 100, "width_right": 100,
            },
        ),
        "waypoints": json.dumps([{"latitude": 37.1, "longitude": -3.6, "altitude": 100, "heading": 90}]),
        "grid_result": json.dumps({"total_distance": 900.0, "photo_count": 8}),
    }


def uuid4() -> str:
    import uuid

    return str(uuid.uuid4())


def _save_mission(
    db, project, *, mission_type="AREA_GRID", name="M", centerline=None,
    polygon="", params="", waypoints="", grid_result="",
) -> Mission:
    m = Mission(
        project_id=project.id,
        name=name,
        mission_type=mission_type,
        polygon_geojson=polygon,
        centerline_geojson=centerline,
        waypoints_json=waypoints,
        parameters_json=params,
        grid_result_json=grid_result,
        lineage_id=uuid4(),
        mission_version=1,
        parent_version=None,
    )
    db.add(m)
    db.commit()
    db.refresh(m)
    return m


# ── Lineage / type ───────────────────────────────────────────────────────────


def test_normalize_mission_type():
    assert normalize_mission_type("grid") == "AREA_GRID"
    assert normalize_mission_type("linear_corridor") == "LINEAR_CORRIDOR"
    assert normalize_mission_type("AREA_GRID") == "AREA_GRID"
    assert normalize_mission_type("LINEAR_CORRIDOR") == "LINEAR_CORRIDOR"
    assert normalize_mission_type(None) == "AREA_GRID"


def test_mission_without_new_fields_has_safe_defaults(session_factory):
    db = session_factory()
    proj = _project(db)
    m = Mission(project_id=proj.id, name="Legacy", mission_type="grid")
    db.add(m)
    db.commit()
    db.refresh(m)
    assert m.centerline_geojson is None
    assert m.lineage_id is None
    assert m.mission_version == 1
    assert m.parent_version is None


def test_lineage_stable_after_update(session_factory):
    db = session_factory()
    proj = _project(db)
    m = _save_mission(db, proj, name="Original")
    lineage = m.lineage_id
    version = m.mission_version
    # Simulate an update that mutates editable state but not lineage/version.
    m.name = "Renamed"
    m.parameters_json = json.dumps({"altitude": 200})
    db.commit()
    db.refresh(m)
    assert m.lineage_id == lineage
    assert m.mission_version == version


# ── Round-trip ────────────────────────────────────────────────────────────────


def test_area_grid_round_trip(session_factory):
    db = session_factory()
    proj = _project(db)
    p = _mission_grid_payload()
    m = _save_mission(
        db, proj, name="Grid A", mission_type="AREA_GRID",
        polygon=p["polygon"], params=p["parameters"], waypoints=p["waypoints"], grid_result=p["grid_result"],
    )
    reloaded = db.query(Mission).filter(Mission.id == m.id).one()
    assert reloaded.name == "Grid A"
    assert reloaded.mission_type == "AREA_GRID"
    assert reloaded.polygon_geojson == p["polygon"]
    assert reloaded.parameters_json == p["parameters"]
    assert reloaded.waypoints_json == p["waypoints"]
    assert reloaded.grid_result_json == p["grid_result"]
    assert reloaded.centerline_geojson is None
    assert reloaded.lineage_id == m.lineage_id


def test_linear_corridor_round_trip_centerline_exact(session_factory):
    db = session_factory()
    proj = _project(db)
    p = _mission_corridor_payload()
    m = _save_mission(
        db, proj, name="Corridor A", mission_type="LINEAR_CORRIDOR",
        centerline=p["centerline"], polygon=p["polygon"], params=p["parameters"],
        waypoints=p["waypoints"], grid_result=p["grid_result"],
    )
    reloaded = db.query(Mission).filter(Mission.id == m.id).one()
    assert reloaded.mission_type == "LINEAR_CORRIDOR"
    assert reloaded.centerline_geojson == p["centerline"]
    # The centerline must be the original input, not derived from the polygon.
    assert json.loads(reloaded.centerline_geojson)["coordinates"][0] == [-3.6, 37.1]
    assert reloaded.polygon_geojson == p["polygon"]


def test_parameters_exact_round_trip(session_factory):
    db = session_factory()
    proj = _project(db)
    params = {
        "altitude": 150, "overlap_frontal": 80, "overlap_lateral": 70,
        "drone_id": "d1", "camera_id": "c1", "altitude_mode": "ground",
    }
    m = _save_mission(db, proj, name="P", params=json.dumps(params))
    reloaded = db.query(Mission).filter(Mission.id == m.id).one()
    assert json.loads(reloaded.parameters_json) == params


def test_generated_waypoints_round_trip(session_factory):
    db = session_factory()
    proj = _project(db)
    wps = [
        {"latitude": 1.0, "longitude": 2.0, "altitude": 120, "heading": 90},
        {"latitude": 1.1, "longitude": 2.1, "altitude": 120, "heading": 90},
    ]
    m = _save_mission(db, proj, name="W", waypoints=json.dumps(wps))
    reloaded = db.query(Mission).filter(Mission.id == m.id).one()
    assert json.loads(reloaded.waypoints_json) == wps


# ── Legacy compatibility ─────────────────────────────────────────────────────


def test_legacy_grid_load_normalizes_type(session_factory):
    db = session_factory()
    proj = _project(db)
    m = _save_mission(db, proj, mission_type="grid", name="Legacy Grid")
    reloaded = db.query(Mission).filter(Mission.id == m.id).one()
    assert reloaded.mission_type == "grid"  # stored legacy value untouched
    assert normalize_mission_type(reloaded.mission_type) == MissionType.AREA_GRID.value


def test_legacy_corridor_centerline_in_grid_result_fallback_source(session_factory):
    db = session_factory()
    proj = _project(db)
    centerline = {"type": "LineString", "coordinates": [[-3.6, 37.1], [-3.5, 37.1]]}
    grid_result = {"total_distance": 900.0, "geometry": {"centerline_geojson": centerline}}
    m = _save_mission(
        db, proj, mission_type="linear_corridor", name="Legacy Corridor",
        centerline=None, grid_result=json.dumps(grid_result),
    )
    reloaded = db.query(Mission).filter(Mission.id == m.id).one()
    assert reloaded.centerline_geojson is None  # legacy: no dedicated column
    blob = json.loads(reloaded.grid_result_json)
    assert blob["geometry"]["centerline_geojson"] == centerline


# ── Migration additive + preserves rows ──────────────────────────────────────


def test_migration_is_additive_and_preserves_rows(tmp_path):
    db_path = tmp_path / "legacy.db"
    con = sqlite3.connect(db_path)
    con.execute(
        "CREATE TABLE missions (id VARCHAR(36) PRIMARY KEY, project_id VARCHAR(36), name VARCHAR(255), "
        "mission_type VARCHAR(50), polygon_geojson TEXT, waypoints_json TEXT, parameters_json TEXT, "
        "grid_result_json TEXT, created_at DATETIME, updated_at DATETIME)"
    )
    for i in range(43):
        con.execute(
            "INSERT INTO missions (id, project_id, name) VALUES (?, ?, ?)",
            (f"legacy-{i}", "p", f"Mission {i}"),
        )
    con.commit()
    con.close()

    engine = create_engine(f"sqlite:///{db_path}")
    applied = ensure_migrations(engine)
    assert set(applied) == {"centerline_geojson", "lineage_id", "mission_version", "parent_version"}

    con = sqlite3.connect(db_path)
    count = con.execute("SELECT COUNT(*) FROM missions").fetchone()[0]
    assert count == 43
    names = con.execute("SELECT COUNT(*) FROM missions WHERE name LIKE 'Mission %'").fetchone()[0]
    assert names == 43
    cols = {r[1] for r in con.execute("PRAGMA table_info(missions)")}
    assert {"centerline_geojson", "lineage_id", "mission_version", "parent_version"} <= cols
    con.close()


# ── Endpoint behavior: Generate vs Save ──────────────────────────────────────


def test_generate_does_not_create_mission(session_factory):
    from app.api.v1.endpoints import calculate_grid
    from app.schemas.schemas import GridRequest

    db = session_factory()
    cam = _camera(db)
    proj = _project(db)
    req = GridRequest(
        polygon={
            "type": "Polygon",
            "coordinates": [[[-3.6, 37.1], [-3.6, 37.2], [-3.5, 37.2], [-3.5, 37.1], [-3.6, 37.1]]],
        },
        altitude=100,
        overlap_frontal=75,
        overlap_lateral=65,
        camera_id=cam.id,
        project_id=proj.id,
    )
    before = db.query(Mission).filter(Mission.project_id == proj.id).count()
    result = calculate_grid(req, db=db)
    after = db.query(Mission).filter(Mission.project_id == proj.id).count()
    assert result.mission_id is None
    assert after == before == 0


def test_save_creates_and_persists_mission(session_factory):
    from app.api.v1.endpoints import create_mission, update_mission
    from app.schemas.schemas import MissionCreate, MissionUpdate

    db = session_factory()
    proj = _project(db)
    created = create_mission(
        proj.id, MissionCreate(name="Saved", mission_type="AREA_GRID"),
        user_id=proj.user_id, db=db,
    )
    assert created.lineage_id is not None
    assert created.mission_version == 1
    assert created.parent_version is None
    assert normalize_mission_type(created.mission_type) == "AREA_GRID"

    centerline = json.dumps({"type": "LineString", "coordinates": [[-3.6, 37.1], [-3.5, 37.1]]})
    updated = update_mission(
        created.id,
        MissionUpdate(centerline_geojson=centerline, parameters_json=json.dumps({"altitude": 100})),
        user_id=proj.user_id, db=db,
    )
    assert updated.centerline_geojson == centerline
    assert updated.lineage_id == created.lineage_id
    assert updated.mission_version == created.mission_version

    reloaded = db.query(Mission).filter(Mission.id == created.id).one()
    assert reloaded.centerline_geojson == centerline
