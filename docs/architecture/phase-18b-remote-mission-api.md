# Fase 18B — Remote Mission API + Auth Hardening

**Estado:** COMPLETADA · **Alcance:** backend only · **Commit:** (pendiente, fuera de esta fase)

---

## 1. Objetivo

Preparar el backend para la biblioteca remota de misiones de Map2Drone Flight (Fases 18C–18D) sin tocar el contrato certificado `.m2d` (`WEB_TO_FLIGHT_M2D_INTEROPERABILITY = CERTIFIED`):

1. **G3 (crítico):** cerrar el IDOR en `GET / PUT / DELETE /missions/{id}` (eran públicos).
2. **Catálogo ligero** `GET /projects/{pid}/missions/catalog` para Flight (metadata only, sin payloads pesados).
3. **Descarga** `GET /missions/{mid}/export/m2d` reutilizando *exactamente* el pipeline `.m2d` certificado, con ETag.
4. **Refresh tokens tipados** (`POST /auth/refresh`) sobre la arquitectura HS256 existente.

Fuente de requisitos y decisiones de arquitectura: `docs/architecture/phase-18a-web-flight-library-audit.md` (gaps G1–G10, endpoints E1–E3, puertos propuestos).

## 2. Invariantes respetados

| Invariante | Estado |
|---|---|
| Contrato `.m2d`, envelope, `M2dExporter`, fixtures Fase 16a | **INTACTOS** (cero diffs) |
| `parse_mission_blob` / `_normative_source` (ruta certificada de normalización) | INTACTOS — solo consumidos |
| Pipeline export: parser → adapter → validate → exporter | Único encoder; refactor por extracción verbatim |
| Frontend Web | Cero cambios |
| Mobile / Flight | Cero cambios (sin networking) |
| Motores de planning en catálogo | Ninguno ejecutado |

## 3. Auth hardening

### 3.1 Antes → después

| Aspecto | Antes | Después |
|---|---|---|
| Tokens JWT | `{sub, exp}` indistinguibles | `{sub, type, exp}` con `type ∈ {access, refresh}` |
| Vida access | 30 min (`ACCESS_TOKEN_EXPIRE_MINUTES`) | igual |
| Refresh | `REFRESH_TOKEN_EXPIRE_DAYS=7` muerto en config | usado por `create_refresh_token` |
| Validación | decodifica y confía | `decode_token(token, expected_type)` exige claim `type`; mismatch → 401 |
| Retrocompatibilidad | — | tokens legacy **sin** `type` siguen siendo válidos como access (Web existente no se rompe) |

### 3.2 Endpoints

* `POST /api/v1/auth/register` y `/login`: ahora devuelven `refresh_token` además del `access_token`.
* `POST /api/v1/auth/refresh` (nuevo): Bearer refresh → sesión nueva completa (access + refresh rotado + user). Rechaza access tokens (401), JWT basura (401) y usuarios inexistentes (401).

### 3.3 Tradeoff documentado (stateless)

El refresh es un JWT tipado de 7 días, **sin persistencia ni revocación server-side**: un token robado sigue válido hasta expirar aunque se rote. Se aceptó porque (a) no introduce almacén nuevo en esta fase, (b) el daño queda acotado a 7 días, (c) la revocación real requiere token store (Redis/tabla) — deuda registrada para cuando haya multi-dispositivo o sospecha de robo. La rotación en cada uso limita la ventana si el cliente renueva activamente.

## 4. G3 — corrección IDOR

Helper `_owned_mission(db, mission_id, user_id)`: join `Mission.project_id = Project.id AND Project.user_id = :user`. Aplicado a:

* `GET /missions/{mission_id}`
* `PUT /missions/{mission_id}`
* `DELETE /missions/{mission_id}`

Política **404 uniforme** ("Mission not found") para misión inexistente y misión ajena — conocer un UUID no revela existencia. Sin header → 401.

`POST .../missions` (creación) ya validaba ownership del proyecto; no se tocó.

## 5. Catálogo ligero (E2)

```
GET /projects/{project_id}/missions/catalog   (auth)
→ MissionCatalogResponse { project_id, project_name, items[] }
```

`MissionCatalogItem` (metadata only):

```
mission_id, project_id, name, mission_type(canónica), lineage_id,
mission_version(≥1), parent_version, created_at, updated_at,
has_plan, altitude_m, waypoint_count, total_distance_m,
estimated_time_sec, gsd_cm, drone_name, camera_name
```

Reglas:

* Derivación **solo desde columnas persistidas**: `waypoints_json` (fallback `grid_result_json.waypoints`), `parameters_json.altitude/drone_id`, `grid_result_json.total_distance/estimated_time_sec/gsd`. Parseo JSON defensivo: cualquier cosa imparsable degrada a `null`, jamás 500.
* Nombres de drone/cámara vía lookup BD por ids (`drone.camera_id`).
* **Nunca** incluye `waypoints_json`, `grid_result_json`, geometrías ni resultados de motor. El listado completo `GET .../missions` queda intacto para la Web.
* Proyecto ajeno o inexistente → 404 uniforme.

## 6. Descarga `.m2d` (E1)

```
GET /missions/{mission_id}/export/m2d   (auth + ownership)
Headers: If-None-Match (opcional)
→ 200 bytes application/json | 304 | 409 | 404
```

Flujo:

1. `_owned_mission` (404 si no es del dueño).
2. `json.loads(grid_result_json)`; requiere dict con `waypoints` → si no, **409** "Mission has no saved plan to export" (draft sin plan no exporta).
3. Inyección idéntica a la Web certificada (`ExportPanel.tsx`): `mission_id = lineage_id || id`, `name = mission.name`.
4. **Mismo pipeline certificado** vía `_export_universal("m2d", blob, None)`.
5. Filename humano `{Project}_{Mission}_v{N}.m2d` sanitizado server-side (réplica exacta del sanitizer Web: `[^A-Za-z0-9_.\- ]→_` + colapso `[\s_]+→_`); fallback al filename canónico del exporter.
6. **ETag** = `sha256(bytes servidos)` (hex, quoted). `If-None-Match` (soporta `W/` débil) coincidente → **304** sin body.

### Refactor sin segundo encoder

`export_umm` (POST) delega ahora en `_export_universal(fmt, mission_blob, options)` — extracción **verbatim** del bloque original. Ambas entradas comparten parser → adapter → `_validate_capture_plan` → merge de options → inyección `M2D_UMM_PAYLOAD_KEY` (con `_strip_nulls`) → validate → export. Cero duplicación, cero divergencia posible.

### Equivalencia POST vs GET (garantía contractual)

Para la misma misión guardada, ambos caminos producen envelopes con **idénticos** `format/format_version`, `mission.{lineage_id, version, parent_version, producer}`, `sha256` y `payload`. Los únicos campos que difieren son `created_at/modified_at` del envelope, sellados por-exportación por diseño (también difieren entre dos POST consecutivos — verificado en 16C). Test estructural lo fija: `test_download_equivalent_to_certified_post_path_new_planner`.

### Filas legacy

No hay migración de datos: `parse_mission_blob/_normative_source` normaliza filas pre-16B (bloques flat sin `umm`, nulls, strings vacíos) dentro del mismo camino certificado. Cubierto por `test_legacy_flat_row_downloads_via_certified_normalization` (incluye equivalencia vs POST) y `test_legacy_row_with_nulls_still_downloads`.

## 7. Cambios por archivo

| Archivo | Cambio |
|---|---|
| `app/core/auth.py` | Constantes `ACCESS_TOKEN_TYPE`/`REFRESH_TOKEN_TYPE`; `setdefault("type","access")` en `create_access_token`; nuevos `create_refresh_token` y `decode_token(expected_type)`; `get_current_user_id` exige access |
| `app/schemas/schemas.py` | `TokenResponse.refresh_token` opcional; nuevos `MissionCatalogItem`, `MissionCatalogResponse` |
| `app/api/v1/endpoints.py` | Refresh endpoint; helper `_owned_mission` + Depends auth en GET/PUT/DELETE missions; catálogo + helpers (`_parse_json_dict`, `_catalog_item_for`); extracción `_export_universal`; endpoint download con ETag/filename (`_sanitize_filename_part`, `_m2d_download_filename`); imports ordenados (ruff I001 fix) |
| `tests/test_remote_mission_api_18b.py` | **Nuevo**, 20 tests |
| `tests/test_persistent_mission.py` | 1 línea: `update_mission(...)` directo pasa ahora `user_id=` (el test invoca la función sin TestClient; antes explotaba el endpoint público) |

## 8. Tests (20 nuevos)

Auth/refresh (5): register/login devuelven refresh; refresh rota con claims correctos (`type` access<refresh en exp); access como refresh → 401; refresh en endpoints normales → 401; basura → 401.

G3/IDOR (4): rutas sin auth → 401; usuario ajeno GET/PUT/DELETE → 404 (y owner intacto); ghost UUID == 404 == mensaje de ajena; catálogo de proyecto ajeno → 404.

Catálogo (2): metadata poblada desde plan REAL del planner (`altitude/waypoint_count/distance/time/gsd/drone/camera`, `has_plan`, lineage) + contrato metadata-only (ninguna clave pesada en la respuesta); draft sin plan → nulls sin error.

Download (5): 200 con envelope M2D + Content-Disposition + ETag + Content-Type; filename humanizado/sanitizado; ETag + `If-None-Match` → 304 (incluido weak `W/`); sin plan → 409; IDOR → 404.

Equivalencia/legacy (4): POST vs GET estructuralmente iguales; determinismo payload/sha256 entre llamadas; fila legacy flat equivale al POST; fila con nulls descarga.

## 9. Gates

| Gate | Resultado |
|---|---|
| pytest backend completo | **417 passed** (397 base + 20 nuevos), 0 failed |
| Interop Fase 16 (5 archivos contractuales) | **37 passed** |
| Ruff (`backend/pyproject.toml`) | 0 errores nuevos (17 preexistentes en tests de fases anteriores, documentados) |
| Import app tras ruff --fix | OK |

Fixtures y archivos intocables de 16a: sin modificaciones (verificado por diff de alcance).

## 10. Deuda / siguiente (Fase 18C)

* Revocación server-side de refresh (token store) — solo necesaria con multi-dispositivo/robo.
* Rate limiting en `/auth/*` y en download.
* `updated_at` del índice local de Flight como cursor incremental (ya confiable: `onupdate`).
* 18C implementará en Flight los puertos `RemoteMissionCatalog`/`MissionDownloadService`/`LocalMissionLibrary` (índice v2 aditivo, dedup por `lineage+version+sha256`, fuente WEB) contra estos endpoints — sin UI acoplada a HTTP.
