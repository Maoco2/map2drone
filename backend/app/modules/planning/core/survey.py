"""Resolve survey speed, real camera cadence and turn geometry before computing metrics."""

import math
from dataclasses import dataclass

from app.core.photogrammetry.capture_interval import (
    CaptureIntervalResult,
    compute_capture_interval,
    limit_capture_speed,
)
from app.modules.planning.core.speed import calculate_recommended_speed
from app.modules.planning.turn_radius.integration import compute_turn_radius_plan
from app.modules.planning.turn_radius.models import DroneFlightDynamics, TurnPlanResult


@dataclass
class SurveyPlan:
    speed: float
    capture: CaptureIntervalResult
    turns: TurnPlanResult | None
    photo_spacing: float
    photo_count: int
    limiting_factor: str | None


def _whole_speed(value: float) -> int:
    speed = math.floor(value)
    if speed < 1:
        raise ValueError("No hay velocidad entera viable para DJI Fly. Revisa altura, traslape y giros.")
    return speed


def plan_survey(
    *,
    req,
    camera,
    speed,
    footprint,
    line_spacing,
    waypoints,
    mission_type,
    lengths,
    photo_spacing,
    photo_count,
    waypoint_mode,
):
    """Maximize feasible cruise speed, then minimize redundant timed captures.

    A native camera profile supplies the allowed intervals. Keep the generic
    planner's historical behavior when the camera has no discrete timing data.
    """
    intervals = getattr(camera, "timed_intervals_s", None)
    mode = getattr(req, "capture_mode", None) or "TIME"
    cfg = getattr(req, "turn_radius", None) or {}
    auto = bool(intervals and cfg and cfg.get("mode", "AUTO") == "AUTO")
    continuous = mission_type == "AREA_GRID" and cfg.get("fly_continuous") is True
    if mission_type == "LINEAR_CORRIDOR" and cfg:
        cfg = dict(cfg, line_spacing_m=line_spacing)
    factor = "Cámara y aeronave" if intervals else None

    def turns_at(v):
        # The line separation is the actual generated one, never a stale UI estimate.
        options = dict(cfg, speed_ms=v, line_spacing_m=line_spacing) if auto or continuous else cfg
        return compute_turn_radius_plan(
            waypoints, options, mission_type=mission_type, line_spacing=line_spacing, recommended_speed=v
        )[0]

    if intervals and mode != "NONE":
        # Use the same conservative footprint for blur and overlap in terrain mode.
        gsd_cm = 100 * footprint / camera.image_height_px
        speed = min(speed, calculate_recommended_speed(gsd_cm, camera.shutter_speed_s, camera.shutter_type))
        if footprint * (1 - req.overlap_frontal / 100) / min(intervals) < speed:
            factor = "Traslape frontal e intervalo mínimo"
        speed = limit_capture_speed(speed, footprint, req.overlap_frontal, intervals)

    if intervals:
        speed = _whole_speed(speed)
        if cfg and cfg.get("mode") != "NONE":
            cfg = dict(cfg)
            for key in ("speed_ms", "turn_speed_ms"):
                if cfg.get(key):
                    cfg[key] = _whole_speed(float(cfg[key]))
            dynamics_cfg = cfg.get("drone_dynamics") or {}
            preferred = dynamics_cfg.get("preferred_turn_speed_ms")
            if preferred:
                cfg["drone_dynamics"] = dict(dynamics_cfg, preferred_turn_speed_ms=_whole_speed(float(preferred)))

    turns = turns_at(speed) if cfg else None
    if (auto or continuous) and turns and turns.turns:
        dynamics = DroneFlightDynamics(**(cfg.get("drone_dynamics") or {}))
        minimum = cfg.get("min_turn_radius_m")
        minimum = dynamics.min_turn_radius_m if minimum is None else float(minimum)
        available = min(t.available_radius_m for t in turns.turns)
        if continuous:
            available = min(available, float(cfg.get("max_turn_radius_m") or dynamics.max_turn_radius_m))
            if cfg.get("mode") == "MANUAL":
                manual = float(cfg.get("manual_radius_m") or 0)
                if manual > available or manual < minimum:
                    raise ValueError("El radio manual no cabe entre pasadas con el margen solicitado.")
                available = manual
        if available <= 0 or available < minimum:
            raise ValueError("No cabe el radio mínimo de giro. Revisa la separación entre líneas y el margen.")
        # Invert R_safe = v² * safety_factor / a_lat using the planner's own inputs.
        limit = min(
            math.sqrt(available * t.metadata["a_lat_ms2"] / t.metadata["safety_factor"]) for t in turns.turns
        )
        fixed = cfg.get("turn_speed_ms") or dynamics.preferred_turn_speed_ms
        if fixed and float(fixed) > limit:
            raise ValueError("La velocidad fija de giro supera el límite geométrico. Usa giros automáticos.")
        if not fixed:
            requested = float(cfg.get("speed_ms") or speed)
            cap = min(speed, requested, limit)
            if cap < speed:
                factor = "Espacio de giro" if limit <= requested else "Velocidad de giro configurada"
                speed = _whole_speed(cap)
                turns = turns_at(speed)
        if turns.status != "VALID":
            raise ValueError("No hay solución para los giros automáticos con esta geometría.")

    capture = compute_capture_interval(
        allowed_intervals_s=intervals,
        min_interval_s=min(intervals) if intervals else 1.0,
        footprint_length_m=footprint,
        front_overlap=req.overlap_frontal,
        flight_speed_mps=speed,
    )
    if intervals and mode == "NONE":
        photo_count = 0
    elif intervals and waypoint_mode != "photo":
        spacing = capture.actual_photo_spacing_m if mode == "TIME" else capture.required_photo_spacing_m
        if not spacing or spacing <= 0:
            raise ValueError("No hay intervalo de captura compatible con el traslape solicitado.")
        photo_spacing = spacing
        # One shot on entry, then every interval along each survey line. Exclude turns.
        photo_count = sum(1 + math.floor(length / spacing) for length in lengths if length > 0)
    return SurveyPlan(speed, capture, turns, photo_spacing, photo_count, factor)
