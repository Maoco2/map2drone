# Fase 16A — Web ↔ Flight Interoperability Audit

**Estado:** AUDITORÍA COMPLETA — sin fixes, sin commit.
**Baselines:** Web `1327771` · Flight `58d96c2`
**Alcance:** Web Mission → Saved UMM → M2dExporter → `.m2d` → M2dReader (m2d-core) → MissionDocument → Mission Library → Mission Detail / Preflight / Fly.
**Regla de oro:** la auditoría representa exclusivamente capacidades realmente producidas por el pipeline Web actual. Nada fue construido a mano como sustituto del pipeline (salvo los casos negativos, claramente identificados como tests unitarios).

---

## 1. Arquitectura E2E real (tal como funciona hoy)

```
Web (frontend)                          Backend                                Flight Android
────────────────                        ─────────────────────────────────────   ──────────────────────────────
Generate: POST /planning/grid|corridor  → GridResponse/CorridorResponse (flat)
Save Mission (useSaveMission.ts):       → POST /projects/{pid}/missions
    grid_result_json = JSON.stringify(     Mission.grid_result_json = engine
      engine response VERBATIM)            response verbatim  ← ÚNICO blob persistido
Export (ExportPanel/exportMission.ts):
    parsePersistedUmm = JSON.parse(
      mission.grid_result_json)
    POST /export/umm/m2d                → parse_mission_blob(flat) → UMM
      body {mission:{...umm,               (validation.py; bloques ricos ausentes
        mission_id: lineage_id}}            quedan en null)
                                         → M2dExporter.wrap(payload=model_dump)
                                         → .m2d (M2D/1.0, sha256 canónico)
                                                                              FileSystemMissionLibraryRepository
                                                                                .import(raw) → M2dReader.read
                                                                                → MissionDocument.fromEnvelope
                                                                              → Library → Detail → Preflight → Fly
```

Hallazgo estructural clave: **el UMM "persistido" es en realidad la respuesta cruda del engine**, no el `build_universal_mission()` enriquecido. Esa función solo se usa en tests; el endpoint HTTP nunca la invoca. Todo lo que dependa del builder enriquecido (capture_plan, turn_plan, perfiles, name) no existe en el flujo real.

## 2. Fixtures reales utilizados

Generados con DB SQLite temporal aislada (`get_db` + `get_current_user_id` overriden), cámara/drone sembrados, flujo 100 % HTTP:

planner → Save Mission API → reopen (`GET /missions/{id}`) → `/export/umm/m2d` ×2.

| Fixture | Misión | Captura | Waypoints | Notas |
|---|---|---|---|---|
| `F1_area_grid_time.m2d` | AREA_GRID | TIME (interval 3 s, status VALID) | 140 | cámara presente |
| `F2_corridor_time.m2d` | LINEAR_CORRIDOR | TIME (3 s) | 9 | geometry + centerline presentes |
| `F3_area_grid_nocamera.m2d` | AREA_GRID sin cámara | **TIME igualmente** | 140 | planner emite interval aunque no haya cámara |
| `F5_corridor_curved.m2d` | LINEAR_CORRIDOR + `turn_radius AUTO` | TIME (3 s) | 12 | radius_m=13.0211, turn_count=6, pcs=6 |

Copias en: `Temp/opencode/fixtures16a/` (con `.umm.json`) y `mobile/flight-android/src/test/resources/fixtures16a/`.

**Casos NO generables por el pipeline actual (documentados, no inventados):**

- **DISTANCE capture** → `NOT_PRODUCIBLE_BY_CURRENT_WEB_BUILDER`. El contrato UMM sí soporta `CaptureMode.DISTANCE` (models.py:176) y el reader Android también (`"DISTANCE" -> CaptureMode.DISTANCE`, MissionDocument.kt:128). El LCHM exporter serializa `photo_capture {mode DISTANCE, distance_interval_m}`, pero eso es una opción de export, **no** un capture plan de misión. Capas separadas: CaptureIntervalEngine ≠ UMM capture_plan ≠ LCHM photo_capture ≠ MissionDocument.
- **AREA_GRID/LINEAR_CORRIDOR + NONE** → `NOT_PRODUCIBLE`: compute_grid/corridor siempre adjunta `capture_interval` incluso sin `camera_id` (F3 salió con interval 3 s VALID).
- **Corredor + NONE** → idem.

### Validación de envelope (los 4 fixtures)

| Verificación | Resultado |
|---|---|
| `format` | `M2D` exacto ✓ |
| `format_version` | `"1.0"` ✓ |
| `lineage_id` / `version` / `parent_version` | UUID estable / `1` / `null` ✓ |
| `producer` | `MAP2DRONE_WEB` ✓ |
| `sha256` | SHA-256 sobre payload canónico ✓ |
| Doble export de la misma misión guardada | `sha256` idéntico y `lineage_id` idéntico ✓ (estable) |

## 3. Hallazgos (tabla final)

| # | Hallazgo | Capa responsable | Severidad | Clasificación | Candidato |
|---|---|---|---|---|---|
| H1 | **Todo `.m2d` real de Web queda INVALID en Flight**: el payload lleva `null`s explícitos (`capture_plan`, `turn_plan`, `drone_profile`, `camera_profile`, `geometry`(grid), `name`, y por waypoint `speed_mps`, `gimbal_*`, etc.) y `MissionDocument.parse` hace `root["capture_plan"]?.jsonObject` → lanza `Element JsonNull is not a JsonObject`. Reader valida checksum OK pero la interpretación falla → library guarda `integrity=INVALID`, `waypointCount=0`, `name=""`. | FLIGHT READER (m2d-core `MissionDocument.kt:88/125`; también `parameters`/`capture_interval` si fueran null) | **CRÍTICA** | BUG | 16B |
| H2 | **Curvas perdidas**: `turn_radius_result` (AUTO, radius 13.02 m, 6 turns, `per_waypoint_curve_size`×6) viaja intacto en el payload, pero ningún waypoint lleva `curve_size_m>0` (todos 0.0). `builder._apply_curve_sizes` existe pero no corre en el path API (se persiste la respuesta cruda). Flight solo lee `curve_size_m` por waypoint → misión recta silenciosa pese al plan AUTO. | WEB BUILDER (save/export pipeline) | ALTA | NOT_PRODUCIBLE (aplicación de curvas) + MISSING_FLIGHT (lectura de `turn_radius_result.per_waypoint_curve_size`) | 16B |
| H3 | `parameters.altitude_mode` corrupto semánticamente: `validation.py:117` usa `data.get("waypoint_mode")` como altitude_mode → `'vertex'`/`'photo'` en vez de `'takeoff'` (correcto en `altitude_reference`). | WEB EXPORTER (parse_mission_blob) | MEDIA | BUG | 16B |
| H4 | Bloques ricos nulos en export real: `capture_plan=null` (aunque `capture_interval` completo viaja), `turn_plan=null` (aunque `turn_radius_result` viaja), perfiles null → nombres de drone/cámara vacíos en Detail. | WEB BUILDER (build_universal_mission fuera del path API) | MEDIA | MISSING_WEB | 16B |
| H5 | Photo triggers ausentes: waypoints con `action_type=-1`, sin marcas de foto; `metrics.photo_count=10290` y `photo_points[140]` viajan aparte. Flight cuenta fotos por `action_type==1`/`capture_enabled=="true"` → 0 fotos. | WEB BUILDER (engine no marca acciones en waypoints) | MEDIA | MISSING_WEB (en waypoint) | 16B |
| F6a | `name=null` en payload → document cae a literal `"Mission"`; library muestra nombre vacío para imports reales. Filename `Project_Mission_vN.m2d` es lo único identificativo. | WEB BUILDER (blob sin name) | BAJA-MEDIA | MISSING_WEB | 16B |
| F6b | `parameters.altitude_m=0.0`, `overlap_frontal/lateral=0.0`, `drone_id/camera_id=null` en el UMM exportado (GridResponse no trae esas claves; el parser las defaultea). Valores reales viven en waypoints/metrics/capture_interval. | WEB BUILDER | MEDIA | TRANSFORMED_BY_CONTRACT (pérdida en parameters) | 16B |
| F7 | **DISTANCE capture**: contrato UMM lo define; builder Web no puede producirlo; Flight reader lo interpreta correctamente cuando existe (test dedicado con `mode=DISTANCE, photo_spacing_m=20.5`). | WEB BUILDER | MEDIA | NOT_PRODUCIBLE (formato soportado, flujo incapaz) | 16B/16C |
| F8 | NONE capture: hoy no producible (F3); el reader lo preserva correctamente y **no deriva** TIME/DISTANCE (test sintético: `capture_interval` ausente → `CaptureMode.NONE`, interval null). | WEB BUILDER (producción) / FLIGHT READER OK | MEDIA | NOT_PRODUCIBLE | 16B |
| F9 | Sin validación de rangos en reader: waypoint `latitude=999` aceptado (re-firmado); `lineage_id=""` aceptado; payload sin `waypoints` queda VALID en reader (defensa solo en Preflight `waypoints` check). | FLIGHT READER | BAJA | BUG (aceptación laxa por diseño actual) | 16B opcional |
| F10 | Distancia/tiempo mostrados en Flight son derivados (haversine Σ segmentos; duration=d/speed), no `metrics.total_distance_m` (F2: difieren). Legítimo para navegación, número distinto al de Web. | FLIGHT APP (presentación) | BAJA | TRANSFORMED_BY_CONTRACT | 16C (mostrar métrica del payload también) |
| F11 | Clasificación de integridad por substring del reason (`classifyInvalidReason`) — acoplamiento frágil a textos del reader. | FLIGHT APP | BAJA | SEMANTICALLY_EQUIVALENT (frágil) | 16C |

## 4. Matriz campo por campo (Web UMM ↔ `.m2d` ↔ MissionDocument)

Clases: EXACT / SEMANTICALLY_EQUIVALENT / TRANSFORMED_BY_CONTRACT / MISSING_WEB / MISSING_FLIGHT / NOT_PRODUCIBLE / BUG. Responsable: FORMAT CONTRACT (definición), WEB BUILDER (producción real), EXPORTER (serialización), FLIGHT READER (lectura).

### Identidad

| Campo | Web UMM (real) | `.m2d` | Flight | Clase | Responsable |
|---|---|---|---|---|---|
| mission id (`payload.mission_id`) | inyectado = lineage_id | presente | ancla lineage (writer) | EXACT | CONTRACT/EXPORTER/READER |
| lineage_id | envelope | envelope | `doc.lineageId` | EXACT | todos |
| version / parent_version | 1 / null | 1 / null | doc.missionVersion | EXACT | todos |
| mission_type | `grid`/`linear_corridor` | ídem | string verbatim (`doc.missionType`) | EXACT | todos |
| name | **null** | null | `"Mission"` fallback; library `""` | MISSING_WEB→BUG menor | WEB BUILDER |

### Geometría

| Campo | Web | Flight | Clase |
|---|---|---|---|
| waypoint count / lat / lon | engine verbatim | copia byte-a-byte (test) | EXACT |
| altitude (`altitude_m`) | por wp (120/100) | `altitudeMslMeters` verbatim | EXACT |
| headings (`heading_deg`) | por wp | verbatim | EXACT |
| speed por wp | **null** | default 0.0 | MISSING_WEB (por-wp) |
| flight lines (`flight_lines_geojson`) | presente | no interpretada (opaca) | MISSING_FLIGHT |
| polygon / centerline (corridor `geometry.*`) | presente | no interpretadas | MISSING_FLIGHT |
| home | no existe en UMM real | primer waypoint como home | SEMANTICALLY_EQUIVALENT |
| photo_points | presente (140/9/12) | no interpretado | MISSING_FLIGHT |

### Vuelo

| Campo | Web | Flight | Clase |
|---|---|---|---|
| speed misión | `parameters.speed_ms` (8.22/6.85) | `doc.speedMps` (fallback chain speed_ms→recommended→wp) | EXACT |
| altitude_mode | `'vertex'/'photo'` (corrupto) + `altitude_reference='takeoff'` | no leído | BUG (H3) + MISSING_FLIGHT |
| mission altitude (`parameters.altitude_m`) | 0.0 (hueco) | usa primer wp | MISSING_WEB (parameters) |
| segments | `[]` | derivados haversine para navegación | TRANSFORMED_BY_CONTRACT (solo display/navegación) |

### Fotogrametría

| Campo | Web | Flight | Clase |
|---|---|---|---|
| GSD | `metrics.gsd_cm` (3.2864/2.7386) | leído verbatim (Summary/Detail) — sin recálculo | EXACT |
| overlap front/side | `parameters.overlap_*=0.0` huecos; reales no exportados | no leídos | MISSING_WEB + MISSING_FLIGHT |
| line spacing | `metrics.line_spacing_m` | no leído | MISSING_FLIGHT |
| capture spacing | `capture_interval.actual_photo_spacing_m` (~29.97/24.98); rich `capture_plan.photo_spacing_m`=null | `capturePlan.spacingMeters` solo desde capture_plan → **null** en real | MISSING_WEB (rich block) |
| capture plan científico/comercial | `capture_interval.ideal/recommended_interval_s` (3.0/3) | legacy fallback: solo `recommended_interval_s` → TIME/3 s | SEMANTICALLY_EQUIVALENT (pierde scientific/status) |
| modo TIME | producido | interpretado | EXACT |
| modo DISTANCE | no producido | soportado (test) | NOT_PRODUCIBLE (Web) |
| modo NONE | no producido (F3) | preservado sin derivar (test) | NOT_PRODUCIBLE (Web) |

### Turns

| Campo | Web | Flight | Clase |
|---|---|---|---|
| turn plan rico | `turn_radius_result` completo viaja; `turn_plan`=null | no leído | MISSING_FLIGHT (+H4) |
| radius / mode | dentro de `turn_radius_result` (13.02/AUTO) | no leído | MISSING_FLIGHT |
| curve_size por waypoint | **0.0 en todos** (H2) | `turnRadiusMeters` verbatim → 0 | BUG (H2, WEB BUILDER) |

### Perfiles

| Campo | Web | Flight | Clase |
|---|---|---|---|
| drone_profile / camera_profile | **null** (H4) | nombres null → UI "-" | MISSING_WEB |
| capabilities/settings | no existen en UMM real | n/a | n/a |

### Métricas

| Campo | Web | Flight | Clase |
|---|---|---|---|
| total distance | `metrics.total_distance_m` | haversine derivado (distinto) | TRANSFORMED_BY_CONTRACT (F10) |
| estimated time | `metrics.estimated_time_sec` | d/speed derivado | TRANSFORMED_BY_CONTRACT |
| waypoint/photo count | metrics | wps reales / fotos por triggers (=0, H5) | EXACT / MISSING_WEB(H5) |
| battery estimate | `battery_count` (27/2/3) | no leído | MISSING_FLIGHT |

## 5. Cero recálculo

**Flight NO recalcula** (evidencia código + tests):

- GSD → verbatim de `metrics.gsd_cm` (`MissionSummary.kt:40`, `MissionDetail.kt:35`; `FlightTelemetryBar.kt:20` "GSD comes from the mission (not recomputed)").
- Overlap / capture interval / turn radius → **no existe ninguna función de cálculo fotogramétrico ni de radio** en `m2d-core` ni `flight-android` main sources (grep exhaustivo: solo lecturas).
- Geometría → `MapState.kt:7` y `MissionMap` "no geometry recomputation"; proyección equirectangular puramente presentacional.
- Waypoints → copiados campo a campo sin modificación al importar (test `document copies waypoint fields verbatim`).
- Único cálculo: `Geodesy.haversineMeters` para distancias de navegación/display (`MissionDocument.segmentDistances`) — clasificado F10, no altera datos normativos.

**Web Export NO re-ejecuta planners**: `/export/umm/{fmt}` importa únicamente `adapters/factory/models/mission.models` (grep de imports del módulo export). Cero llamadas a grid/corridor/capture-interval/turn-radius engines durante export. Saved Mission → persisted blob → `parse_mission_blob` → `model_dump` → wrapper. Confirmado además por estabilidad sha/lineage en doble export.

## 6. Round-trip estructural

UMM → `.m2d` → M2dReader → MissionDocument → (M2dWriter) → `.m2d` (tests JVM):

- `writeNewVersion(previous, mismo payload)` → v2, parent=1, **mismo lineage**, **sha256 idéntico** (checksum es sobre payload canónico; el writer recomputa y coincide).
- Re-lectura del serializado → VALID; documento reabierto conserva lineage/140 waypoints.
- `writeInitial(payload)` deriva el **mismo lineage** vía ancla `mission_id`, aunque `created_at` difiera → lineage es estable entre Web y Flight.
- Diferencias legítimas del writer: serializa pretty-print vs compacto del backend (bytes de archivo distintos; checksum canónico idéntico por diseño), `producer` elegido por el llamador, timestamps propios.

## 7. Importación en flight-android (sin hardware DJI)

Suite nueva: `flight-android/src/test/kotlin/com/map2drone/flight/WebInterop16aTest.kt` (19 tests) + fixtures como recursos.

- **Grupo A (bytes verbatim)**: pinnea el hallazgo H1 — envelope VALID, interpretación fallida, library INVALID, Fly bloqueado por integridad. La regla defense-in-depth funcionó: nada llegó a Preflight/START.
- **Grupo B (mismo payload, bloques null retirados SOLO por el harness del test, re-firmado)**: instrumento de auditoría — no es patrón de producción ni hay rama por producer en código productivo. Con él se verificó: integrity VALID; listado (4 entradas, counts correctos); Mission Detail (altitud/TIME/GSD/waypoints); selected mission store round-trip; Preflight `mission`+`waypoints` PASS y `canStart=true` (SimulatorAdapter); Fly PREPARED; geometría visible (9 coordenadas en MapState).

## 8. Casos negativos (comportamiento actual, tests)

| Caso | Resultado actual | Correcto según contrato |
|---|---|---|
| checksum incorrecto | rechazado, `CHECKSUM_ERROR` | ✓ |
| format incorrecto (`M1D`) | rechazado, INVALID | ✓ |
| format_version futuro (`99.0`) | `UNSUPPORTED_VERSION` | ✓ |
| payload incompleto (sin waypoints, sha consistente) | reader VALID, doc 0 wps; defensa en Preflight | parcial (aceptación laxa documentada F9) |
| waypoint inválido (lat 999, re-firmado) | aceptado sin validación | gap F9 |
| lineage vacío (`""`) | aceptado | gap F9 |
| sin camera profile | abre; nombres null | ✓ |
| sin turn plan | abre; radius null | ✓ |
| NONE capture | preservado, sin derivar a TIME/DISTANCE | ✓ |
| DISTANCE en capture_plan rico | interpretado (spacing 20.5 m) | ✓ |

Nunca se corrige en silencio: o se acepta tal cual o se rechaza con razón explícita.

## 9. Compatibilidad schema/version

- Exporter Web: `format_version="1.0"` fijo; `schema_version="1.0"` en payload.
- Reader: igualdad exacta `M2D`/`1.0` (sin rangos/semver); cualquier otra cosa → rechazo tipado.
- Estrategia ante schema futuro de Web: hoy = rechazo duro (probado).

**Política propuesta (NO implementada):**
| Relación | Política |
|---|---|
| versión == soportada | SUPPORTED |
| mismo major, minor mayor | SUPPORTED_WITH_WARNINGS (leer known-keys, avisar unknown blocks) |
| major superior / formato desconocido | UNSUPPORTED_NEWER_VERSION (rechazo explícito, nunca best-effort) |

Requiere que el reason del reader lleve versión legible por máquinas (ver F11).

## 10. Naming y metadata

- `Project_Mission_vN.m2d` (exportMission.ts:19) es **solo filename**: no contamina campos normativos del payload.
- El nombre normativo del payload está **null** (F6a): identidad visible depende 100 % del filename en Web→Flight. El storage interno de Flight usa su propia convención `{lineage}_{version}.m2d`.
- Metadata de archivo (filename) vs payload (normativo): correctly separated; el riesgo es UX, no contrato.

## 11. Riesgos

1. H1 bloquea la interoperabilidad real completa hasta 16B (todo import Web real = INVALID).
2. H2/H4/H5 comparten raíz: el path Save/Export no usa el UMM enriquecido — arreglar H4 probablemente habilite fixes parciales de H2/H5.
3. F9: Flight confía ciegamente en el checksum; coordenadas absurdas pasan hasta Preflight (que solo valida posición del dron, no waypoints).
4. Acoplamiento substring (F11) puede malclasificar razones futuras.
5. Fixtures grandes (F1/F3 ≈150 KB, F5 ≈500 KB) por `photo_points`/`geometry` verbatim: tamaño de archivo crece rápido en misiones densas.

## 12. Plan recomendado

**16B — Fixes de interoperabilidad (orden propuesto):**
1. m2d-core: tolerar JSON nulls en bloques opcionales (`capture_plan`, `capture_interval`, `parameters`; helper `objOrNull`) — desbloquea todo import Web real (H1). Tests Group A migran a VALID.
2. Web: aplicar `_apply_curve_sizes` (o equivalente) en el path save/export y/o hacer que Flight lea `per_waypoint_curve_size` como fallback contractual (H2).
3. Web: corregir `altitude_mode ← waypoint_mode` (H3).
4. Web: decidir y ejecutar UNA ruta única de UMM (usar `build_universal_mission` en el path API o adaptar `parse_mission_blob`) para que capture_plan/turn_plan/perfiles/name viajen poblados (H4, F6a/F6b).
5. Web: marcar photo triggers en waypoints (H5) o definir contracto `photo_points` para Flight.
6. Opcional: validaciones mínimas de rango/lineage en reader (F9) + reasons estructurados (F11) + política de versiones §9.

**16C — Pulido:** exponer métricas del payload junto a las derivadas (F10), tamaño de fixture/payload trimming, UX de nombres.

---

### Gates ejecutados (16A)

| Gate | Resultado |
|---|---|
| Backend pytest | 362 passed |
| `:m2d-core:jvmTest` | BUILD SUCCESSFUL |
| `:flight-android:testSimDebugUnitTest` | BUILD SUCCESSFUL (incluye 19 nuevos tests 16A) |
| `:flight-android:testDjiV4DebugUnitTest` | BUILD SUCCESSFUL |

**Sin commit. Sin cambios en planner engines, optimizer, exporters, m2d-core, Flight UI, DJI, DB schema ni Cloud Sync.** Los únicos archivos añadidos son: esta auditoría, la suite `WebInterop16aTest.kt` y sus fixtures de test.
