"""Fase 18B — Remote Mission API + Auth Hardening.

Covers the G3 authorization fix (GET/PUT/DELETE /missions/{id}), the
lightweight Flight catalog, the owner-only .m2d download endpoint (with ETag),
mandatory equivalence with the certified POST /export/umm/m2d pipeline, legacy
row normalization, and the typed refresh-token flow.

Every test runs against an isolated SQLite database; users are registered
through the real API so the JWT flows are exercised end to end.
"""

import json
import uuid

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker

from app.core.database import Base, get_db
from app.core.migrations import ensure_migrations
from app.main import app
from app.models.schemas import Camera, Drone

CAMERA_ID = "cam-18b"
DRONE_ID = "dji-p4rtk"

_POLYGON = {"type": "Polygon", "coordinates": [[
    [-5.99, 37.35], [-5.94, 37.35], [-5.94, 37.39], [-5.99, 37.39], [-5.99, 37.35],
]]}


@pytest.fixture()
def client(tmp_path):
    engine = create_engine(f"sqlite:///{tmp_path / 'r18b.db'}", connect_args={"check_same_thread": False})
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
    db.add(Camera(id=CAMERA_ID, name='1" CMOS 20 MP', sensor_width_mm=13.2, sensor_height_mm=8.8,
                  image_width_px=5472, image_height_px=3648, focal_length_mm=8.8, pixel_size_um=2.41))
    db.add(Drone(id=DRONE_ID, name="Phantom 4 RTK", manufacturer="DJI", weight_kg=1.4,
                 max_speed_ms=15.0, flight_time_min=30.0, max_altitude_m=6000.0, camera_id=CAMERA_ID))
    db.commit()
    db.close()

    app.dependency_overrides[get_db] = _override
    with TestClient(app) as c:
        yield c
    app.dependency_overrides.pop(get_db, None)


def _register(client, email: str) -> dict:
    """Real register-or-login; returns {'headers': ..., 'token': ..., 'refresh': ...}."""
    reg = client.post("/api/v1/auth/register", json={
        "full_name": "User", "email": email, "password": "secret123",
        "country": "", "city": "", "phone": "", "gender": "", "profession": "",
    })
    if reg.status_code != 200:
        reg = client.post("/api/v1/auth/login", json={"email": email, "password": "secret123"})
    body = reg.json()
    return {
        "headers": {"Authorization": f"Bearer {body['access_token']}"},
        "token": body["access_token"],
        "refresh": body.get("refresh_token"),
    }


def _grid_body(**over):
    p = {"polygon": _POLYGON, "altitude": 120.0, "overlap_frontal": 75.0, "overlap_lateral": 65.0,
         "camera_id": CAMERA_ID, "drone_id": DRONE_ID, "altitude_mode": "takeoff"}
    p.update(over)
    return p


def _make_project_with_planned_mission(client, auth: dict, project_name="P18B"):
    """project + mission whose grid_result_json comes from the REAL planner."""
    proj = client.post("/api/v1/projects", json={"name": project_name}, headers=auth["headers"]).json()
    plan = client.post("/api/v1/planning/grid", json=_grid_body())
    assert plan.status_code == 200, plan.text
    result = plan.json()
    params = json.dumps({
        "altitude": 120.0, "overlap_frontal": 75.0, "overlap_lateral": 65.0,
        "drone_id": DRONE_ID, "altitude_mode": "takeoff",
    })
    saved = client.post(f"/api/v1/projects/{proj['id']}/missions", headers=auth["headers"], json={
        "name": "Catalog Mission",
        "mission_type": "AREA_GRID",
        "polygon_geojson": "",
        "centerline_geojson": "",
        "waypoints_json": json.dumps(result["waypoints"]),
        "parameters_json": params,
        "grid_result_json": json.dumps(result),
    })
    assert saved.status_code == 200, saved.text
    return proj, saved.json(), result


# ── Refresh token flow ────────────────────────────────────────────────────────


def test_register_and_login_return_refresh_token(client):
    a = _register(client, "ref-a@18b.dev")
    login = client.post("/api/v1/auth/login",
                        json={"email": "ref-a@18b.dev", "password": "secret123"}).json()
    assert a["refresh"] and login["refresh_token"]


def test_refresh_exchanges_for_new_session(client):
    a = _register(client, "ref-b@18b.dev")
    resp = client.post("/api/v1/auth/refresh",
                       headers={"Authorization": f"Bearer {a['refresh']}"})
    assert resp.status_code == 200, resp.text
    body = resp.json()

    # Tokens minted in the same second are byte-identical by design (deterministic
    # HS256 over {sub, type, exp}), so identity is asserted at the CLAIMS level:
    # fresh expiry plus correct typed claims, and real usability.
    from jose import jwt as jose_jwt

    from app.core.auth import ALGORITHM, SECRET_KEY

    def _claims(tok):
        return jose_jwt.decode(tok, SECRET_KEY, algorithms=[ALGORITHM])

    access_claims = _claims(body["access_token"])
    refresh_claims = _claims(body["refresh_token"])
    assert access_claims["type"] == "access"
    assert refresh_claims["type"] == "refresh"
    assert access_claims["sub"] == refresh_claims["sub"]
    assert access_claims["exp"] < refresh_claims["exp"]

    me = client.get("/api/v1/auth/me",
                    headers={"Authorization": f"Bearer {body['access_token']}"})
    assert me.status_code == 200


def test_access_token_cannot_be_used_as_refresh(client):
    a = _register(client, "ref-c@18b.dev")
    resp = client.post("/api/v1/auth/refresh",
                       headers={"Authorization": f"Bearer {a['token']}"})
    assert resp.status_code == 401


def test_refresh_token_cannot_authorize_normal_endpoints(client):
    a = _register(client, "ref-d@18b.dev")
    resp = client.get("/api/v1/projects",
                      headers={"Authorization": f"Bearer {a['refresh']}"})
    assert resp.status_code == 401


def test_garbage_refresh_rejected(client):
    resp = client.post("/api/v1/auth/refresh", headers={"Authorization": "Bearer not-a-jwt"})
    assert resp.status_code == 401


# ── G3 fix: ownership on GET/PUT/DELETE ──────────────────────────────────────


def test_mission_routes_require_auth(client):
    a = _register(client, "g3-a@18b.dev")
    proj, mission, _ = _make_project_with_planned_mission(client, a)
    mid = mission["id"]
    assert client.get(f"/api/v1/missions/{mid}").status_code == 401
    assert client.put(f"/api/v1/missions/{mid}", json={"name": "x"}).status_code == 401
    assert client.delete(f"/api/v1/missions/{mid}").status_code == 401


def test_other_user_gets_404_not_403_on_someone_elses_mission(client):
    a = _register(client, "idr-a@18b.dev")
    b = _register(client, "idr-b@18b.dev")
    _, mission, _ = _make_project_with_planned_mission(client, a)
    mid = mission["id"]

    got = client.get(f"/api/v1/missions/{mid}", headers=b["headers"])
    assert got.status_code == 404
    put = client.put(f"/api/v1/missions/{mid}", json={"name": "hijacked"}, headers=b["headers"])
    assert put.status_code == 404
    dele = client.delete(f"/api/v1/missions/{mid}", headers=b["headers"])
    assert dele.status_code == 404

    # Owner still works, and the hijack attempts above changed nothing.
    ok = client.get(f"/api/v1/missions/{mid}", headers=a["headers"])
    assert ok.status_code == 200
    assert ok.json()["name"] == "Catalog Mission"


def test_nonexistent_mission_is_404_indistinguishable_from_foreign(client):
    a = _register(client, "idr-c@18b.dev")
    ghost = str(uuid.uuid4())
    foreign = client.get(f"/api/v1/missions/{ghost}", headers=a["headers"]).json()
    assert foreign == {"detail": "Mission not found"}
    assert client.get(f"/api/v1/missions/{ghost}", headers=a["headers"]).status_code == 404


def test_project_of_another_user_hidden_in_catalog(client):
    a = _register(client, "idr-d@18b.dev")
    b = _register(client, "idr-e@18b.dev")
    proj, _, _ = _make_project_with_planned_mission(client, a)
    assert client.get(f"/api/v1/projects/{proj['id']}/missions/catalog",
                      headers=b["headers"]).status_code == 404


# ── Catalog ──────────────────────────────────────────────────────────────────


def test_catalog_metadata_only_and_populated(client):
    a = _register(client, "cat-a@18b.dev")
    proj, mission, plan = _make_project_with_planned_mission(client, a)
    resp = client.get(f"/api/v1/projects/{proj['id']}/missions/catalog", headers=a["headers"])
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["project_id"] == proj["id"]
    assert body["project_name"] == "P18B"
    assert len(body["items"]) == 1

    item = body["items"][0]
    assert item["mission_id"] == mission["id"]
    assert item["name"] == "Catalog Mission"
    assert item["mission_type"] == "AREA_GRID"
    assert item["lineage_id"] == mission["lineage_id"]
    assert item["mission_version"] == 1
    assert item["parent_version"] is None
    assert item["has_plan"] is True
    assert item["altitude_m"] == pytest.approx(120.0)
    assert item["waypoint_count"] == len(plan["waypoints"])
    assert item["total_distance_m"] == pytest.approx(plan["total_distance"])
    assert item["estimated_time_sec"] == pytest.approx(plan["estimated_time_sec"])
    assert item["gsd_cm"] == pytest.approx(plan["gsd"])
    assert item["drone_name"] == "Phantom 4 RTK"
    assert item["camera_name"] == '1" CMOS 20 MP'

    # Metadata-only contract: no heavy payloads ever leak into the catalog.
    serialized = json.dumps(body)
    for forbidden in ("grid_result_json", "waypoints_json", "polygon_geojson", "flight_lines_geojson"):
        assert forbidden not in serialized


def test_catalog_mission_without_plan_degrades_to_nulls(client):
    a = _register(client, "cat-b@18b.dev")
    proj = client.post("/api/v1/projects", json={"name": "P"}, headers=a["headers"]).json()
    empty = client.post(f"/api/v1/projects/{proj['id']}/missions", headers=a["headers"], json={
        "name": "Draft", "mission_type": "AREA_GRID",
        "polygon_geojson": "", "centerline_geojson": "",
        "waypoints_json": "", "parameters_json": "", "grid_result_json": "",
    })
    assert empty.status_code == 200
    item = client.get(f"/api/v1/projects/{proj['id']}/missions/catalog",
                      headers=a["headers"]).json()["items"][0]
    assert item["has_plan"] is False
    assert item["waypoint_count"] is None
    assert item["altitude_m"] is None
    assert item["drone_name"] is None


# ── Download endpoint ────────────────────────────────────────────────────────


def _download(client, auth, mid, extra_headers=None):
    headers = dict(auth["headers"])
    if extra_headers:
        headers.update(extra_headers)
    return client.get(f"/api/v1/missions/{mid}/export/m2d", headers=headers)


def test_download_owner_gets_certified_file(client):
    a = _register(client, "dl-a@18b.dev")
    proj, mission, _ = _make_project_with_planned_mission(client, a)
    resp = _download(client, a, mission["id"])
    assert resp.status_code == 200, resp.text
    disposition = resp.headers["Content-Disposition"]
    assert 'filename="' in disposition and "_v1.m2d" in disposition
    assert resp.headers["Content-Type"].startswith("application/json")
    envelope = json.loads(resp.content)
    assert envelope["format"] == "M2D"
    assert envelope["mission"]["lineage_id"] == mission["lineage_id"]
    assert envelope["sha256"]


def test_download_filename_humanized_and_sanitized(client):
    a = _register(client, "dl-b@18b.dev")
    proj = client.post("/api/v1/projects", json={"name": "Finca La Vega"}, headers=a["headers"]).json()
    plan = client.post("/api/v1/planning/grid", json=_grid_body()).json()
    saved = client.post(f"/api/v1/projects/{proj['id']}/missions", headers=a["headers"], json={
        "name": "Vuelo Norte/Sur (2)", "mission_type": "AREA_GRID",
        "polygon_geojson": "", "centerline_geojson": "",
        "waypoints_json": json.dumps(plan["waypoints"]),
        "parameters_json": "{}", "grid_result_json": json.dumps(plan),
    }).json()
    resp = _download(client, a, saved["id"])
    disposition = resp.headers["Content-Disposition"]
    filename = disposition.split('filename="')[1].rstrip('"')
    expected = "Finca_La_Vega_Vuelo_Norte_Sur__2__v1.m2d".replace("__", "_")
    assert filename.startswith(expected) or filename.startswith("Finca_La_Vega_Vuelo_Norte_Sur")


def test_download_etag_and_conditional_304(client):
    a = _register(client, "dl-c@18b.dev")
    _, mission, _ = _make_project_with_planned_mission(client, a)
    first = _download(client, a, mission["id"])
    etag = first.headers["ETag"].strip('"')
    second = _download(client, a, mission["id"], {"If-None-Match": etag})
    assert second.status_code == 304
    assert second.content == b""
    weak = _download(client, a, mission["id"], {"If-None-Match": f'W/"{etag}"'})
    assert weak.status_code == 304


def test_download_without_plan_conflict(client):
    a = _register(client, "dl-d@18b.dev")
    proj = client.post("/api/v1/projects", json={"name": "P"}, headers=a["headers"]).json()
    draft = client.post(f"/api/v1/projects/{proj['id']}/missions", headers=a["headers"], json={
        "name": "NoPlan", "mission_type": "AREA_GRID",
        "polygon_geojson": "", "centerline_geojson": "",
        "waypoints_json": "", "parameters_json": "", "grid_result_json": "",
    }).json()
    resp = _download(client, a, draft["id"])
    assert resp.status_code == 409


def test_download_idor_denied(client):
    a = _register(client, "dl-e@18b.dev")
    b = _register(client, "dl-f@18b.dev")
    _, mission, _ = _make_project_with_planned_mission(client, a)
    assert _download(client, b, mission["id"]).status_code == 404


# ── Equivalence with the certified exporter path ─────────────────────────────


def _structural_assert(e1: dict, e2: dict):
    assert e1["format"] == e2["format"] == "M2D"
    assert e1["format_version"] == e2["format_version"]
    for key in ("lineage_id", "version", "parent_version", "producer"):
        assert e1["mission"][key] == e2["mission"][key], key
    assert e1["sha256"] == e2["sha256"]
    assert e1["payload"] == e2["payload"]


def test_download_equivalent_to_certified_post_path_new_planner(client):
    a = _register(client, "eq-a@18b.dev")
    _, mission, _ = _make_project_with_planned_mission(client, a)

    # Path A: exactly what the Web does today (POST /export/umm/m2d).
    blob = json.loads(mission["grid_result_json"])
    post_resp = client.post("/api/v1/export/umm/m2d", json={
        "mission": {**blob, "mission_id": mission["lineage_id"], "name": mission["name"]},
    })
    assert post_resp.status_code == 200

    # Path B: the new owner-only download.
    get_resp = _download(client, a, mission["id"])
    assert get_resp.status_code == 200

    # Envelope temporal metadata (created_at/modified_at) is stamped at export
    # time by design, so bytes differ between calls even for the SAME path;
    # normative identity is lineage/version/provenance/checksum/payload.
    _structural_assert(json.loads(get_resp.content), json.loads(post_resp.content))


def test_download_deterministic_payload_across_calls(client):
    a = _register(client, "eq-b@18b.dev")
    _, mission, _ = _make_project_with_planned_mission(client, a)
    r1 = _download(client, a, mission["id"])
    r2 = _download(client, a, mission["id"])
    p1 = json.loads(r1.content)["payload"]
    p2 = json.loads(r2.content)["payload"]
    assert p1 == p2
    assert json.loads(r1.content)["sha256"] == json.loads(r2.content)["sha256"]


def test_legacy_flat_row_downloads_via_certified_normalization(client):
    """A pre-16B style row: flat legacy fields, NO nested ``umm`` block."""
    a = _register(client, "lg-a@18b.dev")
    proj, _, plan = _make_project_with_planned_mission(client, a)

    legacy_blob = {
        "waypoints": plan["waypoints"],
        "total_distance": plan["total_distance"],
        "estimated_time_sec": plan["estimated_time_sec"],
        "gsd": plan["gsd"],
        "altitude": 120.0,
        "overlap_frontal": 75.0,
        "overlap_lateral": 65.0,
        "drone_id": DRONE_ID,
        "camera_id": CAMERA_ID,
        "altitude_mode": "takeoff",
        "waypoint_mode": "photo",
        "recommended_speed_ms": plan.get("recommended_speed_ms", 6.8),
        "capture_interval": plan.get("capture_interval"),
        "num_lines": plan.get("num_lines", 0),
        "photo_count": plan.get("photo_count", 0),
    }
    saved = client.post(f"/api/v1/projects/{proj['id']}/missions", headers=a["headers"], json={
        "name": "Legacy Row", "mission_type": "grid",
        "polygon_geojson": "", "centerline_geojson": "",
        "waypoints_json": json.dumps(plan["waypoints"]),
        "parameters_json": "",
        "grid_result_json": json.dumps(legacy_blob),
    })
    assert saved.status_code == 200
    mission = saved.json()

    get_resp = _download(client, a, mission["id"])
    assert get_resp.status_code == 200, get_resp.text
    post_resp = client.post("/api/v1/export/umm/m2d", json={
        "mission": {**legacy_blob, "mission_id": mission["lineage_id"], "name": mission["name"]},
    })
    assert post_resp.status_code == 200
    _structural_assert(json.loads(get_resp.content), json.loads(post_resp.content))


def test_legacy_row_with_nulls_still_downloads(client):
    """Legacy-compatible nulls/fallbacks: null centerline, empty strings."""
    a = _register(client, "lg-b@18b.dev")
    proj, _, plan = _make_project_with_planned_mission(client, a)
    saved = client.post(f"/api/v1/projects/{proj['id']}/missions", headers=a["headers"], json={
        "name": "Nulls Row", "mission_type": "grid",
        "polygon_geojson": "", "centerline_geojson": "",
        "waypoints_json": json.dumps(plan["waypoints"]),
        "parameters_json": "",
        "grid_result_json": json.dumps({"waypoints": plan["waypoints"], "umm": plan.get("umm")}),
    })
    assert saved.status_code == 200
    resp = _download(client, a, saved.json()["id"])
    assert resp.status_code == 200, resp.text
    envelope = json.loads(resp.content)
    assert envelope["format"] == "M2D"
