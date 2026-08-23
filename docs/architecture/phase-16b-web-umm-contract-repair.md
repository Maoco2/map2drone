# Fase 16B — Web UMM Contract Repair

**Estado:** implementada y verificada. Sin commit (pendiente de aprobación).
**Predecesora:** `phase-16a-web-flight-interoperability-audit.md` (hallazgos H1–H5, F6–F11).
**Alcance:** hacer que una misión creada/guardada por Web produzca un UMM normativo válido y directamente consumible por Flight, sin hacks por producer en Flight, sin romper las 43 misiones legacy.

---

## 1. Root causes y resolución

| ID | Hallazgo 16A | Root cause | Resolución 16B |
|----|--------------|-----------|----------------|
| **H1** CRITICAL | Todo `.m2d` real de Web era INVALID en Flight (`capture_plan` null crasheaba `MissionDocument.parse`) | El flujo real serializaba la respuesta cruda del engine, cuyo envelope plano lleva bloques opcionales como JSON `null` explícito; el parser Kotlin usaba `jsonObject` que lanza sobre `JsonNull` | Doble cara: (a) contrato **null-free** lado Web — `export_umm` inyecta el payload con `model_dump(exclude_none=True)` + `_strip_nulls` recursivo (bloques dict como `capture_interval` heredado); (b) lector endurecido — `JsonObject.objOrNull(key)` trata ausente y `JsonNull` igual («no provisto»), también en capas app (`MissionSummary`, `MissionDetail`). Evidencia 16A §2 justifica la tolerancia; la estrictitud se mantiene cuando hay valor |
| **H2** HIGH | `turn_radius_result` AUTO viajaba (r≈13.02 m) pero todos los waypoints con `curve_size_m=0` | La respuesta del engine nunca pasaba por `builder._apply_curve_sizes`; el guardado/exportaban el estado crudo sin construir el UMM | El path real ahora ejecuta `build_universal_mission` en planning time, que aplica `_apply_curve_sizes`: radio base a toda la superficie + override exacto por índice de `per_waypoint_curve_size`. Sin recálculo — copia valores ya calculados |
| **H3** MEDIUM | `altitude_mode` derivaba de `waypoint_mode` ('vertex'/'terrain'/'photo') | `parse_mission_blob` trataba una pista de renderizado como modo de altitud | Mapeo normativo explícito `_WP_MODE_TO_ALTITUDE = {"vertex": "takeoff", "terrain": "ground"}` solo para blobs legacy; el valor normativo nuevo pasa tal cual (`data.get("altitude_mode") or legacy`). No se inventan enums |
| **H4** MEDIUM | `build_universal_mission` solo existía en tests; producción persistía la respuesta cruda | Ningún endpoint de planning construía el UMM | Única construcción normativa: helper `_build_normative_umm(mission_type, req, result, db)` en `endpoints.py`; `GridResponse`/`CorridorResponse` llevan campo `umm` anidado (aditivo). El frontend persiste la respuesta completa verbatim, así que el blob guarda `{...respuesta_engine, umm:{...}}` |
| **H5** MEDIUM | Waypoints con `action_type=-1`, sin photo triggers pese a `photo_count=10290` | Por diseño: captura TIME es un plan global/segmental, no acciones por waypoint | **Reclasificado NO BUG.** Documentado: `metrics.photo_count` es autoritativo; el disparo es temporal (intervalo), no posicional. No se fabrican 10 290 triggers |

F6–F11 (name/perfiles perdidos, reader laxo, distancia haversine, clasificación substring): name y perfiles quedan resueltos por H4 (ver §4); F9/F10/F11 permanecen como deuda documentada (§7).

## 2. Arquitectura antes / después

```
ANTES (16A)
  planner engines ──► respuesta cruda ──► Save Mission (grid_result_json = respuesta)
                                          │
             Export ◄── parse(blob crudo) ┘   (build_universal_mission SOLO en tests)
                │
                └─► .m2d con nulls ──► Flight: MissionDocument.parse CRASHEA (H1)

DESPUÉS (16B)
  planner engines ──► _build_normative_umm ──► build_universal_mission (ÚNICA vez)
                     respuesta + umm ──► Save Mission (grid_result_json = blob+umm)
                                          │
             Export ◄── parse(blob) ── _normative_source: umm anidado gana,
                │        identidad (mission_id/name/created_at) gana desde la fila
                └─► .m2d null-free ──► Flight: interpreta VERBATIM (VALID)
                                        legacy pre-fix: sigue abriendo (tolerancia)
```

Principios mantenidos:
- **Un solo builder**: `build_universal_mission`. Ni export ni parser reconstruyen ni reparan; el exporter es serializer puro.
- **Sin branches por producer** en código productivo.
- **Sin cambios de schema de DB**, sin tablas nuevas, sin migración automática de las 43 filas.
- **Físicas intactas**: CaptureIntervalEngine, TurnRadiusEngine, optimizer, DJI/Virtual Stick/V5 — sin tocar.

## 3. Mapeos normativos

### 3.1 Altitude mode (H3)

| Entrada | Fuente | `parameters.altitude_mode` |
|---|---|---|
| `altitude_mode` presente en blob/umm | normativo | tal cual (`takeoff` \| `ground`) |
| legacy `waypoint_mode="vertex"` | adaptador | `takeoff` |
| legacy `waypoint_mode="terrain"` | adaptador | `ground` |
| legacy `waypoint_mode="photo"` o ausente | adaptador | `takeoff` |

Motor de planificación: `{"takeoff":"vertex","ground":"terrain"}.get(req.altitude_mode,"photo")` — sin cambios.

### 3.2 Capture plan TIME

El UMM normativo lleva bloque rico:

```json
"capture_plan": {"mode":"TIME","scientific_interval_s":3.648,"commercial_interval_s":3,
                 "photo_spacing_m":24.648,"status":"VALID"}
```

- `scientific_interval_s` = ideal del engine; `commercial_interval_s` = recomendado; ambos persistidos (sin floor de Litchi en UMM).
- Lector Flight: `scientific ?: commercial` → intervalo; spacing verbatim. Fallback legacy (`capture_interval.recommended_interval_s`) se conserva para blobs antiguos.
- Procedencia/status del engine viajan sin recomputar.

### 3.3 Turn radius AUTO (H2)

`turn_radius_result` (modo, radius_m, per_waypoint_curve_size, turns, warnings) se copia verbatim al UMM; `_apply_curve_sizes` proyecta:
1. `curve_size_m = radius_m` en todos los waypoints (superficie completa);
2. override exacto `wps[idx].curve_size_m = pcs[key]` por cada índice planificado.

Fixture F5: radius 13.021057521235083 m, pcs {2,3,5,6,8,9} → 12/12 waypoints con curva real (antes 0/12).

### 3.4 Perfiles e identidad

- `drone_profile` / `camera_profile`: construidos desde filas reales (`db.get(Drone/Camera)`), nombres/dimensiones verbatim — sin coincidencia textual.
- `mission_id` = lineage anchor (`lineage_id` de la fila); `name` = nombre de la fila, inyectados junto al UMM en export (wiring `ExportPanel.tsx`, mismo patrón 15D).
- `created_at`: de la fila si existe.

## 4. Adaptador legacy

- `parse_mission_blob` es el único adaptador legacy→normalizado. Blobe plano sin `umm`: comportamiento previo preservado (43 misiones intactas), con el fix H3 aplicado.
- Blob con `umm` anidado: `_normative_source` usa el bloque como autoridad; `mission_id/name/created_at` ganan desde la fila raíz; claves raíz solo rellenan ausentes.
- Sin auto-migración al arrancar. Re-guardar puede actualizar conservando id/lineage/version/parent/editable inputs.
- Los `.m2d` pre-fix (con nulls) siguen abriendo en Flight gracias a `objOrNull` — pineado con fixture `Legacy_flat_nulls.m2d`.

## 5. Fixtures (regenerados vía pipeline reparado)

Generados con el pipeline HTTP real (planner → Save Mission API → reopen → export), SQLite aislado:

| Fixture | Tipo | WPs | Verificación clave |
|---|---|---|---|
| `F1_area_grid_time.m2d` | AREA_GRID+TIME | 140 | capture_plan completo (3.648/3/24.648/VALID), speed 8.22, photo_count 10290 |
| `F2_corridor_time.m2d` | CORRIDOR+TIME | 9 | geometry centerline, speed 6.85, spacing 20.54 |
| `F3_area_grid_nocamera.m2d` | AREA_GRID sin cámara | 140 | interval TIME emitido igualmente (hallazgo 16A documentado) |
| `F5_corridor_curved.m2d` | CORRIDOR+AUTO | 12 | radius 13.02, 12 curve_size>0 |
| `Legacy_flat_nulls.m2d` | bytes PRE-fix | 9 | retrocompatibilidad del reader endurecido |

Todos los nuevos: `null_count=0`, perfiles con nombres reales, speeds por waypoint, doble export estable (sha/lineage idénticos).

## 6. Matriz campo por campo (estado final)

Capa responsable entre paréntesis. «EXACT» = copia verbatim sin derivación.

| Campo | Antes 16A | Después 16B |
|---|---|---|
| mission_id | null (F6) | EXACT ← fila (row→export wiring) |
| name | null (F6) | EXACT ← fila (ExportPanel) |
| schema_version | "1.0" EXACT | EXACT |
| created_at | null | EXACT ← fila/engine |
| mission_type | EXACT | EXACT |
| waypoints[] lat/lon/alt/heading | EXACT | EXACT |
| waypoints[].speed_mps | null → default 0.0 (pérdida silenciosa) | EXACT ← engine recommendation |
| waypoints[].curve_size_m | 0 pese a AUTO (H2) | EXACT ← pcs/radius (builder) |
| waypoints[].action_type | −1 (H5) | −1 — correcto por diseño (plan TIME global) |
| parameters.altitude_mode | corrupto 'vertex'/'photo' (H3) | normativo takeoff/ground |
| parameters overlaps/speed/agl | EXACT | EXACT |
| capture_plan | null (H1) | RICO: mode/scientific/commercial/spacing/status EXACT |
| metrics.* | EXACT | EXACT (DISTANCE sigue NOT_PRODUCIBLE_BY_CURRENT_WEB_BUILDER) |
| turn_radius_result | EXACT pero sin efecto (H2) | EXACT + efectivo en waypoints |
| turn_plan | null | EXACT ← builder |
| drone_profile/camera_profile | null (F6/H4) | EXACT ← filas reales |
| geometry / flight_lines | EXACT opaco | EXACT opaco (sin interpretación en Flight) |
| envelope sha256/lineage/version | estables | estables (doble export idéntica verificada) |

## 7. Deuda para 16C (propuestas, no implementadas)

- **F9**: validación de coordenadas/lineage en el reader (hoy acepta lat=999, lineage vacío).
- **F10**: consumir `metrics.total_distance_m` en Flight (hoy haversine-derived).
- **F11**: clasificación de integridad por tipo de error (hoy substring).
- **NONE capture**: propuesta de representación normativa dedicada (hoy ausencia de bloques); requiere decisión de contrato.
- **DISTANCE capture**: no producible por el builder Web actual.
- Política de versiones SUPPORTED/SUPPORTED_WITH_WARNINGS/UNSUPPORTED_NEWER_VERSION (propuesta 16A).

## 8. Cambios por archivo

**Backend**
- `app/schemas/schemas.py`: `umm: Optional[dict]` en `GridResponse`/`CorridorResponse` (aditivo).
- `app/api/v1/endpoints.py`: `_build_normative_umm` (única construcción normativa), asignación en `/planning/grid` y `/planning/corridor`, `_strip_nulls` + `exclude_none=True` en inyección `m2d_umm_payload`.
- `app/modules/mission/validation.py`: `_normative_source` (unwrap umm, identidad row-wins), `_WP_MODE_TO_ALTITUDE`, fix H3.

**Flight (Android/KMP)**
- `mobile/m2d-core/.../MissionDocument.kt`: `objOrNull` tolerante a `JsonNull` para `parameters`/`capture_plan`/`capture_interval`.
- `mobile/flight-android/.../library/MissionSummary.kt`, `MissionDetail.kt`: lecturas de bloques opcionales tolerantes a null.

**Frontend**
- `frontend/src/modules/export/ExportPanel.tsx`: `name: mission.name` junto a `mission_id` en el body de export `.m2d`.

**Tests**
- Nuevo `backend/tests/test_umm_contract_16b.py` (14): UMM normativo grid/corridor, capture plan completo, perfiles reales, curvas vs pcs, modos de altitud (4 combinaciones), pipeline completo save→reopen→export null-free, estabilidad doble export, identidad row-wins, legacy flat.
- Actualizados: `test_universal_mission.py` (pin H3 corregido), `test_export_m2d.py` (roundtrip bajo política null-free).
- Nueva suite móvil `WebInterop16bTest.kt` (24, ×2 variantes): verbatim VALID, library names/provenance, retrocompatibilidad legacy (2 tests), paridad campo a campo (speed/curva incluidos), capture TIME rico, turns AUTO efectivos, perfiles/name reales, H5 reclasificado, F10 documentado, preflight/fly PREPARED, store/map, round-trip writer, negatives contractuales, NONE/DISTANCE sintéticos.
- Eliminada `WebInterop16aTest.kt` (sustituida; hallazgos documentados aquí y en doc 16A).

## 9. Gates

| Gate | Resultado |
|---|---|
| backend pytest | **376 passed** (362 previos + 14 nuevos) |
| backend ruff | limpio en archivos nuevos/modificados (preexistentes fuera de alcance) |
| frontend vitest | 98 passed |
| frontend typecheck + build | OK |
| `:m2d-core:jvmTest` (--rerun-tasks) | BUILD SUCCESSFUL |
| `:flight-android:testSimDebugUnitTest` | BUILD SUCCESSFUL |
| `:flight-android:testDjiV4DebugUnitTest` | BUILD SUCCESSFUL (24/24 WebInterop16bTest en ambas variantes) |

## 10. Criterio de aceptación 16A → 16B

> *«M2dReader.read(webExport) produce MissionDocument sin excepción, integrity=VALID para TODOS los fixtures válidos»*

**Cumplido en bytes verbatim** para F1/F2/F3/F5 (antes: 0/4; ahora: 4/4), más el fixture legacy pre-fix (interpretable con semántica fallback documentada).
