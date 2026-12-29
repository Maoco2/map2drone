from unittest.mock import patch

from fastapi.testclient import TestClient
from pyproj import CRS, Transformer
from shapely.geometry import LineString

from app.core.database import Base, engine
from app.main import app
from app.modules.corridor.engine import _vertex_waypoints

client = TestClient(app)

CENTERLINE = {
    "type": "LineString",
    "coordinates": [
        [-3.60, 37.18],
        [-3.585, 37.1803],
        [-3.57, 37.1802],
        [-3.555, 37.1797],
        [-3.54, 37.179],
    ],
}


class FakeProvider:
    def get_elevations(self, points):
        return [100.0 + (i % 7) * 3.0 for i in range(len(points))]


class ZeroProvider:
    def get_elevations(self, points):
        return [0.0] * len(points)


def _req(**kw):
    base = {
        "centerline": CENTERLINE,
        "width_left": 120,
        "width_right": 80,
        "altitude": 100,
        "overlap_frontal": 75,
        "overlap_lateral": 65,
        "camera_id": "cam-1-20mp",
        "altitude_mode": "takeoff",
    }
    base.update(kw)
    return base


def _ensure_db():
    Base.metadata.create_all(bind=engine)
    from app.api.v1.endpoints import init_db

    init_db()


def test_api_corridor_vertex():
    _ensure_db()
    resp = client.post("/api/v1/planning/corridor", json=_req())
    assert resp.status_code == 200, resp.text
    data = resp.json()
    assert len(data["waypoints"]) >= 2
    assert data["num_lines"] >= 1
    assert data["waypoint_mode"] == "vertex"
    assert data["corridor_length_m"] > 0
    assert data["corridor_area_m2"] > 0
    assert data["gsd"] > 0
    # geometry in geographic coords
    assert data["geometry"]["polygon_geojson"]["type"] == "Polygon"
    fc = data["geometry"]["flight_lines_geojson"]
    assert fc["type"] == "FeatureCollection"
    assert len(fc["features"]) == data["num_lines"]
    assert data["geometry"]["epsg_out"] != 4326  # projected CRS used


def test_api_corridor_photo():
    _ensure_db()
    resp = client.post("/api/v1/planning/corridor", json=_req(altitude_mode="photo"))
    assert resp.status_code == 200, resp.text
    data = resp.json()
    assert data["waypoint_mode"] == "photo"
    assert data["photo_count"] == sum(1 for wp in data["waypoints"] if wp["action_type"] == 1)
    assert data["photo_count"] <= len(data["waypoints"])
    # flight-line vertices (corridor outline) must exist as navigation waypoints
    assert any(wp["action_type"] == -1 for wp in data["waypoints"])
    for wp in data["waypoints"]:
        assert wp["action_type"] in (1, -1)


def test_api_corridor_photo_points():
    _ensure_db()
    resp = client.post("/api/v1/planning/corridor", json=_req(altitude_mode="photo"))
    assert resp.status_code == 200, resp.text
    data = resp.json()
    pp = data["photo_points"]
    assert len(pp) == len(data["waypoints"])
    assert sum(1 for p in pp if p["capture"]) == data["photo_count"]
    for p in pp:
        assert "index" in p and "latitude" in p and "longitude" in p
        assert "altitude_m" in p and "distance_along_line_m" in p
        assert "speed_ms" in p and "heading_deg" in p and "capture" in p
        assert p["distance_along_line_m"] >= 0


def test_api_corridor_photo_includes_flight_line_vertices():
    _ensure_db()
    resp = client.post("/api/v1/planning/corridor", json=_req(altitude_mode="photo"))
    assert resp.status_code == 200, resp.text
    data = resp.json()
    line_coords = data["geometry"]["flight_lines_geojson"]["features"][0]["geometry"]["coordinates"]
    first = line_coords[0]
    last = line_coords[-1]
    wps = data["waypoints"]
    tol = 0.0005
    assert any(abs(wp["longitude"] - first[0]) < tol and abs(wp["latitude"] - first[1]) < tol for wp in wps)
    assert any(abs(wp["longitude"] - last[0]) < tol and abs(wp["latitude"] - last[1]) < tol for wp in wps)


def test_api_corridor_terrain():
    _ensure_db()
    with patch("app.modules.corridor.engine.create_provider", return_value=FakeProvider()):
        resp = client.post("/api/v1/planning/corridor", json=_req(altitude_mode="ground"))
    assert resp.status_code == 200, resp.text
    data = resp.json()
    assert data["waypoint_mode"] == "terrain"
    for wp in data["waypoints"]:
        assert wp["agl"] == 100
        assert wp["elevation_msnm"] > 0


def test_api_corridor_terrain_dem_unavailable_falls_back_with_warning():
    _ensure_db()
    with patch("app.modules.corridor.engine.create_provider", return_value=ZeroProvider()):
        resp = client.post("/api/v1/planning/corridor", json=_req(altitude_mode="ground"))
    assert resp.status_code == 200, resp.text
    data = resp.json()
    assert data["waypoint_mode"] == "terrain"
    assert len(data["waypoints"]) >= 2
    assert any("Elevation data unavailable" in w for w in data["warnings"])


def test_api_corridor_closed_ring_matches_open_centerline():
    _ensure_db()
    open_cl = {"type": "LineString", "coordinates": CENTERLINE["coordinates"]}
    closed_cl = {
        "type": "LineString",
        "coordinates": CENTERLINE["coordinates"] + [CENTERLINE["coordinates"][0]],
    }
    r1 = client.post("/api/v1/planning/corridor", json=_req(centerline=open_cl, altitude_mode="photo"))
    r2 = client.post("/api/v1/planning/corridor", json=_req(centerline=closed_cl, altitude_mode="photo"))
    assert r1.status_code == 200 and r2.status_code == 200
    d1, d2 = r1.json(), r2.json()
    assert len(d2["waypoints"]) == len(d1["waypoints"])
    assert d2["corridor_length_m"] == d1["corridor_length_m"]
    assert d2["num_lines"] == d1["num_lines"]


def test_corridor_linear_joins_no_rounded_arcs():
    """Corridor offsets must use linear (mitre) joins so flight lines keep
    their sharp corner vertices instead of rounded arc interpolations."""
    _ensure_db()
    cl = {
        "type": "LineString",
        "coordinates": [[-3.6000, 37.1800], [-3.5800, 37.1800], [-3.5800, 37.1700]],
    }
    resp = client.post(
        "/api/v1/planning/corridor",
        json=_req(centerline=cl, width_left=30, width_right=30),
    )
    assert resp.status_code == 200, resp.text
    d = resp.json()
    lines = d["geometry"]["flight_lines_geojson"]["features"]
    assert len(lines) >= 2
    for f in lines:
        assert len(f["geometry"]["coordinates"]) == 3  # start + corner + end, no arc points


def test_boustrophedon_return_line_reversed():
    """The return (odd) flight line must be flown from its far end back to its
    near end, so the drone turns at the corridor end instead of flying back
    over the first line."""
    _ensure_db()
    cl = {"type": "LineString", "coordinates": [[-3.6000, 37.1800], [-3.5600, 37.1800]]}
    base = {
        "centerline": cl,
        "width_left": 40,
        "width_right": 40,
        "altitude": 100,
        "overlap_frontal": 75,
        "overlap_lateral": 65,
        "camera_id": "cam-1-20mp",
    }
    for am in ("photo", "ground"):
        resp = client.post("/api/v1/planning/corridor", json={**base, "altitude_mode": am})
        assert resp.status_code == 200, resp.text
        d = resp.json()
        lines = d["geometry"]["flight_lines_geojson"]["features"]
        assert len(lines) >= 2
        l0end = lines[0]["geometry"]["coordinates"][-1]
        l1far = lines[1]["geometry"]["coordinates"][-1]
        wps = d["waypoints"]

        def near(p, q, tol=1e-4):
            return abs(p["longitude"] - q[0]) < tol and abs(p["latitude"] - q[1]) < tol

        idx = next(i for i, w in enumerate(wps) if near(w, l0end))
        assert near(wps[idx + 1], l1far), (
            f"{d['waypoint_mode']}: return line must start at its far end "
            f"(boustrophedon), got {wps[idx + 1]['longitude']},{wps[idx + 1]['latitude']}"
        )


def test_vertex_waypoints_kept_at_minimal_direction_change():
    """A waypoint must exist at every real vertex, even a tiny angle change."""
    fwd = Transformer.from_crs(CRS.from_epsg(4326), CRS.from_epsg(32630), always_xy=True)
    inv = Transformer.from_crs(CRS.from_epsg(32630), CRS.from_epsg(4326), always_xy=True)
    a = fwd.transform(-3.6000, 37.18000)
    b = fwd.transform(-3.5800, 37.18001)  # ~1 m lateral: minimal direction change
    c = fwd.transform(-3.5600, 37.18000)
    seg = LineString([a, b, c])
    wps = _vertex_waypoints([seg], 100.0, inv)
    lon, lat = inv.transform(b[0], b[1])
    assert any(abs(w.longitude - lon) < 1e-9 and abs(w.latitude - lat) < 1e-9 for w in wps)
    assert len(wps) == 3  # entry + vertex + exit, none simplified away


def test_vertex_waypoints_drop_only_collinear_points():
    """Truly collinear interior points (no direction change) are still dropped."""
    inv = Transformer.from_crs(CRS.from_epsg(32630), CRS.from_epsg(4326), always_xy=True)
    seg = LineString([(500000, 4100000), (501000, 4100000), (502000, 4100000)])
    wps = _vertex_waypoints([seg], 100.0, inv)
    assert len(wps) == 2


def test_api_corridor_short_centerline():
    _ensure_db()
    req = _req()
    req["centerline"] = {"type": "LineString", "coordinates": [[-3.6, 37.18]]}
    resp = client.post("/api/v1/planning/corridor", json=req)
    assert resp.status_code == 400


def test_api_corridor_no_camera():
    _ensure_db()
    req = _req(camera_id="ghost-cam")
    resp = client.post("/api/v1/planning/corridor", json=req)
    assert resp.status_code == 400


def test_api_corridor_does_not_create_mission():
    _ensure_db()
    reg = client.post(
        "/api/v1/auth/register",
        json={
            "full_name": "Corr Test",
            "email": "corr@test.dev",
            "password": "secret123",
            "country": "",
            "city": "",
            "phone": "",
            "gender": "",
            "profession": "",
        },
    )
    if reg.status_code != 200:
        login = client.post("/api/v1/auth/login", json={"email": "corr@test.dev", "password": "secret123"})
        assert login.status_code == 200
        token = login.json()["access_token"]
    else:
        token = reg.json()["access_token"]

    headers = {"Authorization": f"Bearer {token}"}
    proj = client.post("/api/v1/projects", json={"name": "Corr Project"}, headers=headers)
    assert proj.status_code == 200
    pid = proj.json()["id"]

    # Fase 15B — Generate must NOT auto-create a Mission.
    resp = client.post("/api/v1/planning/corridor", json=_req(project_id=pid), headers=headers)
    assert resp.status_code == 200, resp.text
    assert resp.json()["mission_id"] is None

    missions = client.get(f"/api/v1/projects/{pid}/missions", headers=headers)
    assert missions.status_code == 200
    assert missions.json() == []


def test_interior_start_preserves_bends_and_full_coverage():
    from shapely.geometry import Point

    from app.modules.corridor.engine import _start_near_home

    for count in range(1, 7):
        lines = [LineString([(0, j*25), (100, j*25), (200, j*25+20)]) for j in range(count)]
        for lane in range(count):
            for origin in (Point(45, lane*25), Point(150, lane*25+10)):
                segments, repeated, interior = _start_near_home(lines, origin)
                assert interior and origin.distance(Point(segments[0].coords[0])) < 1e-6
                assert abs(sum(x.length for x in segments)-sum(x.length for x in lines)-repeated) < 1e-6
                for j, (a, b) in enumerate(zip(segments, segments[1:])):
                    side = 0 if j % 2 else -1
                    assert a.coords[side][0] == b.coords[side][0]
                if count % 2 == 0:
                    assert repeated == 0 and origin.distance(Point(segments[-1].coords[-1])) < 1e-6


def test_lito_middle_home():
    _ensure_db()
    body = _req(centerline={"type":"LineString","coordinates":[[-76.52,3.48],[-76.50,3.48]]},
                drone_id="dji-lito-x1", camera_id=None, width_left=29, width_right=20, overlap_lateral=75,
                altitude_mode="ground", home_latitude=3.48, home_longitude=-76.51,
                capture_mode="TIME", turn_radius={"mode":"AUTO","turn_clearance_m":4,"line_spacing_m":35.8},
                exterior_turns=True)
    class Terrain:
        def get_elevations(self, points):
            return [105 + (lon+76.51)*400 for lat,lon in points[:-1]] + [102]
    with patch("app.modules.corridor.engine.create_provider", return_value=Terrain()):
        resp = client.post("/api/v1/planning/corridor", json=body)
    assert resp.status_code == 200, resp.text
    data = resp.json()
    info = data["corridor_info"]
    assert data["line_spacing"] == 24.5 and data["num_lines"] == 2
    assert info["interior_start"] and info["access_m"] < 10 and info["error"] <= 1
    assert info["transitions"] == 2 and info["repeated_m"] == 0
    assert abs(data["waypoints"][0]["altitude"] - 103) < .1
    assert data["waypoints"][0]["latitude"] == data["waypoints"][-1]["latitude"]
    assert data["recommended_speed_ms"] <= 5
    assert data["umm"]["parameters"]["corridor_info"] == info
    # Re-export a stored pre-upgrade plan without recalculating it.
    import json

    from app.api.v1.endpoints import _export_universal

    del data["umm"]["parameters"]["corridor_info"]
    data["name"] = "Test corridor"
    data["mission_id"] = "72c6b90c-e4e8-4b3f-9f95-31094e1f9de9"
    payload = json.loads(_export_universal("m2d", data, None).data)["payload"]
    assert payload["parameters"]["corridor_info"]["home_elevation_m"] == 102
    assert len(payload["waypoints"]) == len(data["waypoints"])


def test_single_pass_home_middle_and_both_ends():
    _ensure_db()
    body = _req(centerline={"type":"LineString","coordinates":[[-76.52,3.48],[-76.50,3.48]]},
                drone_id="dji-lito-x1", camera_id=None, width_left=10, width_right=10,
                home_latitude=3.48, home_longitude=-76.512, capture_mode="TIME", turn_radius={"mode":"AUTO"})
    resp = client.post("/api/v1/planning/corridor", json=body)
    assert resp.status_code == 200, resp.text
    data = resp.json()
    points = data["waypoints"]
    assert abs(points[0]["longitude"]+76.512) < 1e-6
    assert abs(points[1]["longitude"]+76.52) < 1e-6
    assert abs(points[-1]["longitude"]+76.50) < 1e-6
    assert 880 < data["corridor_info"]["repeated_m"] < 900


def test_empty_dem_retries_without_moving_home():
    from unittest.mock import Mock

    from app.modules.corridor.engine import _terrain_waypoints

    provider = Mock()
    provider.get_elevations.side_effect = [[0]*4, [102, 103, 104, 100, 900, 950]]
    points, reference, heights = _terrain_waypoints(
        [LineString([(0, 0), (20, 0)])], 100, Transformer.from_crs(4326, 4326),
        provider, 10, 1, home=(0, 10),
    )
    assert heights == [102, 103, 104] and reference == 100
    assert [p.altitude for p in points] == [102, 104]


def test_b2_interior_controls_preserve_ground_and_overlap():
    import math

    from app.modules.corridor.engine import _corner_anchors

    _ensure_db()
    body = _req(centerline={"type": "LineString", "coordinates": [
        [-76.514, 3.485], [-76.514, 3.491], [-76.505, 3.491], [-76.505, 3.484]]},
        drone_id="dji-lito-x1", camera_id=None, width_left=25, width_right=25, overlap_lateral=75,
        altitude_mode="ground", home_latitude=3.491, home_longitude=-76.51,
        capture_mode="TIME", turn_radius={"mode": "AUTO"}, exterior_turns=True)

    class Terrain:
        def get_elevations(self, points):
            return [950 + 3*math.sin(lat*2200) + 2*math.cos(lon*1200) for lat, lon in points]

    def calculate():
        with patch("app.modules.corridor.engine.create_provider", return_value=Terrain()):
            response = client.post("/api/v1/planning/corridor", json=body)
            assert response.status_code == 200, response.text
            return response.json()

    with patch("app.modules.corridor.engine._corner_anchors", side_effect=lambda **kw: (set(kw["keep"]), set(), 0)):
        original = calculate()
    updated = calculate()
    info = updated["corridor_info"]
    assert info["interior_corners"] == 4
    assert info["controls_added"] + info["controls_reused"] == 8
    assert info["error"] <= 1
    assert info["controls_added"] > 0
    for key in ("line_spacing", "photo_spacing", "photo_count", "recommended_speed_ms", "capture_interval"):
        assert original[key] == updated[key]
    points = iter(updated["waypoints"])
    for point in original["waypoints"]:
        assert any(all(p[k] == point[k] for k in ("latitude", "longitude", "altitude")) for p in points)
    for wp in updated["waypoints"]:
        assert abs(wp["altitude"] - 100 - wp["elevation_msnm"] + info["home_elevation_m"]) < 1e-6
    assert updated["umm"]["parameters"]["corridor_info"] == info

    # A Ground break on both sides needs no extra waypoint.
    samples = [(0, 0, h) for h in (0, 0, 0, 90, 90, 90, 90)]
    keep = [0, 2, 3, 4, 6]
    pinned, guards, count = _corner_anchors(samples, [(3, 3)], [10, 10], keep, 5, 7)
    assert pinned == set(keep) and guards == {2, 4} and count == 1
    assert not _corner_anchors([(0, 0, 0)]*7, [(3, 3)], [10, 10], keep, 5, 7)[1]
