# Fase 15D — Mission-Context Export + Native .m2d

Estado: implementada · Sin commit (pendiente de aprobación) · mobile/ intacto

## 1. Flujo anterior (hallazgos 15A)

```
Export tab → campo libre "Project name" → gridResult en memoria →
POST /export/{fmt} (legacy flat) → archivo
```

Problemas confirmados:

* `.m2d` se pedía por la ruta legacy `/export/m2d`, pero `M2dExporter`
  consume UMM canónico vía `M2D_UMM_PAYLOAD_KEY` → export nativo roto.
* El nombre de proyecto se tecleaba a mano aunque el sistema ya lo conoce
  (`Project.name` / `Mission.name` / `mission_version`).
* La exportación partía de un `gridResult` transitorio del planner, no de la
  misión guardada.
* Deuda previa: al reabrir una misión se restauraba `drone_id`, pero el select
  de fabricante quedaba vacío (`selectedMfr` estado local sin restaurar),
  dejando el modelo/cámara sin resolver.

## 2. Flujo nuevo (15D)

```
Project activo → Mission activa → Save → UMM persistido (grid_result_json) →
ExportPanel (contexto) → POST /export/umm/m2d { mission: UMM } → M2dExporter → .m2d
```

Reglas:

* Export es una operación **sobre la misión activa guardada**; nunca sobre un
  plan transitorio.
* Sin proyecto o sin misión → empty state y exportación deshabilitada.
* Con cambios sin guardar → exportación bloqueada hasta `Save`.

## 3. Corrección manufacturer/model al abrir misión

Auditoría: `parameters_json.drone_id` ya se persistía y restauraba; el hueco
estaba en el UI: `PropertiesPanel` mantenía `selectedMfr` como estado local
independiente.

Fix (`PropertiesPanel.tsx`): efecto que sincroniza `selectedMfr` desde la
aeronave persistida cada vez que cambia `droneId` o llega la lista de drones:

```ts
useEffect(() => {
  if (!droneId || !drones) return;
  const restored = drones.find((d) => d.id === droneId);
  if (restored && restored.manufacturer !== selectedMfr) setSelectedMfr(restored.manufacturer);
}, [droneId, drones]);
```

* El modelo se resuelve por **identificador real** (`drone_id` → registro de
  drone → `camera_id`), no infiriendo por nombre de cámara.
* Compatibilidad legacy: si `drone_id` no existe en el catálogo, el select
  queda manual (comportamiento anterior).
* Camera/profile siguen derivándose de `drone.camera_id` (memo existente).

## 4. Contexto de Export

`ExportPanel.tsx` ahora consume:

| Fuente | Campo |
|---|---|
| `useProjectStore` | `projects.find(p => p.id === selectedProjectId)` |
| `useMissionListStore` | `missions.find(m => m.id === selectedMissionId)` |
| Misión | `grid_result_json` (UMM persistida) vía `parsePersistedUmm()` |
| Planner | `dirty` (bloqueo) |

Encabezado mostrado: `Proyecto`, `Misión · Tipo · vN`
(ej.: `CRA 1 YUMBO` / `CALLE 15 · Corredor · v1`). El tipo se normaliza desde
`mission_type` canónico (`AREA_GRID|LINEAR_CORRIDOR`) con fallback legacy.

El campo manual **Project name desaparece**; filename y metadata derivan de
`Project.name` + `Mission.name` + `Mission.mission_version`.

## 5. Wiring .m2d

* `.m2d` usa **exclusivamente** `POST /api/v1/export/umm/m2d`
  (`api.export.umm('m2d', { mission: umm })`).
* No hay encoder .m2d en frontend ni adaptación manual del payload: el envelope
  lo construye `M2dExporter`.
* Selección mixta: `.m2d` va por su ruta UMM y los demás formatos por la ruta
  que ya usaban (`/export/{fmt}` single, `/export/multi` ZIP). Se descargan los
  archivos resultantes.

## 6. Fuente UMM

`parsePersistedUmm(mission)` parsea `grid_result_json` verbatim
(requiere `waypoints`; devuelve `null` si está vacío/inválido). La exportación
transforma/valida/serializa con el adapter+exporter existentes; **no** regenera
grid/corridor ni recalcula GSD, capture interval, turn radius ni métricas:
el archivo representa exactamente la misión guardada.

## 7. Dirty-state protection

Gate puro `exportGate({ hasProject, hasMission, hasUmm, dirty })`:

1. sin proyecto → «Selecciona un proyecto para exportar»
2. sin misión → «Selecciona o guarda una misión antes de exportar»
3. `dirty` → **«La misión tiene cambios sin guardar. Guarda antes de exportar.»**
4. sin UMM persistida → «La misión no tiene un plan generado guardado»

Recomendación adoptada: bloquear (no confirmar) hasta Save; el botón queda
deshabilitado y el motivo visible.

## 8. Resumen previo

Grid compacto antes de exportar, solo datos persistidos (ausentes → `—`):
Aeronave (resuelta por id → nombre real), Altura, Waypoints, Distancia,
Duración, GSD, Captura (`capture_interval.recommended_interval_s`), Giros
(`turn_radius_result.mode · R=` cuando existe).

## 9. Lineage/version

Lo garantiza `M2dExporter` (sin cambios): envelope con `lineage_id`,
`version`, `parent_version`, `producer=MAP2DRONE_WEB` y `sha256` del payload
canónico. Como la fuente es siempre la misma UMM persistida, exports repetidos
de la misma misión mantienen lineage/version/hash estables — verificado en
`test_repeated_exports_keep_lineage_version_and_sha_stable`.

## 10. Filename

Helper puro en `frontend/src/modules/export/exportMission.ts`:

* `sanitizeFilenamePart()` — reemplaza caracteres inseguros por `_` y colapsa
  separadores consecutivos.
* `buildM2dFilename(project, mission, version)` → `Project_Mission_v1.m2d`
  (ej.: `CRA_1_YUMBO_CALLE_15_v1.m2d`). UUID solo como fallback interno del
  exporter; el nombre descargado siempre es contextual.
* Otros formatos single: `{Project}_{Mission}_vN{ext}`; LCHM añade `_litchi`;
  multi: `{Project}_{Mission}_vN_map2drone.zip`.

## 11. Compatibilidad exporters

Los 13 exporters permanecen registrados (`litchi`, `litchi_lchm`,
`dji_wpml`, `dji_kmz`, `qgc`, `mission_planner`, `mavlink`,
`mavlink_binary`, `kml`, `kmz`, `geojson`, `gpx`, `m2d`). Excepción
documentada: los 12 formatos legacy siguen consumiendo el endpoint flat
(`/export/{fmt}` y `/export/multi`) con el payload derivado del plan cargado;
no se reescribieron en 15D. Único formato con ruta UMM obligatoria: `.m2d`
(la ruta legacy `/export/m2d` rechaza payloads planos con 400).

## 12. Check previo

Los checks de readiness usan ahora `POST /export/check-umm` contra la UMM
persistida (`api.export.checkUmm`) sustituyendo al check legacy; warnings de
compatibilidad y límites se muestran inline (no ocultos). El guard LCHM >99
waypoints sigue activo (verificado en test).

## 13. Tests

Frontend (`frontend/src/modules/export/exportMission.test.ts`, 12 casos):
sanitizado/filename, parse UMM verbatim, gate completo (no project / no
mission / dirty / sin UMM / ok).

Backend (`backend/tests/test_export_m2d_15d.py`, 7 casos): estabilidad
lineage/version/sha entre exports; round-trip Área y Corridor
(saved UMM → .m2d → `parse_mission_blob` comparando waypoints, altura, GSD,
tipo); rechazo legacy `/export/m2d` plano; LCHM >99 BLOCKED; 13 exporters
registrados; multi-export sin regresión.

## 14. Gates ejecutados

* Frontend: `tsc --noEmit` OK · vitest **98 passed**.
* Backend: pytest **358 passed** (351 previos + 7 nuevos).
* `mobile/` sin cambios · sin migraciones nuevas · sin cambios en
  M2dExporter · DB runtime sin stage/commit.

## 15. Deuda 15E (propuesta)

* Migrar gradualmente exporters legacy a consumo UMM (`/export/umm/*`) para
  eliminar el payload flat duplicado.
* Persistir turn-radius config dentro del UMM si se quiere mostrar el modo/radio
  exacto tras recargar sin depender del store en memoria.
* Nombre de archivo devuelto por el backend (`Content-Disposition`) aún usa
  `{lineage}_0001.m2d`; el frontend lo sobreescribe contextualmente.
* Higiene: `.db` trackeados preexistentes en `backend/` (fuera de scope).
