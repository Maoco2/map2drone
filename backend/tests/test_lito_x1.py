import pytest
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
        corridor = api.calculate_corridor(CorridorRequest(
            **args, centerline=dict(type="LineString", coordinates=ring[:2]), width_left=80, width_right=80,
        ), db)
        for plan in (grid, corridor):
            assert plan.gsd == pytest.approx(2.8429, abs=0.0001)
            assert plan.line_spacing == pytest.approx(34.39, abs=0.01)
            assert plan.recommended_speed_ms == 6.44
            assert plan.capture_interval.recommended_interval_s == 2
            assert plan.capture_interval.effective_front_overlap >= 85
            assert plan.umm["camera_profile"]["name"] == camera.name
            assert all(w["speed_mps"] == 6.44 for w in plan.umm["waypoints"])
