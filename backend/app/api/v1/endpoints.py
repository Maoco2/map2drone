import hashlib
import json
import re
import uuid
from typing import Optional

from fastapi import APIRouter, Depends, File, Form, Header, HTTPException, UploadFile
from fastapi.responses import Response
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy.orm import Session

from app.core.auth import (
    REFRESH_TOKEN_TYPE,
    create_access_token,
    create_refresh_token,
    decode_token,
    get_current_user_id,
    hash_password,
    verify_password,
)
from app.core.database import Base, SessionLocal, engine, get_db
from app.core.migrations import ensure_migrations
from app.core.mission_types import normalize_mission_type
from app.core.seed_data import CAMERAS, DRONES, LITO_CAMERA, LITO_DRONE
from app.models.schemas import Camera, Drone, Mission, Project, User
from app.modules.corridor import compute_corridor
from app.modules.corridor.parsers import load_centerline
from app.modules.export.adapters import from_universal_mission
from app.modules.export.m2d import M2D_UMM_PAYLOAD_KEY
from app.modules.export.readiness import check_mission_readiness
from app.modules.mission import UniversalMissionValidator, parse_mission_blob
from app.modules.mission.builder import build_universal_mission
from app.modules.planning.engine import compute_grid, compute_gsd
from app.modules.planning.turn_radius.integration import compute_turn_radius_plan
from app.schemas.schemas import (
    CameraResponse,
    CorridorImportResponse,
    CorridorParseResponse,
    CorridorRequest,
    CorridorResponse,
    DroneResponse,
    ExportCheckUmmRequest,
    ExportCheckUmmResponse,
    ExportUmmRequest,
    GridRequest,
    GridResponse,
    GSDRequest,
    GSDResponse,
    LoginRequest,
    MissionCatalogItem,
    MissionCatalogResponse,
    MissionCreate,
    MissionResponse,
    MissionUpdate,
    MissionValidateRequest,
    MissionValidateResponse,
    ProjectCreate,
    ProjectResponse,
    RegisterRequest,
    TokenResponse,
    TurnRadiusRequest,
    TurnRadiusResponse,
    UserResponse,
)

router = APIRouter(prefix="/api/v1")


def init_db():
    Base.metadata.create_all(bind=engine)
    ensure_migrations(engine)
    with SessionLocal.begin() as db:
        if db.query(Camera).first() is None:
            db.add_all(CAMERAS)
            db.flush()
            db.add_all(DRONES)
        else:
            # Existing catalogs may contain local edits. Never overwrite them.
            if engine.dialect.name == "postgresql":
                from sqlalchemy.dialects.postgresql import insert
            else:
                from sqlalchemy.dialects.sqlite import insert
            for table, values in ((Camera, LITO_CAMERA), (Drone, LITO_DRONE)):
                db.execute(insert(table).values(**values).on_conflict_do_nothing(index_elements=["id"]))


# ── Auth ────────────────────────────────────────────────────────────────────


@router.post("/auth/register", response_model=TokenResponse)
def register(req: RegisterRequest, db: Session = Depends(get_db)):
    if db.query(User).filter(User.email == req.email).first():
        raise HTTPException(400, "Email already registered")
    user = User(
        full_name=req.full_name,
        email=req.email,
        hashed_password=hash_password(req.password),
        country=req.country,
        city=req.city,
        phone=req.phone,
        gender=req.gender,
        profession=req.profession,
    )
    db.add(user)
    db.commit()
    db.refresh(user)
    token = create_access_token({"sub": user.id})
    refresh = create_refresh_token({"sub": user.id})
    return TokenResponse(access_token=token, refresh_token=refresh, user=UserResponse.model_validate(user))


@router.post("/auth/login", response_model=TokenResponse)
def login(req: LoginRequest, db: Session = Depends(get_db)):
    user = db.query(User).filter(User.email == req.email).first()
    if not user or not verify_password(req.password, user.hashed_password):
        raise HTTPException(401, "Invalid email or password")
    token = create_access_token({"sub": user.id})
    refresh = create_refresh_token({"sub": user.id})
    return TokenResponse(access_token=token, refresh_token=refresh, user=UserResponse.model_validate(user))


@router.post("/auth/refresh", response_model=TokenResponse)
def refresh_session(
    credentials: HTTPAuthorizationCredentials = Depends(HTTPBearer()),
    db: Session = Depends(get_db),
):
    """Fase 18B — trade a 7-day typed refresh token for a fresh session.

    Stateless by design (fits the existing HS256 JWT architecture, no new
    persistence): the refresh token is distinguishable by its ``type`` claim,
    cannot authorize normal endpoints, and is rotated on every use. Revocation
    therefore has a bounded 7-day window — an accepted tradeoff documented in
    phase-18b; server-side revocation would require a token store.
    """
    from jose import JWTError

    try:
        payload = decode_token(credentials.credentials, expected_type=REFRESH_TOKEN_TYPE)
    except JWTError:
        raise HTTPException(401, "Invalid refresh token")
    user = db.query(User).filter(User.id == payload["sub"]).first()
    if not user:
        raise HTTPException(401, "Invalid refresh token")
    return TokenResponse(
        access_token=create_access_token({"sub": user.id}),
        refresh_token=create_refresh_token({"sub": user.id}),
        user=UserResponse.model_validate(user),
    )


@router.get("/auth/me", response_model=UserResponse)
def get_me(user_id: str = Depends(get_current_user_id), db: Session = Depends(get_db)):
    user = db.query(User).filter(User.id == user_id).first()
    if not user:
        raise HTTPException(404, "User not found")
    return user


# ── Projects ────────────────────────────────────────────────────────────────


@router.post("/projects", response_model=ProjectResponse)
def create_project(req: ProjectCreate, user_id: str = Depends(get_current_user_id), db: Session = Depends(get_db)):
    proj = Project(**req.model_dump(), user_id=user_id)
    db.add(proj)
    db.commit()
    db.refresh(proj)
    return proj


@router.get("/projects", response_model=list[ProjectResponse])
def list_projects(user_id: str = Depends(get_current_user_id), db: Session = Depends(get_db)):
    return db.query(Project).filter(Project.user_id == user_id).order_by(Project.created_at.desc()).all()


@router.get("/projects/{project_id}", response_model=ProjectResponse)
def get_project(project_id: str, user_id: str = Depends(get_current_user_id), db: Session = Depends(get_db)):
    proj = db.query(Project).filter(Project.id == project_id, Project.user_id == user_id).first()
    if not proj:
        raise HTTPException(404, "Project not found")
    return proj


@router.put("/projects/{project_id}", response_model=ProjectResponse)
def update_project(
    project_id: str,
    req: ProjectCreate,
    user_id: str = Depends(get_current_user_id),
    db: Session = Depends(get_db),
):
    proj = db.query(Project).filter(Project.id == project_id, Project.user_id == user_id).first()
    if not proj:
        raise HTTPException(404, "Project not found")
    for key, val in req.model_dump().items():
        setattr(proj, key, val)
    db.commit()
    db.refresh(proj)
    return proj


@router.delete("/projects/{project_id}")
def delete_project(project_id: str, user_id: str = Depends(get_current_user_id), db: Session = Depends(get_db)):
    proj = db.query(Project).filter(Project.id == project_id, Project.user_id == user_id).first()
    if not proj:
        raise HTTPException(404, "Project not found")
    db.query(Mission).filter(Mission.project_id == project_id).delete()
    db.delete(proj)
    db.commit()
    return {"ok": True}


# ── Missions ────────────────────────────────────────────────────────────────


@router.post("/projects/{project_id}/missions", response_model=MissionResponse)
def create_mission(
    project_id: str,
    req: MissionCreate,
    user_id: str = Depends(get_current_user_id),
    db: Session = Depends(get_db),
):
    proj = db.query(Project).filter(Project.id == project_id, Project.user_id == user_id).first()
    if not proj:
        raise HTTPException(404, "Project not found")
    count = db.query(Mission).filter(Mission.project_id == project_id).count()
    if count >= 30:
        raise HTTPException(400, "Maximum 30 missions per project")
    # Fase 15B — a new mission gets a stable lineage identity and version 1.
    mission = Mission(
        project_id=project_id,
        name=req.name,
        mission_type=normalize_mission_type(req.mission_type),
        polygon_geojson=req.polygon_geojson,
        centerline_geojson=req.centerline_geojson or None,
        waypoints_json=req.waypoints_json,
        parameters_json=req.parameters_json,
        grid_result_json=req.grid_result_json,
        lineage_id=str(uuid.uuid4()),
        mission_version=1,
        parent_version=None,
    )
    db.add(mission)
    db.commit()
    db.refresh(mission)
    return mission


@router.get("/projects/{project_id}/missions", response_model=list[MissionResponse])
def list_missions(project_id: str, user_id: str = Depends(get_current_user_id), db: Session = Depends(get_db)):
    proj = db.query(Project).filter(Project.id == project_id, Project.user_id == user_id).first()
    if not proj:
        raise HTTPException(404, "Project not found")
    return db.query(Mission).filter(Mission.project_id == project_id).order_by(Mission.created_at.desc()).all()


def _owned_mission(db: Session, mission_id: str, user_id: str) -> Mission:
    """Fase 18B (G3 fix) — a mission is addressable only by its owner.

    Ownership path: ``Mission.project_id → Project.user_id``. Both a missing
    mission and a mission owned by someone else return 404 with the same
    message, so knowledge of a UUID reveals nothing about existence.
    """
    row = (
        db.query(Mission)
        .join(Project, Mission.project_id == Project.id)
        .filter(Mission.id == mission_id, Project.user_id == user_id)
        .first()
    )
    if not row:
        raise HTTPException(404, "Mission not found")
    return row


@router.get("/missions/{mission_id}", response_model=MissionResponse)
def get_mission(
    mission_id: str,
    user_id: str = Depends(get_current_user_id),
    db: Session = Depends(get_db),
):
    return _owned_mission(db, mission_id, user_id)


@router.put("/missions/{mission_id}", response_model=MissionResponse)
def update_mission(
    mission_id: str,
    req: MissionUpdate,
    user_id: str = Depends(get_current_user_id),
    db: Session = Depends(get_db),
):
    mission = _owned_mission(db, mission_id, user_id)
    for key, val in req.model_dump(exclude_unset=True).items():
        if val is not None:
            setattr(mission, key, val)
    db.commit()
    db.refresh(mission)
    return mission


@router.delete("/missions/{mission_id}")
def delete_mission(
    mission_id: str,
    user_id: str = Depends(get_current_user_id),
    db: Session = Depends(get_db),
):
    mission = _owned_mission(db, mission_id, user_id)
    db.delete(mission)
    db.commit()
    return {"ok": True}


# ── Fase 18B — lightweight catalog for Map2Drone Flight ─────────────────────


def _parse_json_dict(raw):
    if not raw:
        return None
    try:
        data = json.loads(raw)
        return data if isinstance(data, dict) else None
    except (ValueError, TypeError):
        return None


def _catalog_item_for(db: Session, mission: Mission) -> MissionCatalogItem:
    """Build a catalog entry strictly from persisted strings.

    Light JSON parsing only (counts/scalars); no planning or export engine
    runs here. Anything unparsable degrades to null, never an error.
    """
    params = _parse_json_dict(mission.parameters_json) or {}
    grid = _parse_json_dict(mission.grid_result_json) or {}

    waypoint_count = None
    try:
        wps = json.loads(mission.waypoints_json) if mission.waypoints_json else None
        if isinstance(wps, list):
            waypoint_count = len(wps)
    except (ValueError, TypeError):
        pass
    if waypoint_count is None and isinstance(grid.get("waypoints"), list):
        waypoint_count = len(grid["waypoints"])

    drone_name = camera_name = None
    drone_id = params.get("drone_id")
    if drone_id:
        drone = db.query(Drone).filter(Drone.id == drone_id).first()
        if drone:
            drone_name = drone.name
            if drone.camera_id:
                camera = db.query(Camera).filter(Camera.id == drone.camera_id).first()
                camera_name = camera.name if camera else None

    def _num(value):
        try:
            value = float(value)
            return value if value > 0 else None
        except (TypeError, ValueError):
            return None

    return MissionCatalogItem(
        mission_id=mission.id,
        project_id=mission.project_id,
        name=mission.name,
        mission_type=normalize_mission_type(mission.mission_type),
        lineage_id=mission.lineage_id,
        mission_version=mission.mission_version,
        parent_version=mission.parent_version,
        created_at=mission.created_at,
        updated_at=mission.updated_at,
        has_plan=bool(grid.get("waypoints")),
        altitude_m=_num(params.get("altitude")),
        waypoint_count=waypoint_count,
        total_distance_m=_num(grid.get("total_distance")),
        estimated_time_sec=_num(grid.get("estimated_time_sec")),
        gsd_cm=_num(grid.get("gsd")),
        drone_name=drone_name,
        camera_name=camera_name,
    )


@router.get("/projects/{project_id}/missions/catalog", response_model=MissionCatalogResponse)
def mission_catalog(
    project_id: str,
    user_id: str = Depends(get_current_user_id),
    db: Session = Depends(get_db),
):
    """Metadata-only listing for the Flight remote library (no heavy JSON).

    The full-payload listing (GET .../missions) is untouched for the Web.
    """
    proj = db.query(Project).filter(Project.id == project_id, Project.user_id == user_id).first()
    if not proj:
        raise HTTPException(404, "Project not found")
    missions = (
        db.query(Mission)
        .filter(Mission.project_id == project_id)
        .order_by(Mission.created_at.desc())
        .all()
    )
    return MissionCatalogResponse(
        project_id=proj.id,
        project_name=proj.name,
        items=[_catalog_item_for(db, m) for m in missions],
    )


# ── Drones & Cameras ────────────────────────────────────────────────────────


@router.get("/drones", response_model=list[DroneResponse])
def list_drones(db: Session = Depends(get_db)):
    return db.query(Drone).all()


@router.get("/cameras", response_model=list[CameraResponse])
def list_cameras(db: Session = Depends(get_db)):
    return db.query(Camera).all()


# ── Planning ────────────────────────────────────────────────────────────────


@router.post("/planning/gsd", response_model=GSDResponse)
def calculate_gsd(req: GSDRequest, db: Session = Depends(get_db)):
    try:
        return compute_gsd(req, db)
    except ValueError as e:
        raise HTTPException(400, str(e))


def _resolve_camera_id(req: GridRequest | GSDRequest, db: Session) -> str:
    if req.camera_id:
        return req.camera_id
    if hasattr(req, "drone_id") and req.drone_id:
        drone = db.query(Drone).filter(Drone.id == req.drone_id).first()
        if drone and drone.camera_id:
            return drone.camera_id
    raise ValueError("No camera_id provided and could not resolve from drone_id")


def _attach_turn_radius(result, req: GridRequest | CorridorRequest) -> None:
    """Compute the turn-radius plan for a grid/corridor result and attach it.

    The engines already compute the plan (and feed it into the mission
    metrics) when ``req.turn_radius`` is configured; this is a backward
    compatibility guard for callers that bypass the engines.
    """
    if not getattr(req, "turn_radius", None):
        return
    if getattr(result, "turn_radius_result", None) is not None:
        return
    mission_type = "LINEAR_CORRIDOR" if isinstance(req, CorridorRequest) else "AREA_GRID"
    flight_lines_geojson = None
    if mission_type == "LINEAR_CORRIDOR" and getattr(result, "geometry", None):
        flight_lines_geojson = result.geometry.flight_lines_geojson
    plan, warnings = compute_turn_radius_plan(
        result.waypoints,
        req.turn_radius,
        mission_type=mission_type,
        line_spacing=float(getattr(result, "line_spacing", 0) or 0),
        recommended_speed=float(getattr(result, "recommended_speed_ms", 0) or 6.8),
        flight_lines_geojson=flight_lines_geojson,
    )
    if plan is not None:
        result.turn_radius_result = plan.model_dump(mode="json")
        result.turn_radius_warnings = warnings


def _build_normative_umm(mission_type: str, req, result, db: Session) -> dict:
    """Fase 16B — the single normative UMM construction for Web.

    Planning engines keep producing their internal structures; when a plan is
    about to leave the backend this adapter copies engine values ONCE into the
    typed Universal Mission via ``build_universal_mission`` (no physics is
    recomputed). The frontend persists this block verbatim inside
    ``grid_result_json`` so Save/Reopen/Export all share one source of truth.
    """
    camera = db.get(Camera, req.camera_id) if getattr(req, "camera_id", None) else None
    drone = db.get(Drone, req.drone_id) if getattr(req, "drone_id", None) else None
    mission = build_universal_mission(mission_type, req, result, camera=camera, drone=drone)
    return mission.model_dump(mode="json")


@router.post("/planning/grid", response_model=GridResponse)
def calculate_grid(req: GridRequest, db: Session = Depends(get_db)):
    try:
        req.camera_id = _resolve_camera_id(req, db)
        result = compute_grid(req, db)
        _attach_turn_radius(result, req)
        result.umm = _build_normative_umm("grid", req, result, db)
        return result
    except ValueError as e:
        raise HTTPException(400, str(e))
    except Exception as e:
        raise HTTPException(500, f"Grid computation failed: {str(e)}")


@router.post("/planning/corridor", response_model=CorridorResponse)
def calculate_corridor(req: CorridorRequest, db: Session = Depends(get_db)):
    try:
        req.camera_id = _resolve_camera_id(req, db)
        result = compute_corridor(req, db)
        _attach_turn_radius(result, req)
        result.umm = _build_normative_umm("linear_corridor", req, result, db)
        return result
    except ValueError as e:
        raise HTTPException(400, str(e))
    except Exception as e:
        raise HTTPException(500, f"Corridor computation failed: {str(e)}")


@router.post("/planning/turn-radius", response_model=TurnRadiusResponse)
def calculate_turn_radius(req: TurnRadiusRequest):
    """Recompute the turn-radius plan for an existing flight plan."""
    try:
        plan, warnings = compute_turn_radius_plan(
            req.waypoints,
            req.turn_radius,
            mission_type=req.mission_type or "AREA_GRID",
            line_spacing=req.line_spacing,
            recommended_speed=req.recommended_speed_ms or 6.8,
            flight_lines_geojson=req.flight_lines_geojson,
        )
        return TurnRadiusResponse(
            turn_radius_result=plan.model_dump(mode="json") if plan is not None else None,
            turn_radius_warnings=warnings,
        )
    except ValueError as e:
        raise HTTPException(400, str(e))
    except Exception as e:
        raise HTTPException(500, f"Turn radius computation failed: {str(e)}")


# ── Universal Mission validation ─────────────────────────────────────────────


@router.post("/missions/validate", response_model=MissionValidateResponse)
def validate_mission(req: MissionValidateRequest):
    """Validate a mission payload (Universal Mission or legacy) without mutating it."""
    try:
        mission = parse_mission_blob(req.payload)
    except (ValueError, TypeError) as e:
        raise HTTPException(400, f"Invalid mission payload: {e}")
    result = UniversalMissionValidator().validate(mission)
    return MissionValidateResponse(
        valid=result.valid,
        status=result.status,
        errors=[e.model_dump(mode="json") for e in result.errors],
        warnings=[w.model_dump(mode="json") for w in result.warnings],
    )


@router.post("/corridor/parse", response_model=CorridorParseResponse)
async def parse_corridor_file(file: UploadFile = File(...)):
    """Parse a centerline file (KMZ/KML/GeoPackage/GeoJSON/Shapefile) without computing a flight plan."""
    data = await file.read()
    if len(data) > 50 * 1024 * 1024:
        raise HTTPException(400, "File too large (max 50 MB)")
    if not data:
        raise HTTPException(400, "Empty file")
    try:
        fmt, centerline, features_found, warnings = load_centerline(file.filename or "", data)
    except ValueError as e:
        raise HTTPException(400, str(e))
    return CorridorParseResponse(
        centerline={"type": "LineString", "coordinates": centerline},
        import_format=fmt,
        import_source=file.filename or "",
        features_found=features_found,
        warnings=warnings,
    )


@router.post("/corridor/import", response_model=CorridorImportResponse)
async def import_corridor(
    file: UploadFile = File(...),
    width_left: float = Form(100),
    width_right: float = Form(100),
    altitude: float = Form(100),
    overlap_frontal: float = Form(75),
    overlap_lateral: float = Form(65),
    altitude_mode: str = Form("takeoff"),
    camera_id: str = Form(""),
    drone_id: str = Form(""),
    project_id: str = Form(""),
    db: Session = Depends(get_db),
):
    data = await file.read()
    if len(data) > 50 * 1024 * 1024:
        raise HTTPException(400, "File too large (max 50 MB)")
    if not data:
        raise HTTPException(400, "Empty file")

    try:
        fmt, centerline, features_found, warnings = load_centerline(file.filename or "", data)
    except ValueError as e:
        raise HTTPException(400, str(e))

    req = CorridorRequest(
        centerline={"type": "LineString", "coordinates": centerline},
        width_left=width_left,
        width_right=width_right,
        altitude=altitude,
        overlap_frontal=overlap_frontal,
        overlap_lateral=overlap_lateral,
        camera_id=camera_id or None,
        drone_id=drone_id or None,
        project_id=project_id or None,
        altitude_mode=altitude_mode,
    )
    try:
        req.camera_id = _resolve_camera_id(req, db)
        result = compute_corridor(req, db)
    except ValueError as e:
        raise HTTPException(400, str(e))
    except Exception as e:
        raise HTTPException(500, f"Corridor computation failed: {str(e)}")

    merged_warnings = list(result.warnings) + list(warnings)
    payload = result.model_dump()
    payload["warnings"] = merged_warnings
    return CorridorImportResponse(
        **payload,
        import_format=fmt,
        import_source=file.filename or "",
        features_found=features_found,
    )


# ── Export ──────────────────────────────────────────────────────────────────

from app.modules.export import (  # noqa: E402
    CameraInfo,
    DroneInfo,
    ExportWaypoint,
    HomePoint,
    MissionExportData,
    get_exporter,
    list_exporters,
)
from app.modules.planning.turn_radius.integration import apply_turn_radii  # noqa: E402
from app.schemas.schemas import ExportFormatCheckItem, ExportFormatItem, ExportRequest, MultiExportRequest  # noqa: E402


def _build_mission(req: ExportRequest | MultiExportRequest) -> MissionExportData:
    home = None
    if req.home_latitude is not None and req.home_longitude is not None:
        home = HomePoint(latitude=req.home_latitude, longitude=req.home_longitude)

    drone = DroneInfo(name=req.drone_name) if req.drone_name else None
    camera = CameraInfo(name=req.camera_name) if req.camera_name else None

    waypoints = [
        ExportWaypoint(
            latitude=wp.latitude,
            longitude=wp.longitude,
            altitude=wp.altitude,
            heading=wp.heading,
            speed=wp.speed,
            curve_size=wp.curve_size,
            gimbal_pitch=wp.gimbal_pitch,
            action_type=wp.action_type,
            action_param=wp.action_param,
            elevation_msnm=wp.elevation_msnm,
            agl=wp.agl,
        )
        for wp in req.waypoints
    ]

    options = dict(req.options or {})
    if options.get("turn_radius"):
        waypoints, turn_plan, turn_warnings = apply_turn_radii(
            waypoints,
            options,
            default_speed=req.speed if req.speed else 6.8,
        )
        if turn_plan is not None:
            options["turn_radius_result"] = turn_plan.model_dump(mode="json")
            if turn_warnings:
                options["turn_radius_warnings"] = turn_warnings

    return MissionExportData(
        project_name=req.project_name,
        waypoints=waypoints,
        home=home,
        drone=drone,
        camera=camera,
        speed_ms=req.speed,
        altitude=req.altitude,
        altitude_mode=req.altitude_mode,
        waypoint_mode={"takeoff": "vertex", "ground": "terrain"}.get(req.altitude_mode, "photo"),
        total_distance_m=req.total_distance,
        estimated_time_s=req.estimated_time,
        photo_count=req.photo_count,
        area_ha=req.area_ha,
        gsd_cm=req.gsd,
        sweep_deg=req.sweep_deg,
        line_spacing=req.line_spacing,
        photo_spacing=req.photo_spacing,
        overlap_frontal=req.overlap_frontal,
        overlap_lateral=req.overlap_lateral,
        battery_count=req.battery_count,
        capture_interval_s=req.capture_interval_s,
        options=options,
    )


@router.get("/export/formats", response_model=list[ExportFormatItem])
def get_export_formats():
    return list_exporters()


@router.post("/export/check", response_model=list[ExportFormatCheckItem])
def check_export_formats(req: MultiExportRequest):
    mission = _build_mission(req)
    results = []
    for fmt in req.formats:
        try:
            exporter = get_exporter(fmt)
        except ValueError:
            continue
        results.append(
            {
                "id": fmt,
                "name": exporter.name,
                "extension": exporter.extension,
                "compatibility": (
                    exporter.compatibility.model_dump(mode="json") if exporter.compatibility is not None else None
                ),
                "warnings": [w.model_dump(mode="json") for w in exporter.get_warnings(mission)],
            }
        )
    return results


@router.post("/export/multi")
def export_multi(req: MultiExportRequest):
    import io
    import zipfile
    from datetime import datetime

    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as zf:
        for fmt in req.formats:
            try:
                exporter = get_exporter(fmt)
            except ValueError:
                continue

            mission = _build_mission(req)

            result = exporter.export(mission)
            data_bytes = result.data if isinstance(result.data, bytes) else result.data.encode("utf-8")
            zf.writestr(result.filename, data_bytes)

    zip_data = buf.getvalue()
    ts = datetime.utcnow().strftime("%Y%m%d_%H%M%S")
    return Response(
        content=zip_data,
        media_type="application/zip",
        headers={"Content-Disposition": f'attachment; filename="{req.project_name}_{ts}.zip"'},
    )


# ── UMM export / readiness (Fase 10F-5/8) ────────────────────────────────────
# Registered BEFORE /export/{fmt} so the specific paths win the match.


def _export_response_for(result) -> Response:
    media_type = result.mime_type
    headers = {"Content-Disposition": f'attachment; filename="{result.filename}"'}
    if result.is_binary:
        return Response(content=result.data, media_type=media_type, headers=headers)
    data_str = result.data if isinstance(result.data, str) else result.data.decode("utf-8")
    return Response(content=data_str, media_type=media_type, headers=headers)


def _strip_nulls(node):
    """Fase 16B (H1) — the .m2d contract is null-free: optional=None becomes
    ABSENT. Applied recursively because some normative blocks (e.g. the legacy
    ``capture_interval`` passthrough) are plain dicts that ``exclude_none``
    cannot descend into."""
    if isinstance(node, dict):
        return {k: _strip_nulls(v) for k, v in node.items() if v is not None}
    if isinstance(node, list):
        return [_strip_nulls(v) for v in node]
    return node


def _validate_capture_plan(plan) -> None:
    """Fase 16C — producer-side contract gate for the capture plan.

    The .m2d consumer (Flight) never recomputes photogrammetric values, so an
    incoherent plan must never leave the backend: TIME needs a positive
    interval, DISTANCE a positive spacing, and no numeric field may be <= 0.
    Absent plans and NONE stay valid.
    """
    if plan is None:
        return

    def _positive(value, label: str) -> None:
        if value is not None and float(value) <= 0:
            raise HTTPException(400, f"invalid capture plan: {label} must be > 0")

    _positive(getattr(plan, "scientific_interval_s", None), "scientific_interval_s")
    _positive(getattr(plan, "commercial_interval_s", None), "commercial_interval_s")
    _positive(getattr(plan, "photo_spacing_m", None), "photo_spacing_m")
    mode = getattr(getattr(plan, "mode", None), "value", getattr(plan, "mode", None))
    if mode == "TIME" and not (
        getattr(plan, "scientific_interval_s", None) or getattr(plan, "commercial_interval_s", None)
    ):
        raise HTTPException(
            400,
            "invalid capture plan: TIME requires scientific_interval_s or commercial_interval_s > 0",
        )
    if mode == "DISTANCE" and not getattr(plan, "photo_spacing_m", None):
        raise HTTPException(400, "invalid capture plan: DISTANCE requires photo_spacing_m > 0")


def _export_universal(fmt: str, mission_blob, options):
    """Fase 18B — single certified export path shared by POST /export/umm/{fmt}
    and the mission download endpoint.

    Extracted verbatim from ``export_umm`` so both entry points run exactly
    the same parser → adapter → validate → exporter pipeline (zero second
    encoder, zero regeneration).
    """
    try:
        mission = parse_mission_blob(mission_blob)
        exporter = get_exporter(fmt)
    except (ValueError, TypeError) as e:
        raise HTTPException(400, f"Invalid export request: {e}")

    export_data = from_universal_mission(mission)
    _validate_capture_plan(mission.capture_plan)
    if options:
        merged = dict(export_data.options or {})
        merged.update(options)
        export_data.options = merged

    # The .m2d exporter wraps the canonical UMM payload verbatim (versioning,
    # checksum, provenance) — it needs the raw payload, not the flattened
    # MissionExportData, so we inject it here before export/validate.
    # Fase 16B (H1): optional=None fields are serialized as ABSENT, never as
    # JSON null — the .m2d contract is null-free and matches the strict
    # non-null surfaces of Flight's MissionDocument without special cases.
    if getattr(exporter, "extension", "") == ".m2d":
        export_data.options[M2D_UMM_PAYLOAD_KEY] = _strip_nulls(mission.model_dump(mode="json", exclude_none=True))

    validation = exporter.validate(export_data)
    if not validation.valid:
        raise HTTPException(
            400,
            {
                "error": "Validation failed",
                "details": [e.model_dump() for e in validation.errors],
            },
        )
    try:
        return exporter.export(export_data)
    except Exception as e:
        raise HTTPException(400, f"Export failed: {e}")


@router.post("/export/umm/{fmt}")
def export_umm(fmt: str, req: ExportUmmRequest):
    """Export a Universal Mission directly (no legacy rebuild — Fase 10F-5/12).

    The mission is transformed through ``from_universal_mission`` and serialized
    by the real exporter, so the resulting file represents exactly the evaluated
    winner. Optional ``options`` override exporter options (e.g. LCHM
    ``path_mode``); every value is otherwise read from the mission.
    """
    return _export_response_for(_export_universal(fmt, req.mission, req.options))


@router.post("/export/check-umm", response_model=ExportCheckUmmResponse)
def check_export_umm(req: ExportCheckUmmRequest):
    """Export readiness diagnostic for a Universal Mission (Fase 10F-8)."""
    try:
        mission = parse_mission_blob(req.mission)
    except (ValueError, TypeError) as e:
        raise HTTPException(400, f"Invalid mission payload: {e}")
    items = []
    for fmt in req.formats:
        try:
            items.append(check_mission_readiness(mission, fmt))
        except ValueError:
            continue
    return ExportCheckUmmResponse(items=items)


# ── Fase 18B — .m2d download of a saved mission ─────────────────────────────


def _sanitize_filename_part(value: str) -> str:
    """Mirror of the Web sanitizer (exportMission.ts sanitizeFilenamePart)."""
    part = re.sub(r"[^A-Za-z0-9_.\- ]", "_", value or "").strip()
    return re.sub(r"[\s_]+", "_", part)


def _m2d_download_filename(project_name: str, mission_name: str, version) -> str:
    project = _sanitize_filename_part(project_name) or "Project"
    name = _sanitize_filename_part(mission_name) or "Mission"
    return f"{project}_{name}_v{version if version else 1}.m2d"


@router.get("/missions/{mission_id}/export/m2d")
def download_mission_m2d(
    mission_id: str,
    if_none_match: Optional[str] = Header(default=None, alias="If-None-Match"),
    user_id: str = Depends(get_current_user_id),
    db: Session = Depends(get_db),
):
    """Download the certified .m2d of a saved mission (owner-only).

    The persisted ``grid_result_json`` is the normative UMM blob saved by the
    repaired Web pipeline (Fase 16B): it is fed verbatim into the SAME
    certified pipeline as POST /export/umm/m2d — legacy rows are normalized
    by the existing certified route (``parse_mission_blob``/``_normative_source``),
    nothing is regenerated, no second encoder exists. Conditional requests are
    supported with an ETag derived from the SHA-256 of the exact bytes served
    (no second hash of the payload is invented).
    """
    mission = _owned_mission(db, mission_id, user_id)

    blob = None
    if mission.grid_result_json:
        try:
            candidate = json.loads(mission.grid_result_json)
            if isinstance(candidate, dict) and candidate.get("waypoints"):
                blob = candidate
        except (ValueError, TypeError):
            blob = None
    if blob is None:
        raise HTTPException(409, "Mission has no saved plan to export")

    # Same lineage anchor and normative name the Web injects before export.
    blob["mission_id"] = mission.lineage_id or mission.id
    blob["name"] = mission.name

    result = _export_universal("m2d", blob, None)
    content = result.data if isinstance(result.data, bytes) else str(result.data).encode("utf-8")

    etag = hashlib.sha256(content).hexdigest()
    headers = {"ETag": f'"{etag}"'}
    client_etag = (if_none_match or "").strip()
    if client_etag.startswith("W/"):
        client_etag = client_etag[2:]
    if client_etag.strip('"') == etag:
        return Response(status_code=304, headers=headers)

    project = db.query(Project).filter(Project.id == mission.project_id).first()
    filename = (
        _m2d_download_filename(project.name if project else "", mission.name, mission.mission_version)
        if project
        else result.filename
    )
    headers["Content-Disposition"] = f'attachment; filename="{filename}"'
    return Response(content=content, media_type=result.mime_type, headers=headers)


@router.post("/export/{fmt}")
def export_mission(fmt: str, req: ExportRequest):
    try:
        exporter = get_exporter(fmt)
    except ValueError as e:
        raise HTTPException(400, str(e))

    mission = _build_mission(req)

    validation = exporter.validate(mission)
    if not validation.valid:
        raise HTTPException(
            400,
            {
                "error": "Validation failed",
                "details": [e.model_dump() for e in validation.errors],
            },
        )

    result = exporter.export(mission)

    media_type = result.mime_type
    headers = {"Content-Disposition": f'attachment; filename="{result.filename}"'}

    if result.is_binary:
        return Response(content=result.data, media_type=media_type, headers=headers)
    else:
        data_str = result.data if isinstance(result.data, str) else result.data.decode("utf-8")
        return Response(content=data_str, media_type=media_type, headers=headers)
