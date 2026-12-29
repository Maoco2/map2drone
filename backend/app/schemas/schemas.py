from datetime import datetime
from enum import Enum
from typing import Literal, Optional

from pydantic import BaseModel, Field, field_validator

from app.core.mission_types import normalize_mission_type


class RegisterRequest(BaseModel):
    full_name: str = Field(..., min_length=1, max_length=255)
    email: str = Field(..., max_length=255)
    password: str = Field(..., min_length=6)
    country: str = ""
    city: str = ""
    phone: str = ""
    gender: str = ""
    profession: str = ""


class LoginRequest(BaseModel):
    email: str
    password: str


class UserResponse(BaseModel):
    id: str
    full_name: str
    email: str
    country: str
    city: str
    phone: str
    gender: str
    profession: str
    created_at: datetime

    model_config = {"from_attributes": True}


class TokenResponse(BaseModel):
    access_token: str
    token_type: str = "bearer"
    user: UserResponse
    # Fase 18B — 7-day refresh token (typed JWT). Optional so the historical
    # Web flow keeps working unchanged; the Web does not store it.
    refresh_token: Optional[str] = None


class ProjectCreate(BaseModel):
    name: str = Field(..., min_length=1, max_length=255)
    description: Optional[str] = ""
    client: Optional[str] = ""
    location: Optional[str] = ""


class ProjectResponse(BaseModel):
    id: str
    name: str
    description: str
    client: str
    location: str
    user_id: Optional[str] = None
    date: datetime
    created_at: datetime
    updated_at: datetime

    model_config = {"from_attributes": True}


class MissionCreate(BaseModel):
    name: str = Field(..., min_length=1, max_length=255)
    mission_type: str = "grid"
    polygon_geojson: str = ""
    centerline_geojson: str = ""
    waypoints_json: str = ""
    parameters_json: str = ""
    grid_result_json: str = ""

    @field_validator("mission_type", mode="after")
    @classmethod
    def _canonical_type(cls, v: str) -> str:
        return normalize_mission_type(v)


class MissionUpdate(BaseModel):
    name: Optional[str] = None
    polygon_geojson: Optional[str] = None
    centerline_geojson: Optional[str] = None
    waypoints_json: Optional[str] = None
    parameters_json: Optional[str] = None
    grid_result_json: Optional[str] = None


class MissionResponse(BaseModel):
    id: str
    project_id: str
    name: str
    mission_type: str
    polygon_geojson: str
    centerline_geojson: Optional[str] = None
    waypoints_json: str
    parameters_json: str
    grid_result_json: str
    lineage_id: Optional[str] = None
    mission_version: int = 1
    parent_version: Optional[int] = None
    created_at: datetime
    updated_at: datetime

    model_config = {"from_attributes": True}

    @field_validator("mission_type", mode="after")
    @classmethod
    def _canonical_type(cls, v: str) -> str:
        return normalize_mission_type(v)


class MissionCatalogItem(BaseModel):
    """Fase 18B — lightweight catalog entry for Map2Drone Flight.

    Every field is read from persisted columns (or light JSON parsing of the
    persisted strings). No planning engine runs to build this payload.
    """

    mission_id: str
    project_id: str
    name: str
    mission_type: str
    lineage_id: Optional[str] = None
    mission_version: int = 1
    parent_version: Optional[int] = None
    created_at: datetime
    updated_at: datetime
    has_plan: bool = False
    altitude_m: Optional[float] = None
    waypoint_count: Optional[int] = None
    total_distance_m: Optional[float] = None
    estimated_time_sec: Optional[float] = None
    gsd_cm: Optional[float] = None
    drone_name: Optional[str] = None
    camera_name: Optional[str] = None


class MissionCatalogResponse(BaseModel):
    project_id: str
    project_name: str
    items: list[MissionCatalogItem]


class WaypointSchema(BaseModel):
    latitude: float
    longitude: float
    altitude: float
    heading: float = 0
    speed: Optional[float] = None
    action_type: Optional[int] = -1
    action_param: Optional[float] = 0
    elevation_msnm: Optional[float] = None
    agl: Optional[float] = None


class CaptureIntervalBlock(BaseModel):
    """Photo capture interval recommendation from the universal engine.

    `recommended_interval_s` is the operational value and is ALWAYS an integer
    number of seconds. `ideal_interval_s` is informational only. Overlap values
    are expressed in percent (0-100).

    Terrain-follow fields (`terrain_follow`, `planned_agl_m`, `assumed_agl_m`,
    `assumed_footprint_length_m`) expose the AGL that was actually used for the
    conservative photogrammetric footprint. `assumed_agl_m` is the minimum
    plausible AGL and is an ESTIMATE (it can be below the planned altitude);
    it is never the nominal flight altitude by itself.
    """

    status: str = "ERROR"
    required_photo_spacing_m: Optional[float] = None
    ideal_interval_s: Optional[float] = None
    recommended_interval_s: Optional[int] = None
    actual_photo_spacing_m: Optional[float] = None
    effective_front_overlap: Optional[float] = None
    required_front_overlap: Optional[float] = None
    speed_mps: Optional[float] = None
    maximum_speed_for_1s: Optional[float] = None
    planned_agl_m: Optional[float] = None
    terrain_follow: bool = False
    assumed_agl_m: Optional[float] = None
    assumed_footprint_length_m: Optional[float] = None


class GridRequest(BaseModel):
    polygon: dict
    altitude: float = Field(..., ge=10, le=500)
    overlap_frontal: float = Field(..., ge=50, le=95)
    overlap_lateral: float = Field(..., ge=30, le=90)
    camera_id: Optional[str] = None
    drone_id: Optional[str] = None
    project_id: Optional[str] = None
    home_latitude: Optional[float] = None
    home_longitude: Optional[float] = None
    rotation_deg: Optional[float] = None
    grid_type: str = "simple"
    altitude_mode: str = "takeoff"
    dem_resolution_m: Optional[float] = None
    turn_radius: Optional[dict] = None
    # Fase 16C — explicit capture mode for the normative plan. Default keeps
    # the historical behavior (TIME whenever the engine yields an interval).
    capture_mode: Optional[Literal["TIME", "DISTANCE", "NONE"]] = None


class GridResponse(BaseModel):
    speed_limiting_factor: Optional[str] = None
    waypoints: list[WaypointSchema]
    total_distance: float
    estimated_time_sec: float
    photo_count: int
    battery_count: int
    gsd: float
    footprint_width: float
    footprint_height: float
    line_spacing: float
    photo_spacing: float
    recommended_speed_ms: float = 0
    mission_id: Optional[str] = None
    sweep_deg: float = 0
    num_lines: int = 0
    waypoint_mode: str = "photo"
    warnings: list[str] = []
    capture_interval: Optional[CaptureIntervalBlock] = None
    turn_radius_result: Optional[dict] = None
    turn_radius_warnings: list[str] = []
    flight_lines_geojson: Optional[dict] = None
    photo_points: list[dict] = []
    # Fase 16B — normative Universal Mission built once at planning time
    # (build_universal_mission); persisted verbatim by Save Mission and used
    # as the authoritative .m2d payload. Legacy loaders ignore unknown keys.
    umm: Optional[dict] = None


class TurnRadiusRequest(BaseModel):
    """Live recompute of the turn-radius plan for an existing flight plan.

    ``waypoints`` are the mission waypoints as returned by the grid/corridor
    planner (heading groups reconstruct the flight lines). ``mission_type``
    selects the planner; for LINEAR_CORRIDOR the real ``flight_lines_geojson``
    is used when provided so turn angles follow the corridor bends.
    """

    mission_type: str = "AREA_GRID"
    waypoints: list[WaypointSchema] = []
    line_spacing: float = 0
    recommended_speed_ms: float = 6.8
    turn_radius: dict = {}
    flight_lines_geojson: Optional[dict] = None


class TurnRadiusResponse(BaseModel):
    turn_radius_result: Optional[dict] = None
    turn_radius_warnings: list[str] = []


class CorridorRequest(BaseModel):
    exterior_turns: bool = False
    centerline: dict
    width_left: float = Field(..., gt=0, le=10000)
    width_right: float = Field(..., gt=0, le=10000)
    altitude: float = Field(..., ge=10, le=500)
    overlap_frontal: float = Field(..., ge=50, le=95)
    overlap_lateral: float = Field(..., ge=30, le=90)
    camera_id: Optional[str] = None
    drone_id: Optional[str] = None
    project_id: Optional[str] = None
    home_latitude: Optional[float] = None
    home_longitude: Optional[float] = None
    altitude_mode: str = "takeoff"
    dem_resolution_m: Optional[float] = None
    turn_radius: Optional[dict] = None
    # Fase 16C — see GridRequest.capture_mode.
    capture_mode: Optional[Literal["TIME", "DISTANCE", "NONE"]] = None


class CorridorGeometry(BaseModel):
    polygon_geojson: dict = {}
    flight_lines_geojson: dict = {}
    centerline_geojson: dict = {}
    epsg_out: int = 4326
    crs_name: str = "WGS84"
    transformation: str = ""


class CorridorResponse(BaseModel):
    corridor_info: Optional[dict] = None
    speed_limiting_factor: Optional[str] = None
    waypoints: list[WaypointSchema]
    total_distance: float
    estimated_time_sec: float
    photo_count: int
    battery_count: int
    gsd: float
    footprint_width: float
    footprint_height: float
    line_spacing: float
    photo_spacing: float
    recommended_speed_ms: float = 0
    mission_id: Optional[str] = None
    num_lines: int = 0
    waypoint_mode: str = "photo"
    corridor_length_m: float = 0
    corridor_area_m2: float = 0
    geometry: CorridorGeometry = CorridorGeometry()
    warnings: list[str] = []
    capture_interval: Optional[CaptureIntervalBlock] = None
    turn_radius_result: Optional[dict] = None
    turn_radius_warnings: list[str] = []
    photo_points: list[dict] = []
    # Fase 16B — see GridResponse.umm.
    umm: Optional[dict] = None


class CorridorImportResponse(CorridorResponse):
    import_format: str = ""
    import_source: str = ""
    features_found: int = 0


class CorridorParseResponse(BaseModel):
    centerline: dict
    import_format: str = ""
    import_source: str = ""
    features_found: int = 0
    warnings: list[str] = []


class GSDRequest(BaseModel):
    altitude: float = Field(..., ge=10, le=500)
    camera_id: str


class GSDResponse(BaseModel):
    gsd: float
    footprint_width: float
    footprint_height: float


class DroneResponse(BaseModel):
    id: str
    name: str
    manufacturer: str
    weight_kg: float
    max_speed_ms: float
    flight_time_min: float
    max_altitude_m: float
    camera_id: Optional[str] = None

    model_config = {"from_attributes": True}


class CameraResponse(BaseModel):
    timed_intervals_s: Optional[list[int]] = None
    id: str
    name: str
    sensor_width_mm: float
    sensor_height_mm: float
    image_width_px: int
    image_height_px: int
    focal_length_mm: float
    pixel_size_um: float
    shutter_speed_s: float = 0.001
    shutter_type: str = "electronic"
    model_config = {"from_attributes": True}


class ExportWaypointSchema(BaseModel):
    latitude: float
    longitude: float
    altitude: float
    heading: float = 0
    speed: Optional[float] = None
    curve_size: float = 0
    gimbal_pitch: float = -90
    action_type: int = -1
    action_param: float = 0
    elevation_msnm: Optional[float] = None
    agl: Optional[float] = None


class ExportFormatItem(BaseModel):
    id: str
    name: str
    extension: str
    version: str
    description: str
    compatibility: Optional[dict] = None


class ExportFormatCheckItem(BaseModel):
    id: str
    name: str
    extension: str
    compatibility: Optional[dict] = None
    warnings: list[dict] = []


class ExportRequest(BaseModel):
    format: str = "litchi"
    project_name: str = "Mission"
    waypoints: list[ExportWaypointSchema] = []
    altitude: float = 100
    speed: float = 10
    altitude_mode: str = "takeoff"
    home_latitude: Optional[float] = None
    home_longitude: Optional[float] = None
    drone_name: str = ""
    camera_name: str = ""
    total_distance: float = 0
    estimated_time: float = 0
    photo_count: int = 0
    area_ha: float = 0
    gsd: float = 0
    sweep_deg: float = 0
    line_spacing: float = 0
    photo_spacing: float = 0
    overlap_frontal: float = 75
    overlap_lateral: float = 65
    battery_count: int = 0
    capture_interval_s: Optional[int] = None
    options: dict = {}


class MissionValidateRequest(BaseModel):
    payload: dict | str


class MissionValidateResponse(BaseModel):
    valid: bool
    status: str = "VALID"
    errors: list[dict] = []
    warnings: list[dict] = []


class MultiExportRequest(BaseModel):
    formats: list[str] = ["litchi"]
    project_name: str = "Mission"
    waypoints: list[ExportWaypointSchema] = []
    altitude: float = 100
    speed: float = 10
    altitude_mode: str = "takeoff"
    home_latitude: Optional[float] = None
    home_longitude: Optional[float] = None
    drone_name: str = ""
    camera_name: str = ""
    total_distance: float = 0
    estimated_time: float = 0
    photo_count: int = 0
    area_ha: float = 0
    gsd: float = 0
    sweep_deg: float = 0
    line_spacing: float = 0
    photo_spacing: float = 0
    overlap_frontal: float = 75
    overlap_lateral: float = 65
    battery_count: int = 0
    capture_interval_s: Optional[int] = None
    options: dict = {}


class ExportUmmRequest(BaseModel):
    """Export a Universal Mission directly (no legacy rebuild — Fase 10F).

    ``mission`` is a serialized :class:`UniversalMission`. ``options``
    optionally overrides exporter options (e.g. LCHM ``path_mode``); every
    value is otherwise read from the mission.
    """

    mission: dict
    options: dict = Field(default_factory=dict)


class ExportUmmMultiRequest(BaseModel):
    """Fase 15D — multi-format export of a Universal Mission (single ZIP)."""

    mission: dict
    formats: list[str] = Field(default_factory=lambda: ["m2d"])
    options: dict = Field(default_factory=dict)
    filename_hint: str = "mission"


# ── Export readiness (Fase 10F) ──────────────────────────────────────────────


class ExportReadinessStatus(str, Enum):
    READY = "READY"
    WARNING = "WARNING"
    BLOCKED = "BLOCKED"


class ExportReadinessItem(BaseModel):
    """Export readiness diagnostic for a single exporter (Fase 10F-8).

    ``status`` is ``READY`` (the exporter can serialize the mission), ``WARNING``
    (serializable with caveats) or ``BLOCKED`` (the exporter refuses — e.g.
    LCHM over its 99-waypoint capacity). ``codes`` carry structured reasons
    (``split_required``, ``turn_radius_invalid``, ``turn_radius_warning``, ...).
    """

    id: str
    name: str
    extension: str
    status: ExportReadinessStatus
    reasons: list[str] = Field(default_factory=list)
    codes: list[str] = Field(default_factory=list)
    compatibility: Optional[dict] = None
    warnings: list[dict] = Field(default_factory=list)


class ExportCheckUmmRequest(BaseModel):
    mission: dict
    formats: list[str] = Field(default_factory=lambda: ["litchi"])


class ExportCheckUmmResponse(BaseModel):
    items: list[ExportReadinessItem] = Field(default_factory=list)
