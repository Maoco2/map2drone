"""Tests for the Map2Drone ``.m2d`` exporter (Web → Flight contract, Fase 11).

Acceptance:
* ``/export/umm/m2d`` produces a versioned JSON envelope with the canonical
  UMM payload and a ``sha256`` of that payload.
* The payload is preserved verbatim (nothing recomputed).
* ``mission_version == 1``, ``parent_version == null``, ``producer ==
  MAP2DRONE_WEB`` for Web exports.
* Changing the payload changes the ``sha256``; the envelope can be re-wrapped
  as a new version without mutating the original.
"""

import json

import pytest

from app.modules.export import get_exporter
from app.modules.export.adapters import from_universal_mission
from app.modules.export.m2d import (
    PRODUCER_WEB,
    build_m2d_envelope,
    lineage_id_for,
    new_mission_version,
    payload_sha256,
)
from app.modules.mission import build_universal_mission
from app.schemas.schemas import WaypointSchema


class _FakeCaptureBlock:
    def model_dump(self, mode="json"):
        return {
            "status": "VALID",
            "recommended_interval_s": 5,
            "ideal_interval_s": 5.3,
            "actual_photo_spacing_m": 36.4,
            "required_photo_spacing_m": 37.8,
            "required_front_overlap": 75.0,
        }


_TURN_PLAN = {
    "mission_type": "AREA_GRID",
    "mode": "AUTO",
    "status": "VALID",
    "radius_m": 12.6,
    "turn_count": 1,
    "turns": [
        {
            "mode": "AUTO",
            "status": "VALID",
            "radius_m": 12.6,
            "safe_radius_m": 12.6,
            "available_radius_m": 15.0,
            "turn_angle_deg": 180.0,
            "turn_speed_ms": 6.8,
            "turn_distance_m": 39.6,
            "turn_duration_s": 5.8,
            "photo_capture_recommended_during_turn": False,
            "warnings": [],
            "geometry": {"type": "FeatureCollection", "features": []},
        }
    ],
    "per_waypoint_curve_size": {2: 12.6},
    "warnings": [],
    "geometry": {"type": "FeatureCollection", "features": []},
    "epsg": 32630,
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
    turn_radius_result = _TURN_PLAN
    turn_radius_warnings = []
    flight_lines_geojson = {"type": "FeatureCollection", "features": []}
    photo_points = []
    geometry = None
    sweep_deg = 45.0
    mission_id = None


class _FakeReq:
    altitude = 100.0
    overlap_frontal = 75.0
    overlap_lateral = 65.0
    altitude_mode = "takeoff"
    drone_id = "dji-m3e"
    camera_id = "cam-43-20mp"
    dem_resolution_m = None
    turn_radius = {"mode": "AUTO", "mission_type": "AREA_GRID"}


@pytest.fixture
def mission():
    return build_universal_mission("grid", _FakeReq(), _FakeResult())


def test_m2d_export_preserves_payload_verbatim(mission):
    exporter = get_exporter("m2d")
    data = from_universal_mission(mission)
    data.options["m2d_umm_payload"] = mission.model_dump(mode="json")
    result = exporter.export(data)

    envelope = json.loads(result.data)
    assert envelope["format"] == "M2D"
    assert envelope["format_version"] == "1.0"

    assert envelope["mission"]["version"] == 1
    assert envelope["mission"]["parent_version"] is None
    assert envelope["mission"]["producer"] == PRODUCER_WEB
    assert envelope["mission"]["modified_at"] is None
    assert envelope["mission"]["modification_reason"] is None

    # Payload is the canonical UMM dict, checksum matches it.
    payload = envelope["payload"]
    assert envelope["sha256"] == payload_sha256(payload)
    assert payload["schema_version"] == "1.0"
    assert payload["mission_type"] == "grid"
    assert len(payload["waypoints"]) == 3
    assert payload["metrics"]["gsd_cm"] == pytest.approx(2.74)


def test_m2d_sha256_changes_with_payload(mission):
    base = build_m2d_envelope(mission.model_dump(mode="json"))
    edited = mission.model_dump(mode="json")
    edited["parameters"]["altitude_m"] = 120.0

    assert base["sha256"] != payload_sha256(edited)
    assert build_m2d_envelope(edited)["sha256"] != base["sha256"]


def test_m2d_versioning_never_overwrites(mission):
    v1 = build_m2d_envelope(mission.model_dump(mode="json"))
    edited = mission.model_dump(mode="json")
    edited["parameters"]["altitude_m"] = 120.0
    v2 = new_mission_version(v1, edited, producer="MAP2DRONE_FLIGHT", modification_reason="altitude changed")

    # Same lineage, version +1, parent points at v1, new sha256, immutable v1.
    assert v1["mission"]["lineage_id"] == v2["mission"]["lineage_id"]
    assert v2["mission"]["version"] == v1["mission"]["version"] + 1
    assert v2["mission"]["parent_version"] == v1["mission"]["version"]
    assert v2["mission"]["producer"] == "MAP2DRONE_FLIGHT"
    assert v2["mission"]["modification_reason"] == "altitude changed"
    assert v2["mission"]["modified_at"] is not None
    assert v2["sha256"] != v1["sha256"]
    assert v1["mission"]["version"] == 1
    assert v1["mission"]["parent_version"] is None
    assert v1["mission"]["modified_at"] is None


def test_m2d_lineage_deterministic_from_mission_id():
    p1 = {"mission_id": "abc-123", "name": "A"}
    p2 = {"mission_id": "abc-123", "name": "B"}
    p3 = {"mission_id": "other", "name": "A"}
    assert lineage_id_for(p1) == lineage_id_for(p2) == "abc-123"
    assert lineage_id_for(p3) == "other"


def test_m2d_lineage_stable_without_mission_id():
    # Lineage anchors on the mission identity (created_at), stable across edits.
    a = {"created_at": "2026-01-01T00:00:00Z", "name": "Mission", "waypoints": [{"latitude": 37.0}]}
    b = {"created_at": "2026-01-01T00:00:00Z", "name": "Mission", "waypoints": [{"latitude": 38.0}]}
    c = {"created_at": "2026-02-01T00:00:00Z", "name": "Mission", "waypoints": [{"latitude": 37.0}]}
    assert lineage_id_for(a) == lineage_id_for(b)  # same mission, edited
    assert lineage_id_for(a) != lineage_id_for(c)  # different mission


def test_m2d_endpoint_roundtrip(mission):
    from fastapi.testclient import TestClient

    from app.main import app

    client = TestClient(app)
    payload = mission.model_dump(mode="json")
    resp = client.post(
        "/api/v1/export/umm/m2d",
        json={"mission": payload, "options": {}},
    )
    assert resp.status_code == 200, resp.text
    envelope = resp.json()
    assert envelope["format"] == "M2D"
    assert envelope["mission"]["producer"] == PRODUCER_WEB
    assert envelope["sha256"] == payload_sha256(envelope["payload"])
    # Fase 16B: the .m2d contract is null-free — compare against the input
    # with the same optional=None → ABSENT policy applied.
    from app.api.v1.endpoints import _strip_nulls

    expected = _strip_nulls(mission.model_dump(mode="json", exclude_none=True))
    assert envelope["payload"]["waypoints"] == expected["waypoints"]
    assert "Content-Disposition" in resp.headers
    assert resp.headers["Content-Disposition"].endswith(".m2d\"")
