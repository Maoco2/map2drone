"""Fase 15D — mission-context export + native ``.m2d`` (Web → Flight).

Covers:
* Repeated exports of the same saved mission keep lineage/version/sha stable.
* Round-trip: saved UMM → ``/export/umm/m2d`` envelope → ``parse_mission_blob``
  preserves the critical fields verbatim (Area and Corridor missions).
* Legacy ``/export/{fmt}`` rejects flat payloads for ``m2d`` (canonical route
  ``/export/umm/m2d`` is the only valid path for the native format).
* LCHM >99 waypoints stays rejected via ``/export/check-umm``.
* All 13 exporters remain registered and legacy multi-export still works.
"""

import io
import json
import zipfile

import pytest
from fastapi.testclient import TestClient

from app.main import app
from app.modules.mission import build_universal_mission, parse_mission_blob
from app.schemas.schemas import WaypointSchema

client = TestClient(app)


class _FakeCaptureBlock:
    def model_dump(self, mode="json"):
        return {
            "status": "VALID",
            "recommended_interval_s": 5,
            "ideal_interval_s": 5.3,
        }


class _FakeResult:
    waypoints = [
        WaypointSchema(latitude=37.10, longitude=-3.60, altitude=100.0, heading=90.0, action_type=1),
        WaypointSchema(latitude=37.10, longitude=-3.55, altitude=100.0, heading=90.0, action_type=1),
        WaypointSchema(latitude=37.10, longitude=-3.50, altitude=100.0, heading=90.0, action_type=-1),
    ]
    total_distance = 1000.0
    estimated_time_sec = 150.0
    photo_count = 2
    battery_count = 1
    gsd = 2.74
    footprint_width = 120.0
    footprint_height = 80.0
    line_spacing = 40.0
    photo_spacing = 20.0
    recommended_speed_ms = 6.8
    num_lines = 1
    waypoint_mode = "photo"
    warnings = []
    capture_interval = _FakeCaptureBlock()
    turn_radius_result = None
    turn_radius_warnings = []
    flight_lines_geojson = {"type": "FeatureCollection", "features": []}
    photo_points = []
    geometry = None
    sweep_deg = 45.0


class _FakeReq:
    altitude = 100.0
    overlap_frontal = 75.0
    overlap_lateral = 65.0
    altitude_mode = "takeoff"
    drone_id = "dji-m3e"
    camera_id = "cam-43-20mp"
    dem_resolution_m = None
    turn_radius = {"mode": "AUTO", "mission_type": "AREA_GRID"}


def _corridor_result():
    class _G:
        polygon_geojson = {"type": "Polygon"}
        flight_lines_geojson = {"type": "FeatureCollection", "features": []}
        centerline_geojson = {"type": "LineString", "coordinates": [[-3.60, 37.10], [-3.50, 37.10]]}
        epsg_out = 32630
        crs_name = "WGS 84 / UTM 30N"
        transformation = "EPSG:4326 -> EPSG:32630"

    result = _FakeResult()
    result.geometry = _G()
    return result


@pytest.fixture
def area_umm():
    return build_universal_mission("grid", _FakeReq(), _FakeResult())


@pytest.fixture
def corridor_umm():
    return build_universal_mission("linear_corridor", _FakeReq(), _corridor_result())


# ── Lineage/version stability ────────────────────────────────────────────────


def test_repeated_exports_keep_lineage_version_and_sha_stable(area_umm):
    payload = area_umm.model_dump(mode="json")
    r1 = client.post("/api/v1/export/umm/m2d", json={"mission": payload})
    r2 = client.post("/api/v1/export/umm/m2d", json={"mission": payload})
    assert r1.status_code == 200 and r2.status_code == 200

    e1, e2 = r1.json(), r2.json()
    # Same saved mission → same lineage, same version, same checksum.
    assert e1["mission"]["lineage_id"] == e2["mission"]["lineage_id"]
    assert e1["mission"]["version"] == e2["mission"]["version"] == 1
    assert e1["mission"]["parent_version"] is None and e2["mission"]["parent_version"] is None
    assert e1["mission"]["producer"] == "MAP2DRONE_WEB"
    assert e1["sha256"] == e2["sha256"]
    assert e1["payload"] == e2["payload"]


# ── Round-trip: saved mission → .m2d → parse_mission_blob ────────────────────


def _assert_roundtrip(umm):
    raw = umm.model_dump(mode="json")
    resp = client.post("/api/v1/export/umm/m2d", json={"mission": raw})
    assert resp.status_code == 200, resp.text
    envelope = resp.json()
    reparsed = parse_mission_blob(envelope["payload"])

    assert reparsed.mission_type == umm.mission_type
    assert reparsed.parameters.altitude_m == umm.parameters.altitude_m
    assert reparsed.metrics.gsd_cm == pytest.approx(umm.metrics.gsd_cm)
    assert len(reparsed.waypoints) == len(umm.waypoints)
    for got, expected in zip(reparsed.waypoints, umm.waypoints):
        assert got.latitude == pytest.approx(expected.latitude)
        assert got.longitude == pytest.approx(expected.longitude)
        assert got.altitude_m == pytest.approx(expected.altitude_m)
        assert got.heading_deg == pytest.approx(expected.heading_deg)
    return envelope


def test_saved_area_mission_roundtrip(area_umm):
    envelope = _assert_roundtrip(area_umm)
    assert envelope["format"] == "M2D"


def test_saved_corridor_mission_roundtrip(corridor_umm):
    envelope = _assert_roundtrip(corridor_umm)
    assert envelope["format"] == "M2D"


# ── Route wiring guards ──────────────────────────────────────────────────────


def test_legacy_route_rejects_flat_payload_for_m2d():
    """The native format must only be produced through /export/umm/m2d."""
    resp = client.post(
        "/api/v1/export/m2d",
        json={
            "project_name": "X",
            "waypoints": [
                {"latitude": 37.18, "longitude": -3.60, "altitude": 100, "heading": 0},
                {"latitude": 37.19, "longitude": -3.59, "altitude": 100, "heading": 90},
            ],
        },
    )
    assert resp.status_code == 400


def test_check_umm_blocks_lchm_over_99_waypoints():
    big = _FakeResult()
    big.waypoints = [
        WaypointSchema(latitude=37.0 + i * 0.001, longitude=-3.60, altitude=100.0, heading=90.0)
        for i in range(105)
    ]
    umm = build_universal_mission("grid", _FakeReq(), big)
    resp = client.post(
        "/api/v1/export/check-umm",
        json={"mission": umm.model_dump(mode="json"), "formats": ["litchi_lchm", "m2d"]},
    )
    assert resp.status_code == 200
    items = {it["id"]: it for it in resp.json()["items"]}
    lchm = [it for it in items.values() if it["name"].lower().startswith("litchi") and ".lchm" in it["extension"]]
    assert lchm and lchm[0]["status"] == "BLOCKED"


# ── Exporter fleet / multi-export non-regression ─────────────────────────────


def test_all_exporters_still_registered():
    resp = client.get("/api/v1/export/formats")
    assert resp.status_code == 200
    ids = [f["id"] for f in resp.json()]
    expected = [
        "litchi", "litchi_lchm", "dji_wpml", "dji_kmz", "qgc",
        "mission_planner", "mavlink", "mavlink_binary", "kml", "kmz",
        "geojson", "gpx", "m2d",
    ]
    for fmt_id in expected:
        assert fmt_id in ids


def test_multi_export_no_regression():
    resp = client.post(
        "/api/v1/export/multi",
        json={
            "formats": ["kml", "gpx"],
            "project_name": "Fase15D",
            "waypoints": [
                {"latitude": 37.18, "longitude": -3.60, "altitude": 100, "heading": 0},
                {"latitude": 37.19, "longitude": -3.59, "altitude": 100, "heading": 90},
            ],
        },
    )
    assert resp.status_code == 200, resp.text
    z = zipfile.ZipFile(io.BytesIO(resp.content))
    names = z.namelist()
    assert any(n.endswith(".kml") for n in names)
    assert any(n.endswith(".gpx") for n in names)
