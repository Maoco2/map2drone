# Fase 15A — Auditoría Web: Project → Mission → Save → Export

**Estado:** AUDITORÍA · Sin implementar · Sin migrar DB · Sin commit · No modificar `mobile/`.
**Objetivo:** convertir los módulos existentes (Projects / Basemap / Missions / Export / planner central) en un
flujo persistente `Project → Mission → Editable Mission State → Generated Flight Plan → Save → Reopen/Edit → Export .m2d`.

---

## 1. Stack y ubicación

- **Backend:** FastAPI + SQLAlchemy (`backend/`), API en `app/api/v1/endpoints.py`.
- **Frontend:** React + TypeScript + Zustand (`frontend/`), cliente API en `src/shared/utils/api.ts`.
- **DB:** SQLite (ver §2). ORM declarativo en `app/models/schemas.py`.

## 2. Auditoría de los tres `.db` trackeados

| Archivo | Tamaño | mtime | Contenido | Rol |
|---|---|---|---|---|
| `backend/map2drone.db` | 3.6 MB | 20/08/2026 | `users(4) cameras(69) projects(8) drones(120) missions(43) dem_files(0)` | **RUNTIME** (esquema completo + datos reales) |
| `backend/map2drone_v2.db` | 45 KB | 02/07/2026 | `projects(1) cameras(69) drones(120)` (sin users/missions/dem_files) | **Stale** (experimento "v2" abandonado) |
| `backend/app/map2drone.db` | 0 bytes | 17/08/2026 | vacío | **Stray** (creado al arrancar con cwd=`backend/app`; nunca poblado) |

**Determinación:** `app/core/database.py` usa `DATABASE_URL` (env), default `sqlite:///./map2drone.db`; el archivo
`backend/.env` fija `DATABASE_URL=sqlite:///…` (gitignored). Al ejecutarse desde `backend/`, el archivo real es
**`backend/map2drone.db`**. `map2drone_v2.db` y `app/map2drone.db` son artefactos históricos: **no se usan en runtime**
(candidatos a borrarse o a añadirse a `.gitignore`/eliminarse del control de versiones en una fase de limpieza).
Nota: `backend/.env` contiene `DATABASE_URL` y `SECRET_KEY` y **está gitignored** (no se imprime su contenido).

## 3. Modelo actual (tablas)

`app/models/schemas.py` (SQLAlchemy):

- **Project**: `id, name, description, client, location, user_id(FK users.id), date, created_at, updated_at`.
- **Mission**: `id, project_id(FK projects.id, NOT NULL), name, mission_type(default "grid"),
  polygon_geojson(Text), waypoints_json(Text), parameters_json(Text), grid_result_json(Text), created_at, updated_at`.
- **Drone**: `id, name, manufacturer, weight_kg, max_speed_ms, flight_time_min, max_altitude_m, camera_id(FK cameras.id)`.
- **Camera**: `id, name, sensor_width_mm, sensor_height_mm, image_width_px, image_height_px, focal_length_mm,
  pixel_size_um, shutter_speed_s, shutter_type`.
- **User**: `id, full_name, email, hashed_password, …`.
- **dem_files**: tabla existente (0 filas; reservada a DEM/terrain-following).

**Relación ya existente:** `Project 1 ── N Mission` (FK `missions.project_id`). `Drone 1 ── 1 Camera` (`camera_id`).
Selección de manufacturer/model/camera = `drone.manufacturer` + `drone.name` + `drone.camera_id → camera`.

## 4. Contenido persistido por misión

| Campo | Grid (AREA) | Corridor (LINEAR) |
|---|---|---|
| `polygon_geojson` | polígono de área (input) | **polígono del corredor derivado** (NO el centerline) |
| `waypoints_json` | lista de waypoints | idem |
| `parameters_json` | altitude, overlap_frontal/lateral, drone_id, camera_id, altitude_mode, recommended_speed_ms, capture_interval_s | idem + width_left, width_right |
| `grid_result_json` | **legacy UMM dict** (`to_legacy_dict(build_universal_mission(...))`): waypoints, metrics, capture_interval, capture_plan, turn_radius_result, turn_plan, drone_profile, camera_profile, flight_lines_geojson, photo_points, geometry, parameters, metrics | idem + geometry (polygon/flight_lines/**centerline_geojson**/epsg/crs/transformation/turn_geometry/photo_points) |

`mission_type` actual: `"grid"` | `"linear_corridor"` (el requisito pide **`AREA_GRID` | `LINEAR_CORRIDOR`**).

## 5. Estado del planner (solo frontend, no persistido)

`frontend/src/modules/missions/planningStore.ts` (`useMissionStore`, Zustand): `gridResult, droneId, altitude,
overlapFrontal, overlapLateral, altitudeMode, waypointMode, photoSpacing, missionVariant, widthLeft/Right` +
estado de turn-radius (`turnRadiusStore`). Dibujo del polígono/centerline en `drawStore` (mapa). Nada de esto
sobrevive a recargar la página salvo lo que se guarde en la `Mission` (vía `/planning/*`).

**`useMissionLoader.ts`** restaura (al abrir misión): `mission_type → variant`, `polygon_geojson → drawStore`
(solo como polígono), `parameters_json → drone/altitude/overlaps/altitude_mode/widths`, `grid_result_json →
setGridResult` (waypoints + métricas + geometría). Compatible con `GridResult` (el legacy dict incluye las claves
esperadas).

## 6. Endpoints actuales (`/api/v1`)

- Auth: `POST /auth/register|login`, `GET /auth/me`.
- Projects: `POST/GET /projects`, `GET/PUT/DELETE /projects/{id}` (DELETE borra sus missions).
- Missions: `POST /projects/{id}/missions` (máx. 30), `GET /projects/{id}/missions`, `GET/PUT/DELETE /missions/{id}`.
- Drones/Cameras: `GET /drones`, `GET /cameras`.
- Planning: `POST /planning/gsd`, `POST /planning/grid` (auto-crea Mission si `project_id`), `POST /planning/corridor`
  (idem), `POST /planning/turn-radius`.
- Corridor: `POST /corridor/parse`, `POST /corridor/import` (auto-crea Mission).
- Export: `GET /export/formats`, `POST /export/check`, `POST /export/multi`, `POST /export/umm/{fmt}`,
  `POST /export/check-umm`, `POST /export/{fmt}` (legacy flat).

**Flujo actual de creación de misión:** `POST /planning/grid|corridor` (o `/corridor/import`) **auto-crea** la
`Mission` con nombre `"Mission {n+1}"` (no hay botón/endpoint "Save" separado, ni nombre elegido por el usuario).

## 7. Flujo actual de exportación (frontend)

`ExportPanel.tsx` + `exportStore.ts`:
- `projectName` es un **input libre** (default `"Mission"`), no la misión/proyecto seleccionado.
- Construye `buildExportData(gridResult, projectName, …)` (payload flat) y llama a `POST /export/{fmt}` o
  `/export/multi` (**endpoint legacy**, no el UMM).
- `api.export.umm`/`checkUmm` existen en el cliente pero **no están cableados en la UI**.
- Consecuencia: **`.m2d` desde la UI falla** — `M2dExporter.validate` exige `options["m2d_umm_payload"]`, que solo
  inyecta `/export/umm/{fmt}`. La UI nunca lo envía.

## 8. Exportadores (13 registrados)

`app/modules/export/__init__.py`: `litchi, litchi_lchm, dji_wpml, dji_kmz, qgc, mission_planner, mavlink,
mavlink_binary, kml, kmz, geojson, gpx, m2d` (12 legacy/terceros + `.m2d` nativo). La transformación UMM→legacy está
en `export/adapters.py` (`from_universal_mission`, sin recalcular nada).

## 9. Implementación exacta de `M2dExporter` (`app/modules/export/m2d.py`)

- Envelope JSON versionado: `{format:"M2D", format_version:"1.0", mission:{lineage_id, version:1, parent_version:null,
  producer:"MAP2DRONE_WEB", created_at, modified_at, modification_reason}, payload, sha256}`.
- `lineage_id_for`: prioriza `mission_id` del payload (autoritativo) → `created_at`/`name` (uuid5) → hash payload.
- `payload_sha256` = SHA-256 del JSON canónico (claves ordenadas, sin espacios).
- `new_mission_version()` prepara versionado inmutable (para Flight).
- Exige el payload UMM canónico vía `options["m2d_umm_payload"]` (solo lo inyecta `/export/umm/{fmt}`); filename
  `{lineage_id}_0001.m2d`.
- **No crear un encoder `.m2d` alternativo en frontend**: reutilizar este exporter oficial.

## 10. Qué falta para reconstruir exactamente una misión tras recargar

1. **Centerline del corredor no se restaura como input editable**: solo se guarda `polygon_geojson` (polígono
   derivado) en la columna; el centerline sí está dentro de `grid_result_json.geometry.centerline_geojson` pero
   `useMissionLoader` no lo reinyecta en `drawStore` → no se puede re-editar el corredor desde su centerline.
2. **Proyecto seleccionado no persiste**: `useProjectStore.selectedProjectId` es solo memoria (se pierde al recargar).
3. **Export no usa la misión seleccionada**: usa `gridResult` + `projectName` libre, no `mission_id`.
4. **`.m2d` roto desde la UI** (endpoint legacy, §7).
5. **Generate y Save acoplados**: la misión se auto-crea al generar con nombre automático; no hay "Save" explícito
   ni nombre/tipo elegidos por el usuario.
6. **Tipo de misión** usa `grid`/`linear_corridor`, no `AREA_GRID`/`LINEAR_CORRIDOR`.

## 11. Modelo objetivo mínimo

**Project 1 ── N Mission** (ya existe). Ajustes mínimos sobre `Mission` (aditivos, sin romper):

- `mission_type` → normalizar a `AREA_GRID` | `LINEAR_CORRIDOR` (mapeo backward-compatible de `grid`/`linear_corridor`).
- Añadir columna `centerline_geojson` (Text) para persistir el centerline editable del corredor (input real).
- Añadir columnas de versionado preparado: `lineage_id`, `mission_version`, `parent_version` (defaults
  `null`/`1`/`null`) — solo datos, **sin UI de versiones** en esta fase.
- `name` pasa a ser elegido por el usuario (el endpoint de creación lo recibe).

**¿Mission 1 ── N MissionRevision?** **NO justificado todavía.** El versionado inmutable vive en el archivo `.m2d`
(Web siempre exporta `version=1`); la DB guarda una única versión editable. `MissionRevision` se aplaza a la fase
en que Flight escriba nuevas versiones (`version+1`, `parent_version`). Documentado como deuda, no implementado.

## 12. Endpoints propuestos (15B+)

- `POST /projects/{id}/missions` → acepta `name` + `mission_type` (AREA_GRID|LINEAR_CORRIDOR); crea misión vacía
  (estado editable) sin plan.
- `PUT /missions/{id}` → guarda estado editable + plan generado (persistir `polygon_geojson` / `centerline_geojson` /
  `parameters_json` / `grid_result_json`) — **"Save Mission"** explícito y desacoplado de "Generate".
- `GET /projects/{id}/missions` → ya filtra por proyecto activo (correcto).
- Export por misión: `POST /missions/{id}/export/{fmt}` (o reutilizar `/export/umm/{fmt}` pasando el
  `grid_result_json` como `mission` + `name` del `Project`/`Mission`): la UI exporta la misión **seleccionada**,
  sin pedir "Project name" de nuevo; `.m2d` vía `/export/umm/m2d` (payload UMM ya guardado en `grid_result_json`).
- (opcional) `GET /projects` devuelve `last_selected_project` vía preferencia de usuario o localStorage.

## 13. Flujo objetivo

1. **Select Project** (contexto persistente: localStorage o preferencia de usuario).
2. **Missions** = solo las del proyecto activo (ya filtrado).
3. **+ New Mission** → crea `Mission(name, tipo)` en el proyecto activo (sin plan).
4. Dibujar polígono (grid) o centerline (corridor) + parámetros (drone/cámara/altitude_mode/overlaps/turn_radius).
5. **Generate Grid/Corridor** → `/planning/*` (sin auto-crear) → muestra plan.
6. **Save Mission** → `PUT /missions/{id}` persiste todo (centerline incluido). Reabrir restaura exactamente.
7. **Export** → usa la misión seleccionada; `.m2d` nativo/recomendado vía `/export/umm/m2d`; sin romper los otros 12.

## 14. Migración DB (a ejecutar solo en 15B, aditiva)

- `ALTER TABLE missions ADD COLUMN centerline_geojson TEXT DEFAULT ''`,
  `ADD COLUMN lineage_id TEXT`, `ADD COLUMN mission_version INTEGER DEFAULT 1`,
  `ADD COLUMN parent_version INTEGER` (SQLite/SQLAlchemy; sin borrar datos).
- Normalizar `mission_type` en lectura/escritura (sin migración destructiva de los 43 registros existentes).
- Limpieza de `.db` históricos (fuera de alcance de datos): decidir en 15B si eliminar/ignorar
  `map2drone_v2.db` y `app/map2drone.db`.

## 15. Impacto frontend (15B+)

- `ProjectStore`: persistir `selectedProjectId` (localStorage) y restaurar al arrancar.
- `MissionPanel`: `+ New Mission` crea misión (nombre+tipo) en backend; mostrar tipo.
- `planningStore`/`useMissionLoader`: restaurar **centerline** del corredor (no solo polígono) en `drawStore`.
- `ExportPanel`: quitar el input "Project name"; derivar el nombre de `Project`/`Mission`; exportar por
  `mission_id`; marcar `.m2d` como nativo/recomendado y usar `/export/umm/m2d` (payload UMM desde `grid_result_json`).

## 16. Plan incremental

- **15B** — Persistencia mínima: separar Create/Save, persistir centerline + versionado (columnas), persistir
  selectedProject; endpoints de creación/save por misión. Migración aditiva.
- **15C** — Reopen/Edit exacto: restaurar centerline + todos los parámetros; flujo Save/Reopen verificado.
- **15D** — Export por misión seleccionada: `.m2d` nativo/recomendado vía UMM; quitar "Project name"; no romper
  los otros 12 exportadores.
- **15E** — Pulido: normalización `AREA_GRID|LINEAR_CORRIDOR`, presentación de versionado (solo lectura) y cierre.

## 17. Restricciones

No implementar · no migrar DB · no commit · no modificar `mobile/` · no crear encoder `.m2d` alternativo ·
mantener los 12 exportadores legacy intactos · `.m2d` solo vía exporter oficial · versionado preparado pero sin
UI de versiones.
