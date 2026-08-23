# Fase 16D - Certificación Web ↔ Flight y Congelamiento de Contrato (.m2d v1)

**Estado:** certificada. Sin commit (pendiente de revisión).
**Predecesoras:** `phase-16a-web-flight-interoperability-audit.md`, `phase-16b-web-umm-contract-repair.md`, `phase-16c-capture-contract-coverage.md`.
**Alcance:** certificación E2E de la matriz completa Web → `.m2d` → Flight ejecutada por el pipeline REAL, verificación final de invariantes de contrato, auditoría de fuentes de verdad, congelamiento documentado del formato `.m2d` versión 1 y gates completos (incluyendo por primera vez los assemblies APK). **Sin cambios funcionales**: ninguna línea de producción se tocó en 16D.

---

## 1. Qué es y qué no es esta fase

- **Es:** un acto de verificación. La misma cadena que ejercitan las suites (`planner → save API → reopen → export ×2` contra el backend real; lectura + preflight + library + preflight READY lado Flight) se re-ejecutó como certificación independiente con barridos de invariantes que ninguna suite individual cubría de extremo a extremo.
- **No es:** nuevas funcionalidades, refactor cosmético, DJI/Virtual Stick/13C-D, movimiento físico, V5/MissionEngine real, cambios de DB ni segundo encoder `.m2d`. Todo eso quedó explícitamente fuera de alcance.

## 2. Metodología

Harness de certificación ejecutado fuera del repo (SQLite aislado temporal; la DB runtime nunca se tocó), con overrides de dependencias idénticos a las suites existentes:

```
POST /api/v1/planning/{grid|corridor}          → respuesta engine E
POST /api/v1/projects                          → proyecto
POST /api/v1/projects/{pid}/missions           → fila persistida {…E, umm:{…}}
GET  /api/v1/missions/{id}                     → reopen (row-wins unwrap)
POST /api/v1/export/umm/m2d  (×2)              → envelope .m2d e1, e2
```

Sobre cada export se verificaron los invariantes de la sección 4; sobre cada escenario con fixture comprometido, la paridad cross-run de la sección 5.

## 3. Matriz certificada (7/7 OK)

| # | Escenario | Pipeline | WPs | Capture | Paridad vs fixture |
|---|---|---|---|---|---|
| 1 | AREA_GRID + TIME | grid→save→reopen→export×2 | 140 | TIME (ci 3.648/3, spacing 24.648) | F1 ✓ |
| 2 | LINEAR_CORRIDOR + TIME | corridor→… | 9 | TIME (6.85 m/s, spacing 20.54) | F2 ✓ |
| 3 | AREA_GRID + NONE | grid(capture_mode=NONE)→… | 140 | NONE bare `{mode,status}` | F6 ✓ |
| 4 | LINEAR_CORRIDOR + DISTANCE | corridor(DISTANCE)→… | 9 | DISTANCE spacing 24.976 = engine | F7 ✓ |
| 5 | CORRIDOR AUTO turns | corridor w80/80 turn_radius AUTO | 12 | TIME + radius 13.021057521235083 pcs aplicados | F5 ✓ |
| 6 | Grid SIN cámara | grid sin camera_id | 140 | TIME (supuestos engine documentados) | F3 ✓ |
| 7 | Legacy pre-fix | presencia + shape | — | nulls intactos | Legacy_flat_nulls ✓ (consumo certificado por suites móviles) |

## 4. Invariantes de contrato verificados en cada export

1. **Identidad:** `format="M2D"`, `format_version="1.0"`; `mission.version == 1` siempre desde Web; `parent_version == null` en v1; `producer == "MAP2DRONE_WEB"`; `mission.lineage_id == payload.mission_id` (ancla) y no vacío.
2. **Estabilidad doble export:** mismo body → `sha256`, `lineage_id`, `version` y payload byte-idénticos entre e1 y e2.
3. **Null-free:** cero `null` en cualquier profundidad del payload (política 16B).
4. **Geometría verbatim:** cada waypoint del export coincide 1:1 con la respuesta engine (lat/lon redondeadas a 1e-9, altitude, heading) — Flight nunca recalcula.
5. **Capture plan por modo:** TIME → `scientific==ideal`, `commercial==recommended>0`, `spacing==actual`, `status==VALID`; DISTANCE → `photo_spacing_m == capture_interval.required_photo_spacing_m` (cálculo único); NONE → bloque bare `{mode,status}` sin campos de trigger; `parameters.capture_mode` refleja el pedido.
6. **Turnos:** modo AUTO → `turn_radius_result.radius_m > 0`, `turn_plan.radius_m` espejo exacto, y `curve_size_m` de cada waypoint == valor exacto de `per_waypoint_curve_size[idx]`.
7. **Altitud normativa:** `parameters.altitude_mode == "takeoff"`.
8. **Métricas persistidas:** `metrics.total_distance_m == engine.total_distance` (verbatim), `gsd_cm`, `photo_count`.
9. **Perfiles reales:** `drone_profile.name == "Phantom 4 RTK"`; `camera_profile.sensor_width_mm == 13.2` cuando hay cámara (ausencia contractual válida sin cámara).

## 5. Paridad cross-run contra fixtures comprometidos

Los fixtures `F1/F2/F3/F5/F6/F7` fueron generados en fases previas por ejecuciones independientes del pipeline. La certificación replicó sus request bodies EXACTOS (misma geometría, altitudes, overlaps, cámara `cam-audit-20mp`, dron `dji-p4rtk`) y comparó:

- secuencia completa de waypoints (lat/lon 1e-12, altitude/heading/speed/curve_size 1e-9),
- modo de captura y valores clave del plan (intervalos científico/comercial, spacings),
- métrica `total_distance_m`,
- tabla completa `per_waypoint_curve_size`.

**Resultado: reproducible al dígito en todos los casos.** Los bytes normativos son estables entre runs independientes del pipeline; solo difieren campos de identidad (mission_id/name/timestamps), que es exactamente lo que el contrato declara variable.

## 6. Barrido negativo final (9/9 OK)

| Caso | Resultado |
|---|---|
| TIME `scientific_interval_s ≤ 0` | 400 «must be > 0» |
| TIME sin intervalo | 400 «requires …» |
| DISTANCE `photo_spacing_m = 0` | 400 «must be > 0» |
| DISTANCE sin spacing | 400 «requires photo_spacing_m» |
| Plan ausente (legacy) | 200 aceptado |
| `{mode:"NONE"}` explícito | 200 aceptado |
| `capture_mode:"SIDEBAR"` en planning | 422 (Literal) |
| Coordenada fuera de rango | exportable; el lector Flight rechaza tipado («latitude out of range») — certificado por `WebInterop16cTest` |
| Lineage vacío | consumidor rechaza tipado `M2dInvalidKind.EMPTY_LINEAGE` — certificado por `WebInterop16cTest` |

## 7. Auditoría de fuentes de verdad (evidencia grep)

| Fuente de verdad | Evidencia |
|---|---|
| Único encoder `.m2d` backend | `build_m2d_envelope`/`new_mission_version` definidos SOLO en `app/modules/export/m2d.py`; únicos usos productivos: `endpoints.py` (export) y `readiness.py` (validador, no construye). Ningún otro módulo produce envelopes |
| Flight no recalcula fotogrametría | GSD aparece SOLO como lectura de `payload.metrics.gsd_cm` en `MissionSummary.kt`, `MissionDetail.kt`, UI (`formatGsd`). Cero cálculos de overlap/spacing/gsd en `src/main` |
| Distancia única fuente | `m2d-core MissionDocument.kt`: «Engine metric copied verbatim from metrics.total_distance_m»; `haversineMeters` existe solo como fallback de navegación documentado (sin métrica) |
| DISTANCE reutiliza el Capture Interval Engine | `builder._capture_plan_from_block` copia `required_photo_spacing_m` verbatim; no existe segundo cálculo (16C, re-verificado) |
| Writer móvil fuera de producción | `M2dWriter.*` referenciado SOLO desde tests (round-trip/versionado preparado, sin ruta main que escriba `.m2d`) |

## 8. Congelamiento del contrato `.m2d` v1

Clasificación de cada campo del formato tal como queda **congelado** tras 16D:

### 8.1 Envelope

| Campo | Clasificación | Semántica congelada |
|---|---|---|
| `format` | REQUIRED | literal `"M2D"` |
| `format_version` | REQUIRED | literal `"1.0"` (v1 = estado actual) |
| `mission.lineage_id` | REQUIRED | ancla de identidad; == `payload.mission_id`; inmutable entre versiones |
| `mission.version` | REQUIRED | entero ≥ 1; Web emite siempre 1 |
| `mission.parent_version` | REQUIRED | `null` en v1; `version−1` en sucesivas (solo Flight writer) |
| `mission.producer` | REQUIRED | `"MAP2DRONE_WEB"` o `"MAP2DRONE_FLIGHT"` |
| `mission.created_at` / `modified_at` / `modification_reason` | OPTIONAL | derivados de payload si existen; `modified_*` solo en versiones sucesivas |
| `payload` | REQUIRED | UMM normativo completo (8.2) |
| `sha256` | REQUIRED | SHA-256 hex del payload canónico JSON; NUNCA cubre envelope/identidad |

### 8.2 Payload normativo

| Campo | Clasificación | Semántica congelada |
|---|---|---|
| `waypoints[]` (lat, lon, altitude_m, heading_deg, speed_mps, curve_size_m) | REQUIRED | copia verbatim del engine; jamás recalculada por consumidores |
| `parameters.*` (capture_mode, altitude_mode, overlaps, etc.) | REQUIRED | decisiones del usuario + contexto del plan |
| `capture_interval` | REQUIRED* | fuente ÚNICA de fotogrametría (*si hay cámara y modo TIME/DISTANCE) |
| `capture_plan` | REQUIRED* | bloque normativo `{mode∈TIME,DISTANCE,NONE,…}`; *su AUSENCIA total es LEGACY_COMPATIBILITY |
| `turn_radius_result.per_waypoint_curve_size` | OPTIONAL | solo misiones curvas; valores aplicados 1:1 a `curve_size_m` |
| `turn_plan` | OPTIONAL | espejo del resultado engine cuando hay curvas |
| `drone_profile` / `camera_profile` | OPTIONAL | bloques reales de filas DB; pueden faltar (nunca null internamente) |
| `metrics.total_distance_m` / `gsd_cm` / `photo_count` / `estimated_time_sec` | REQUIRED | persistidos verbatim del engine |

### 8.3 Derivados de visualización (consumidores)

| Valor | Clasificación | Regla |
|---|---|---|
| `MissionDocument.totalDistanceMeters` fallback haversine | DERIVED_DISPLAY_ONLY | solo navegación/UI cuando falta la métrica; nunca sobrescribe `metricsTotalDistanceMeters` |
| GSD formateado en UI | DERIVED_DISPLAY_ONLY | lectura de `metrics.gsd_cm` |
| Nombres library (drone/cámara/misión) | DERIVED_DISPLAY_ONLY | de perfiles/nombre row-wins |

### 8.4 Semántica legacy congelada

`Legacy_flat_nulls.m2d` define el piso de compatibilidad pre-fix: `capture_plan=null`, perfiles null, speeds null→`0.0`, velocidad misión `6.85`, intervalo comercial fallback `3 s`, nombre fallback `"Mission"`. Estos defaults están pinneados por suites y **no se promueven nunca a semántica normativa** cuando el bloque normativo existe.

## 9. Gates frescos completos

| Gate | Resultado |
|---|---|
| backend pytest | **397 passed** (67.16 s) |
| backend ruff | limpio en archivos 16B–16D (preexistentes fuera de alcance: E501×14/F401 `test_persistent_mission.py`, F401 `test_export_m2d_15d.py`) |
| frontend vitest | **98 passed** (5 files) |
| frontend typecheck + build | OK (build 17.63 s) |
| `:m2d-core:jvmTest --rerun-tasks` | BUILD SUCCESSFUL — 40 tests XML, 0 fallos |
| `:flight-android:testSimDebugUnitTest` | 332 tests acumulados sim+djiV4, **0 fallos, 0 errores** (WebInterop16bTest 22 ×2 variantes, WebInterop16cTest 14 ×2) |
| `:flight-android:testDjiV4DebugUnitTest` | ídem |
| `:flight-android:assembleSimDebug` | ✓ `flight-android-sim-debug.apk` (8.6 MB) — primer assembly certificado |
| `:flight-android:assembleDjiV4Debug` | ✓ `flight-android-djiV4-debug.apk` (146.4 MB) — primer assembly certificado |

Cadena combinada Gradle: **143 tareas ejecutadas**, BUILD SUCCESSFUL en 6 m 33 s.

## 10. Auditoría Git / seguridad / artefactos

- **Modificados (14):** 12 de código (backend endpoints/builder/validation/schemas, 2 suites pytest actualizadas, ExportPanel.tsx, 5 Kotlin) + 2 artefactos runtime (`backend/map2drone.db`, `frontend/tsconfig.tsbuildinfo`) — modificados por ejecutar gates; se reportan, no se revierten.
- **Nuevos (untracked):** docs 16A/16B/16C (+ este doc 16D), `test_umm_contract_16b.py`, `test_capture_contract_16c.py`, `WebInterop16bTest.kt`, `WebInterop16cTest.kt`, `src/test/resources/fixtures16a/` con **exactamente los 7 fixtures intencionales** (JSON legibles, 12–17 KB c/u). Sin binarios inesperados.
- **Escaneo de secretos:** 0 coincidencias (patrones password/api_key/AKIA…/PRIVATE KEY/secret) sobre todos los archivos modificados+untracked.
- **APKs generados** bajo `build/outputs/apk` — ignorados por git, no versionables.

## 11. Veredicto

Matriz E2E real: **7/7** · invariantes de contrato: **todas** · paridad cross-run vs fixtures comprometidos: **exacta** · barrido negativo: **9/9** · fuentes de verdad: **auditoría limpia, un solo encoder, cero recálculos** · gates completos incluidos assemblies: **verdes**.

**WEB_TO_FLIGHT_M2D_INTEROPERABILITY = CERTIFIED**

El contrato `.m2d` v1 queda congelado según la sección 8. Cualquier evolución futura (v1.x aditivo o v2) debe partir de esta tabla de clasificación y mantener la paridad productor/consumidor aquí certificada.
