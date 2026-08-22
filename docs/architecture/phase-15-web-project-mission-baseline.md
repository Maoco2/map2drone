# Fase 15 — Web Project→Mission Baseline (15A–15E)

Estado: implementada · Sin commit · mobile/ intacto · V5/CloudSync/Autosave fuera de alcance

## 1. Alcance cerrado

Flujo operatorio completo de la Web, sin capacidades funcionales nuevas:

```
Project → Mission → Planner → Generate → Save → Reopen/Edit → Export .m2d
```

* **15A** Auditoría del flujo (hallazgos: auto-create acoplado a Generate, `.m2d` roto por
  ruta legacy, campo Project name manual, debt manufacturer).
* **15B** Fundación persistente editable (columnas `centerline_geojson`, `lineage_id`,
  `mission_version`, `parent_version`; migración aditiva; separación Generate/Save).
* **15C** Workflow Project→Mission (persistencia de selección, dirty state, MissionPanel,
  guardado explícito).
* **15D** Export contextual + `.m2d` nativo (ruta `/export/umm/m2d`, UMM persistida,
  dirty gate, filename contextual).
* **15E** Pulido y baseline (esta fase): UX Projects/Missions/Properties, feedback de
  guardado, error handling amigable, E2E integration tests, smoke legacy, doc.

## 2. Arquitectura final

### Backend (FastAPI + SQLAlchemy + SQLite)

* Tablas: `users`, `projects`, `missions` (+ catálogos drones/cameras). **Sin tablas nuevas**
  en 15B–15E; migración 15B solo añadió columnas (`app/core/migrations.py`, idempotente,
  llamada desde `init_db()`).
* `missions`: `mission_type` canónico (`AREA_GRID|LINEAR_CORRIDOR`; legacy `grid`,
  `linear_corridor` se leen normalizados vía `app/core/mission_types.py`),
  `centerline_geojson` (nullable), `lineage_id` (uuid4 en el primer save, inmutable en
  updates), `mission_version` (1; no se incrementa en updates), `parent_version` (null).
* Endpoints clave: `POST /projects`, `GET /projects/{id}`, `POST|GET|PUT|DELETE
  /projects/{id}/missions|/missions/{id}`, `POST /planning/grid|corridor` (**sin efectos
  de escritura**), `POST /export/umm/m2d`, `POST /export/check-umm`, rutas legacy
  `/export/{fmt}` y `/export/multi`.
* `M2dExporter` intacto: envelope con `format=M2D`, `format_version=1.0`,
  `mission.{lineage_id,version,parent_version,producer=MAP2DRONE_WEB}`, `sha256`
  del payload canónico. `payload.mission_id` es la identidad autoritaria del lineage.

### Frontend (React + Zustand)

* Selección persistente: `map2drone.lastProjectId` / `map2drone.lastMissionId`
  (validadas contra el backend al cargar; selección inválida → limpia).
* Dirty state en `planningStore` (`markSaved()` al guardar/cargar; setters marcan sucio).
* `useSaveMission`: construye polygon/centerline/params/waypoints/gridResult del planner y
  crea o actualiza; luego `markSaved()`.
* `useMissionLoader`: restaura tipo (canónico/legacy), geometría (polígono o centerline —
  columna primero, fallback `grid_result_json.geometry.centerline_geojson`), drone_id,
  parámetros y plan.
* `PropertiesPanel`: cabecera Misión/Tipo/Guardada✓·Cambios sin guardar; fabricante
  sincronizado desde el drone persistido; Save verde sólido vs Generate azul sólido;
  feedback «Guardando…» / «Guardada ✓» / «Error al guardar» (sin autosave).
* `ExportPanel`: contexto Proyecto/Misión·Tipo·vN, gate (sin proyecto/sin misión/dirty/
  sin UMM), resumen previo de datos persistidos, `.m2d` nativo preseleccionado,
  checks vía `/export/check-umm`, warnings visibles.
* Envío `.m2d`: `{ ...umm_persistida, mission_id: mission.lineage_id || mission.id }` —
  ancla el lineage del archivo al `lineage_id` real de la fila DB (trazabilidad 1:1).

## 3. Modelo de datos y save/reopen

| Momento | lineage_id | mission_version | parent_version |
|---|---|---|---|
| Primer save | uuid4 nuevo | 1 | null |
| Update (edit+save) | **inmutable** | 1 | null |
| Export .m2d | = DB `lineage_id` | 1 | null |
| (Futuro) Flight edit | igual | v+1 | v |

Reopen: `GET /missions/{id}` → loader restaura todo lo visible; nada se regenera.
Export: transforma/valida/serializa la UMM persistida; jamás recalcula grid, GSD,
capture interval ni turn radius.

## 4. Dirty state

* Cualquier cambio de geometría/parámetros/aeronave/plan → `dirty=true`.
* Cambiar de misión con dirty → confirmación de descarte.
* Export con dirty → **bloqueado** («La misión tiene cambios sin guardar. Guarda antes
  de exportar.»). Nunca se exporta una mezcla DB vieja/planner nuevo.

## 5. Legacy compatibility (verificado)

Smoke sobre las 43 misiones del DB runtime (lectura-only): 43/43 restaurables;
todas `grid` con `drone_id`. Corredores legacy (centerline solo dentro de
`grid_result_json.geometry`) cubiertos por test E2E dedicado. Tipos legacy se
normalizan en lectura sin migración destructiva.

## 6. Tests y gates

| Suite | Resultado |
|---|---|
| Backend pytest (incl. 15D 7 + E2E workflow 4) | **362 passed** |
| Frontend vitest | **98 passed** |
| Frontend typecheck / build | OK / OK (warning chunk-size preexistente) |
| Smoke legacy runtime DB (solo lectura) | 43/43 restaurables |
| Exporters | 13 registrados; multi-export sin regresión; LCHM >99 BLOCKED |

E2E cubre: crear proyecto → generar → guardar → reabrir → editar → guardar →
exportar .m2d ×2 con `lineage == DB lineage_id`, version/sha estables; corredor
con centerline; legacy fallback; 404 amigables.

## 7. Estrategia DB pendiente (SOLO PLAN — no ejecutado en 15E)

Situación actual:

* Runtime: `backend/map2drone.db` (SQLite, ~43 misiones), modificado por uso —
  **no stageado** (queda como `modified` local permanente).
* Stale a eliminar más adelante: `backend/map2drone_v2.db`, `backend/app/map2drone.db`.
* 3 archivos `.db` históricos ya trackeados en Git (deuda previa a Fase 15).

Plan propuesto (fase futura, requiere aprobación):

1. Dejar de trackear binarios: `git rm --cached backend/*.db backend/app/*.db`
   + `.gitignore` con `*.db` (excepto fixtures de test si aparecieran).
2. Seed/demo reproducible: script `backend/scripts/seed_demo.py` que cree usuario demo +
   catálogo drones/cameras (+ opcionalmente proyectos/misiones de ejemplo) sobre DB vacía;
   documentar en README. Alternativa: dump SQL comprimido en `docs/fixtures/` si se quiere
   conservar datos actuales.
3. `init_db()` ya es idempotente + `ensure_migrations()` aditivo → un clone limpio queda
   operativo tras arrancar el backend una vez.
4. Verificación post-limpieza: clon fresco → boot backend → suites completas en verde.

## 8. Riesgos / deuda

* **Chunk >500 kB** en build Web (aviso de Vite) — code-splitting futuro.
* Exporters legacy siguen consumiendo payload flat (`/export/{fmt}`); migración gradual
  a `/export/umm/*` pendiente (15D §15).
* `turn_radius_result` mostrado en Export proviene del plan cargado en memoria
  (igual a la UMM persistida mientras no haya dirty; el dirty gate protege).
* `Content-Disposition` del backend aún nombra `{lineage}_0001.m2d`; el navegador guarda
  con el filename contextual del frontend.
* Higiene Git: `.db` trackeados (ver §7), warning CRLF/LF cosmético en Windows.
* `on_event` deprecated de FastAPI (startup) — migrar a lifespan algún día.

## 9. Recomendación

**READY** para congelar el Web baseline (tras commit aprobado por el usuario):
gates verdes, flujo E2E verificado Área+Corredor, legacy compatible, export nativo
estable en lineage/version/sha y deuda documentada.
