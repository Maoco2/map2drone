# Fase 15B — Persistent Editable Mission Foundation

**Estado:** IMPLEMENTADA · Sin commit · No modificar `mobile/` · No MissionRevision · No rediseño UI ·
No refactor de Export · No segundo encoder `.m2d`.

Objetivo: fundación de persistencia para que una misión Web se guarde, se cierre, se reabra y se reconstruya
sin pérdida de estado editable. Generate y Save quedan desacoplados.

---

## 1. Seguridad de DB (pre/post migración)

- Runtime = `backend/map2drone.db` (`.env` → `sqlite:///./map2drone.db`). No se usan `map2drone_v2.db` ni
  `app/map2drone.db`.
- **Pre-migración**: `missions` = 43 filas, sin columnas nuevas.
- **Post-migración** (tras arrancar el server/tests): **43 filas conservadas** + columnas nuevas presentes.
- Migración **aditiva y reversible** (`app/core/migrations.py::ensure_migrations`): solo `ALTER TABLE ADD COLUMN`
  sobre columnas faltantes (inspección de `PRAGMA table_info`). Inversa = `DROP COLUMN` (no aplicada).

## 2. Schema before/after

`missions` (SQLAlchemy `app/models/schemas.py`):

**Before:** `id, project_id, name, mission_type, polygon_geojson, waypoints_json, parameters_json,
grid_result_json, created_at, updated_at`.

**After (+):**
- `centerline_geojson TEXT` (nullable) — centerline editable del corredor (input original, NO derivado).
- `lineage_id VARCHAR(255)` (nullable, index) — identidad estable.
- `mission_version INTEGER NOT NULL DEFAULT 1`.
- `parent_version INTEGER` (nullable).

Se reutiliza `name` (ya existía). Se conservan los campos legacy (`polygon_geojson`, `waypoints_json`,
`parameters_json`, `grid_result_json`). Sin migración destructiva de datos.

## 3. Mission type

- `app/core/mission_types.py`: enum canónico `AREA_GRID | LINEAR_CORRIDOR` + `normalize_mission_type()` /
  `legacy_mission_type()`.
- Lectura: `MissionResponse.mission_type` normaliza a canónico (legacy `grid`→`AREA_GRID`,
  `linear_corridor`→`LINEAR_CORRIDOR`).
- Escritura: `MissionCreate` normaliza a canónico (nuevas misiones guardan canónico; acepta legacy).
- **Sin migración destructiva** de los 43 valores legacy: se conservan en DB y se normalizan en la frontera API.

## 4. Persistencia / round-trip

- **AREA GRID**: `name`, `project`, `polygon_geojson` (input original), `parameters_json` (drone/cámara/altitude/
  overlaps/altitude_mode), `waypoints_json`, `grid_result_json` (plan generado).
- **LINEAR CORRIDOR**: lo anterior + `centerline_geojson` (input original), `width_left/right`, `altitude_mode`.
- Principio: **Save → reload → open → mismos inputs → mismo plan**. El centerline NO se reconstruye desde el
  polígono derivado.

## 5. Mission Loader (frontend)

`useMissionLoader.ts`:
- Restaura `centerline` explícitamente: primero `centerline_geojson`; **fallback legacy** desde
  `grid_result_json.geometry.centerline_geojson`.
- Reinyecta el centerline como feature `polyline` en `drawStore`.
- Acepta `mission_type` canónico (`AREA_GRID`/`LINEAR_CORRIDOR`) y legacy.
- Restaura polígono, parámetros y plan generado como antes.

## 6. Generate vs Save

- **Backend**: eliminada la auto-creación en `/planning/grid`, `/planning/corridor` y `/corridor/import`
  (`mission_id` vuelve `None`). Generate solo calcula.
- **Frontend**: `useSaveMission.ts` persiste el estado editable + plan (crea o actualiza la misión). Botón
  **"Save Mission"** en `PropertiesPanel` (mínimo; rediseño en 15C).

## 7. Lineage

- Nuevas misiones: `lineage_id = uuid4()`, `mission_version = 1`, `parent_version = null` (generado en el
  servidor en `create_mission`).
- `update_mission` (PUT) **no** toca `lineage_id` ni `mission_version`.
- Versionado/revisions diferido.

## 8. Tests

`backend/tests/test_persistent_mission.py` (12 tests):
- `normalize_mission_type`; misión sin campos nuevos (defaults seguros).
- Lineage estable tras update.
- Round-trip AREA GRID / LINEAR CORRIDOR (centerline exacto) / parámetros / waypoints.
- Legacy grid (normalización de tipo); legacy corridor (centerline en `grid_result_json` como fuente de fallback).
- Migración aditiva preserva 43 filas (DB legacy simulada).
- **Generate no crea Mission** (route `calculate_grid` con session inyectada) y **Save crea/persiste**
  (`create_mission`/`update_mission`).

Actualizados (regresión del comportamiento anterior): `test_corridor.py::test_api_corridor_does_not_create_mission`,
`test_corridor_import.py::test_import_does_not_generate_mission`.

## 9. Gates

- Backend: **351 passed** (`pytest -q`).
- Frontend: **typecheck OK** + **83 tests passed** (`vitest run`).
- Verificado: proyectos/misiones legacy cargan (normalización), Area Grid / Linear Corridor siguen generando
  (sin crear misión), exportadores sin cambios (código de export intacto), `mobile/` intacto.

## 10. DB trackeadas

No se limpiaron. **Recomendación separada** (post-estabilización): eliminar/ignorar `backend/map2drone_v2.db` y
`backend/app/map2drone.db` (stale/stray, no usados en runtime); verificar que `.gitignore` cubra `backend/*.db`.

## 11. Deuda restante para 15C

- Rediseño Projects/Missions (nombre/tipo elegidos en UI, flujo Create/Save/Open completo).
- Restaurar el filtro de manufacturer en `PropertiesPanel` al abrir una misión (el `drone_id` se restaura pero
  `selectedMfr` local no).
- Persistir `selectedProjectId` (hoy en memoria).
- (15D) Export por misión seleccionada + `.m2d` nativo vía `/export/umm/m2d`.

## 12. Restricciones

Sin MissionRevision · sin rediseño completo UI · sin refactor de Export · sin segundo encoder `.m2d` ·
sin tocar `mobile/` · sin V5 · sin borrar DB · sin commit.
