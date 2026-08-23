# Fase 16C — Capture Contract Coverage (TIME / DISTANCE / NONE)

**Estado:** implementada y verificada. Sin commit (pendiente de revisión).
**Predecesoras:** `phase-16a-web-flight-interoperability-audit.md`, `phase-16b-web-umm-contract-repair.md`.
**Alcance:** ampliar la cobertura del contrato Web → `.m2d` → Flight a los tres modos de captura, cerrando la deuda F9/F10/F11 de 16B con fixtures generados por el pipeline real.

---

## 1. Soporte Web real por modo

Nuevo campo opcional en `GridRequest`/`CorridorRequest`:

```python
capture_mode: Optional[Literal["TIME", "DISTANCE", "NONE"]] = None
```

| Modo | Generación Web | Fuente del valor | Motor |
|---|---|---|---|
| **TIME** (default) | idéntico a 16B | `scientific_interval_s` = ideal; `commercial_interval_s` = recomendado | Capture Interval Engine (sin cambios) |
| **DISTANCE** | `capture_plan = {mode: DISTANCE, photo_spacing_m: required_photo_spacing_m, status}` | `required_photo_spacing_m` del engine (footprint × (1−overlap)) copiado **verbatim** | El MISMO Capture Interval Engine — no existe segundo cálculo |
| **NONE** | `capture_plan = {mode: NONE, status: NONE}` — plan normativo explícito aunque haya cámara y el engine siga reportando su intervalo | decisión del usuario; sin parámetros de trigger | n/a |

- `parameters.capture_mode` refleja el modo pedido.
- Sin `capture_mode` → comportamiento histórico intacto (regresión pineada).
- `capture_mode=DISTANCE` con espaciado inutilizable del engine (`None`/`≤0`) → `ValueError` → HTTP 400 en planning.
- Valores inválidos del campo (`"SIDEBAR"`, `"time"`, `3`) → 422 por Literal.

## 2. Puerta de contrato lado productor (export)

`_validate_capture_plan` en `/export/umm/{fmt}` — un plan incoherente nunca sale del backend:

- `TIME` exige `scientific_interval_s` o `commercial_interval_s` > 0.
- `DISTANCE` exige `photo_spacing_m` > 0.
- Ningún campo numérico presente puede ser ≤ 0.
- Plan ausente y `{mode: NONE}` son válidos.

Flight sigue siendo consumidor tolerante (nunca recalcula): bloque malformado → se descarta; modo desconocido → `CaptureMode.NONE`; nada se inventa desde bloques legacy cuando el bloque normativo existe.

## 3. Cierre de deuda 16B

### F9 — validación tipada en el lector (m2d-core)
- Waypoint sin `latitude`/`longitude` → rechazo («waypoint N missing …»); antes default silencioso (0,0).
- Latitud fuera de `[−90, 90]` / longitud fuera de `[−180, 180]` → rechazo tipado; los límites siguen siendo legales.
- `lineage_id` vacío → `M2dReadResult.Invalid(kind=EMPTY_LINEAGE)` en `M2dReader`.

### F10 — distancia persistida es autoritativa
- `MissionDocument.metricsTotalDistanceMeters` ← `metrics.total_distance_m` verbatim.
- `totalDistanceMeters` = métrica si existe; haversine SOLO como fallback legacy (payloads sin metrics).
- Summary/Detail/Preflight/Fly consumen la propiedad — cero cambios de UI necesarios.

### F11 — clasificación de integridad por tipo
- `M2dReadResult.Invalid` lleva `kind: M2dInvalidKind` (`PARSE_ERROR`, `FORMAT_MISMATCH`, `UNSUPPORTED_VERSION`, `BAD_MISSION_VERSION`, `EMPTY_LINEAGE`, `CHECKSUM_MISMATCH`).
- `classifyIntegrity` mapea kind→integridad exhaustivamente; eliminado el matching por substrings.

### Coherencia NONE/DISTANCE en el parser
El bloque normativo `capture_plan` es autoritativo cuando existe: `NONE` explícito **jamás** se promueve a TIME desde el bloque legacy `capture_interval`; modo inválido queda en `NONE` sin inventar semántica. El fallback legacy solo aplica cuando NO hay bloque normativo.

## 4. Fixtures nuevos (pipeline real)

Generados con el mismo wiring que 16B (planner → Save Mission API → reopen → export doble con identidad de fila), SQLite aislado:

| Fixture | Modo | WPs | Verificación clave |
|---|---|---|---|
| `F6_area_grid_none.m2d` | NONE | 140 | `capture_plan={mode:NONE,status:NONE}`, null-free, sha/lineage estables, `photo_count=10290` del engine viaja verbatim (el plan gobierna el disparo) |
| `F7_corridor_distance.m2d` | DISTANCE | 9 | `photo_spacing_m=24.976` == `required_photo_spacing_m` EXACTO, null-free, estable |

F1–F5 y `Legacy_flat_nulls.m2d` permanecen intactos (compatibilidad verificada).

## 5. Verificación de cadena completa (por modo)

Para TIME (F1/F2 + tests backend), DISTANCE (F7) y NONE (F6):

1. **Generación Web** — `/planning/grid|corridor` con/sin `capture_mode`.
2. **Save** — `POST /projects/{pid}/missions` persiste blob+umm verbatim.
3. **Reopen** — `GET /missions/{id}`; `_normative_source` resuelve el umm anidado.
4. **Export** — `/export/umm/m2d` null-free; **doble export**: `sha256`, `lineage_id` y `version=1` idénticos sin cambios.
5. **Lectura m2d-core** — apertura verbatim OK; plan interpretado sin derivación.
6. **Summary/Detail** — `captureMode` "TIME"/"DISTANCE"/"NONE"; spacing/interval expuestos tal cual; perfiles/nombres reales.
7. **Preflight** — `canStart=true`, checks mission/waypoints PASS en los tres modos; Fly PREPARED.

Comprobaciones explícitas pedidas:
- **NONE no genera triggers fotográficos**: `waypoints.none { isPhotoTrigger }` sobre bytes reales ✓.
- **DISTANCE conserva exactamente la distancia persistida**: `payload.capture_plan.photo_spacing_m == doc.capturePlan.spacingMeters` (delta 0.0) tras parse→dump→export→parse ✓; también bit-exact entre exportaciones dobles ✓.

## 6. Casos negativos

| Caso | Capa | Resultado |
|---|---|---|
| `capture_mode="SIDEBAR"/"time"/""/3` | schema (422) | rechazado |
| DISTANCE con spacing `None`/`0` del engine | builder → 400 | rechazado en planning |
| Blob `capture_plan` TIME interval −3 / 0 | export gate → 400 | «must be > 0» |
| Blob DISTANCE sin spacing / spacing ≤ 0 | export gate → 400 | «requires photo_spacing_m» |
| TIME sin ningún intervalo | export gate → 400 | «requires … > 0» |
| `{mode:"NONE"}` y plan ausente | export gate | aceptados (válidos) |
| Bloque `capture_plan` malformado (`mode:"WARP_SPEED"`, string basura) | parser backend/Flight | tolerado: bloque descartado / NONE, sin crash |
| NONE explícito + bloque legacy interval | parser Flight | permanece NONE (no upgrade) |
| lat 999 / 91, lon 200, latitude ausente | m2d-core (F9) | rechazo tipado; library guarda integrity INVALID sin crash |
| lineage vacío | M2dReader (F9) | `EMPTY_LINEAGE` → INVALID |

## 7. Matriz final de interoperabilidad

PRODUCIBLE = Web lo genera · EXPORTABLE = sale en `.m2d` null-free estable · PARSEABLE = MissionDocument lo interpreta verbatim · PREFLIGHT = canStart con integridad VALID.

| Contrato | PRODUCIBLE | EXPORTABLE | PARSEABLE | PREFLIGHT |
|---|---|---|---|---|
| AREA_GRID + TIME | ✔ (default/capture_mode) | ✔ F1 | ✔ verbatim | ✔ PASS |
| LINEAR_CORRIDOR + TIME | ✔ | ✔ F2 | ✔ | ✔ |
| Corridor sin cámara (+TIME) | ✔ (hallazgo 16A documentado) | ✔ F3 | ✔ | ✔ |
| Turns AUTO + curvas reales | ✔ | ✔ F5 | ✔ curve_size>0 | ✔ |
| **AREA_GRID + NONE** | ✔ nuevo | ✔ F6 | ✔ plan NONE puro, sin triggers | ✔ |
| **CORRIDOR + DISTANCE** | ✔ nuevo | ✔ F7 | ✔ spacing exacto | ✔ |
| Altitude takeoff / ground | ✔ (H3) | ✔ | ✔ | ✔ |
| Perfiles + nombre + identidad de fila | ✔ (H4) | ✔ | ✔ | ✔ |
| Distancia engine (F10) | ✔ metrics | ✔ | ✔ consumida verbatim | n/a |
| Export pre-fix con nulls (legacy) | históricos | n/a | ✔ tolerancia 16B+16C | ✔ (integridad VALID) |
| Checksum corrupto | ✗ imposible en productor sano | — | ✗ CHECKSUM_ERROR tipado | gate integridad |
| Versión futura | ✗ | — | ✗ UNSUPPORTED_VERSION | gate |
| Coordenadas fuera de rango / lineage vacío | ✗ | — | ✗ INVALID tipado (F9) | gate |
| Plan incoherente (intervalos ≤0, combos) | ✗ export gate | ✗ 400 | — | gate |

Deuda restante (propuesta futura): política de versiones SUPPORTED/WARNINGS/NEWER; representación dedicada de captura NONE en UI Web (hoy solo contrato/API).

## 8. Cambios por archivo

**Backend**
- `app/schemas/schemas.py`: `capture_mode: Optional[Literal[...]]` en Grid/Corridor requests.
- `app/modules/mission/builder.py`: `_capture_mode(result, requested)`, `_capture_plan_from_block(ci, capture_mode)` con NONE/DISTANCE normativos y ValueError ante espaciado inutilizable; llamada pasa `req.capture_mode`.
- `app/api/v1/endpoints.py`: puerta `_validate_capture_plan` aplicada en `/export/umm/{fmt}`.

**m2d-core**
- `format/M2dReader.kt`: `M2dInvalidKind` + kinds en cada rechazo + validación `lineage_id`.
- `mission/MissionDocument.kt`: `metricsTotalDistanceMeters` + fallback haversine (F10); validación de coordenadas/campos requeridos (F9); jerarquía normativa del bloque capture (NONE nunca promovido; modo inválido→NONE).

**flight-android**
- `library/MissionIntegrity.kt`: clasificación por `M2dInvalidKind` (F11), sin substrings.

**Tests**
- Nuevo `backend/tests/test_capture_contract_16c.py` (21): generación por modo, spacing EXACT vs engine, cadena completa ×3 modos con doble export estable, gate 400 ×5 casos, 422 de valores inválidos, tolerancias del parser, builder ValueError, regresión default-TIME y legacy plano.
- Nueva suite móvil `WebInterop16cTest.kt` (14 ×2 variantes): F6/F7 verbatim (plan, triggers, detail, preflight, PREPARED), coherencia NONE/malformed, F10 verbatim+fallback, F9 coordenadas/boundaries/library, EMPTY_LINEAGE, tabla F11 completa, regresión legacy, determinismo de lectura.
- `WebInterop16bTest.kt`: pin de distancia haversine actualizado a consumo de métrica (F10 cerrado); pins de aceptación laxa (coords/lineage) retirados — ahora cubiertos como rechazos en 16C.

## 9. Gates

| Gate | Resultado |
|---|---|
| backend pytest | **397 passed** (376 + 21 nuevos) |
| backend ruff (app + tests nuevos) | All checks passed |
| frontend vitest | 98 passed |
| frontend typecheck + build | OK |
| `:m2d-core:jvmTest` (--rerun-tasks) | BUILD SUCCESSFUL |
| `:flight-android:testSimDebugUnitTest` | BUILD SUCCESSFUL — total móvil 332 tests, 0 fallos |
| `:flight-android:testDjiV4DebugUnitTest` | BUILD SUCCESSFUL — WebInterop16cTest 14/14 en ambas variantes |

## 10. Notas de diseño

- **Un solo motor**: DISTANCE reutiliza `required_photo_spacing_m` ya calculado por el Capture Interval Engine; prohibido un segundo cálculo por diseño.
- **Sin cambios de DB**: `capture_mode` vive solo en requests y en el blob/UMM persistido.
- **Sin branches por producer**: la validación F9/F11 es genérica del formato; NONE/DISTANCE son valores de contrato, no adaptaciones a un productor.
- **Metrics verbatim bajo NONE**: `photo_count` del engine viaja igual (copia, nunca recálculo); el plan normativo gobierna el disparo real. Documentado en fixture F6.
