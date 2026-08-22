"""Fase 15B — canonical mission type (AREA_GRID | LINEAR_CORRIDOR).

Read/write compatibility with the legacy stored values (``grid`` /
``linear_corridor``) without a destructive data migration: every read is
normalized to the canonical form, and new writes store the canonical form.

Lives under ``app.core`` (not ``app.modules.mission``) to avoid a circular
import: ``app.schemas`` depends on this module, while ``app.modules.mission``
depends on ``app.schemas``.
"""

from __future__ import annotations

from enum import Enum


class MissionType(str, Enum):
    AREA_GRID = "AREA_GRID"
    LINEAR_CORRIDOR = "LINEAR_CORRIDOR"


_LEGACY_TO_CANONICAL: dict[str, str] = {
    "grid": MissionType.AREA_GRID.value,
    "area_grid": MissionType.AREA_GRID.value,
    "linear_corridor": MissionType.LINEAR_CORRIDOR.value,
    "corridor": MissionType.LINEAR_CORRIDOR.value,
}

_CANONICAL_TO_LEGACY: dict[str, str] = {
    MissionType.AREA_GRID.value: "grid",
    MissionType.LINEAR_CORRIDOR.value: "linear_corridor",
}


def normalize_mission_type(value: str | None) -> str:
    """Return the canonical mission type for a stored/legacy value."""
    if value is None:
        return MissionType.AREA_GRID.value
    return _LEGACY_TO_CANONICAL.get(value, value)


def legacy_mission_type(value: str | None) -> str:
    """Return the legacy value used internally by the planning engines."""
    if value is None:
        return "grid"
    return _CANONICAL_TO_LEGACY.get(value, value)
