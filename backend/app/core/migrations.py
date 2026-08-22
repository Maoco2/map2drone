"""Fase 15B — additive, reversible SQLite migrations.

The ORM ``Base.metadata.create_all`` only creates missing tables; it never adds
columns to an existing table. These helpers append the new mission columns to an
already-populated DB without touching existing rows.

Reversibility: each ADD COLUMN here has a documented inverse (DROP COLUMN). No
data is deleted or rewritten.
"""

from __future__ import annotations

from sqlalchemy import inspect, text
from sqlalchemy.engine import Engine

# name → SQLite DDL suffix. Parenthesis-free so the caller composes ALTER TABLE.
_MISSION_COLUMNS: dict[str, str] = {
    "centerline_geojson": "TEXT",
    "lineage_id": "VARCHAR(255)",
    "mission_version": "INTEGER NOT NULL DEFAULT 1",
    "parent_version": "INTEGER",
}


def ensure_migrations(engine: Engine) -> list[str]:
    """Apply missing additive columns; returns the list of columns added."""
    applied: list[str] = []
    inspector = inspect(engine)
    if "missions" not in inspector.get_table_names():
        return applied  # create_all will create the full table with these columns
    existing = {col["name"] for col in inspector.get_columns("missions")}
    with engine.begin() as conn:
        for name, ddl in _MISSION_COLUMNS.items():
            if name not in existing:
                conn.execute(text(f"ALTER TABLE missions ADD COLUMN {name} {ddl}"))
                applied.append(name)
    return applied
