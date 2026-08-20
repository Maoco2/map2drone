"""Map2Drone ``.m2d`` exporter — Web → Flight contract (Fase 11).

The ``.m2d`` file is a versioned JSON envelope wrapping the canonical
:class:`UniversalMission` payload. It is the file Map2Drone Flight consumes to
execute a mission: the payload is written verbatim (nothing is recomputed or
re-interpreted here), and the envelope carries immutable mission versioning
(``lineage_id`` / ``version`` / ``parent_version``), provenance (``producer``),
timestamps and a ``sha256`` of the canonical payload.

Versioning rule (never overwrite): any modification in Flight produces a NEW
version with the same ``lineage_id``, ``version + 1`` and ``parent_version``
pointing at the previous one. Web exports are always ``version = 1`` with
``parent_version = null``.
"""

from __future__ import annotations

import hashlib
import json
import uuid
from datetime import datetime, timezone
from typing import Any

from .base import (
    CompatibilityCategory,
    CompatibilityInfo,
    ExportResult,
    ExportWarning,
    MissionExporter,
    ValidationError,
    ValidationResult,
)
from .models import MissionExportData

M2D_FORMAT = "M2D"
M2D_FORMAT_VERSION = "1.0"
PRODUCER_WEB = "MAP2DRONE_WEB"
PRODUCER_FLIGHT = "MAP2DRONE_FLIGHT"

# Reserved options key where the canonical UMM payload is injected by the
# ``/export/umm/{fmt}`` endpoint so the exporter can wrap it verbatim.
M2D_UMM_PAYLOAD_KEY = "m2d_umm_payload"


def canonical_payload_json(payload: dict) -> str:
    """Deterministic JSON of the payload (sorted keys, no spaces)."""
    return json.dumps(payload, sort_keys=True, separators=(",", ":"), ensure_ascii=False)


def payload_sha256(payload: dict) -> str:
    """SHA-256 (hex) of the canonical payload JSON."""
    return hashlib.sha256(canonical_payload_json(payload).encode("utf-8")).hexdigest()


def lineage_id_for(payload: dict) -> str:
    """Stable lineage identity for a payload.

    The lineage identifies the mission across versions and MUST NOT change when
    the mission is edited. Priority: the Web ``mission_id`` (authoritative);
    otherwise the mission's birth ``created_at`` (stable across edits); then
    ``name``; and finally a deterministic UUIDv5 from the payload hash (only
    reached when no stable anchor exists at all).
    """
    mission_id = payload.get("mission_id")
    if mission_id:
        return str(mission_id)
    anchor = payload.get("created_at") or payload.get("name")
    if anchor:
        return str(uuid.uuid5(uuid.NAMESPACE_URL, f"map2drone.m2d://{anchor}"))
    digest = payload_sha256(payload)
    return str(uuid.uuid5(uuid.NAMESPACE_URL, f"map2drone.m2d://{digest}"))


def build_m2d_envelope(payload: dict, *, producer: str = PRODUCER_WEB) -> dict:
    """Build a version-1 ``.m2d`` envelope from a canonical UMM payload."""
    created = payload.get("created_at") or datetime.now(timezone.utc).isoformat()
    return {
        "format": M2D_FORMAT,
        "format_version": M2D_FORMAT_VERSION,
        "mission": {
            "lineage_id": lineage_id_for(payload),
            "version": 1,
            "parent_version": None,
            "producer": producer,
            "created_at": created,
            "modified_at": None,
            "modification_reason": None,
        },
        "payload": payload,
        "sha256": payload_sha256(payload),
    }


def new_mission_version(
    previous: dict,
    payload: dict,
    *,
    producer: str,
    modification_reason: str,
    modified_at: str | None = None,
) -> dict:
    """Build the NEXT version of a mission without touching the previous one.

    The returned envelope keeps the same ``lineage_id``, increments ``version``,
    points ``parent_version`` at the previous version and stamps the new
    ``modified_at`` / ``modification_reason``. The ``sha256`` reflects the new
    payload — the old envelope is never mutated.
    """
    prev_mission = previous["mission"]
    mission = dict(prev_mission)
    mission["version"] = int(prev_mission["version"]) + 1
    mission["parent_version"] = int(prev_mission["version"])
    mission["producer"] = producer
    mission["modified_at"] = modified_at or datetime.now(timezone.utc).isoformat()
    mission["modification_reason"] = modification_reason
    return {
        "format": previous.get("format", M2D_FORMAT),
        "format_version": previous.get("format_version", M2D_FORMAT_VERSION),
        "mission": mission,
        "payload": payload,
        "sha256": payload_sha256(payload),
    }


def _envelope_to_json(envelope: dict) -> str:
    return json.dumps(envelope, indent=2, ensure_ascii=False)


class M2dExporter(MissionExporter):
    name = "Map2Drone .m2d"
    extension = ".m2d"
    version = "1.0"
    description = (
        "Formato de misión Map2Drone (versión 1.0): envelope JSON versionado con el "
        "payload Universal Mission canónico. Ejecutado por Map2Drone Flight sin "
        "recalcular la ingeniería fotogramétrica."
    )
    compatibility = CompatibilityInfo(
        category=CompatibilityCategory.OFFICIAL,
        description="Formato oficial Map2Drone para Map2Drone Flight.",
    )

    def validate(self, mission: MissionExportData) -> ValidationResult:
        errors: list[ValidationError] = []
        if not mission.options.get(M2D_UMM_PAYLOAD_KEY):
            errors.append(
                ValidationError(
                    field="mission",
                    message=".m2d requiere un payload Universal Mission canónico (usa /export/umm/m2d).",
                )
            )
        return ValidationResult(valid=not errors, errors=errors)

    def get_warnings(self, mission: MissionExportData) -> list[ExportWarning]:
        if not mission.options.get(M2D_UMM_PAYLOAD_KEY):
            return [
                ExportWarning(
                    code="missing_umm_payload",
                    message="El .m2d necesita el payload Universal Mission canónico; sin él no se puede generar.",
                    fields=["mission"],
                )
            ]
        return []

    def export(self, mission: MissionExportData) -> ExportResult:
        payload: Any = mission.options.get(M2D_UMM_PAYLOAD_KEY)
        if not isinstance(payload, dict):
            raise ValueError("m2d requiere el payload Universal Mission canónico en options['m2d_umm_payload'].")

        envelope = build_m2d_envelope(payload, producer=PRODUCER_WEB)
        lineage = envelope["mission"]["lineage_id"]
        return ExportResult(
            data=_envelope_to_json(envelope),
            filename=f"{lineage}_0001.m2d",
            mime_type="application/json",
            is_binary=False,
        )


__all__ = [
    "M2D_FORMAT",
    "M2D_FORMAT_VERSION",
    "PRODUCER_WEB",
    "PRODUCER_FLIGHT",
    "M2D_UMM_PAYLOAD_KEY",
    "M2dExporter",
    "build_m2d_envelope",
    "new_mission_version",
    "lineage_id_for",
    "payload_sha256",
]
