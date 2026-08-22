# Fase 15C — Project → Mission Operator Workflow

**Estado:** IMPLEMENTADA · Sin commit · No modificar `mobile/` · No MissionRevision · No autosave · No cloud ·
No refactor de Export · No segundo encoder `.m2d`.

Objetivo: flujo de operador Web `Project → Missions → Create/Open → Planner → Generate → Save → Reopen/Edit`,
sobre la persistencia de 15B. Sin tocar el planning engine.

---

## 1. Proyecto activo persistente

`modules/projects/store.ts`:
- `selectedProjectId` se persiste en `localStorage` (`map2drone.lastProjectId`) en `selectProject`/`addProject`.
- En `fetchProjects`, si el id persistido no está en la lista (eliminado / no pertenece al usuario) → se limpia
  selección + localStorage.
- `deleteProject` limpia selección + localStorage si correspondía.

## 2. Contexto visible

`MissionPanel` muestra un bloque compacto (sin robar área de mapa):
`Proyecto activo` (`name`) + `N misiones`. `PropertiesPanel` muestra el encabezado de la misión activa
(`nombre · tipo · Guardada ✓ / Cambios sin guardar`).

## 3. Missions pertenece al proyecto activo

- `fetchMissions` ya filtra por `selectedProjectId` (GET `/projects/{id}/missions`).
- Empty state sin proyecto: "Selecciona un proyecto para ver sus misiones".

## 4. Rediseño lista Missions

`MissionPanel`: cards compactas con datos reales (`name`, tipo Área/Corredor, fecha, estado "Guardada",
altitud y waypoints desde `parameters_json`/`waypoints_json`; sin recalcular métricas ni inventar valores).
Filtros `Todas | Área | Corredor`.

## 5. Nueva misión

Modal ligero "Nueva misión": `Nombre *` (obligatorio, trim, ≤255, doble-submit bloqueado) + `Tipo`
(Área/Corredor). Crea vía `POST /projects/{id}/missions` con tipo canónico (`AREA_GRID`/`LINEAR_CORRIDOR`),
backend genera lineage (15B), selecciona automáticamente y abre el planner (variant según tipo).

## 6. Misión activa

`modules/missions/missionListStore.ts`:
- `selectedMissionId` se persiste en `localStorage` (`map2drone.lastMissionId`).
- `fetchMissions` limpia la selección si la misión ya no existe o no pertenece al proyecto activo.

## 7. Abrir misión

Al pulsar una card: `selectMission` + `useMissionLoader` (15B) restaura polígono, **centerline** (fallback legacy),
parámetros, plan/waypoints y variant Area/Corridor. **No regenera**; el plan guardado se visualiza tal cual.
`markSaved()` al final restaura el estado "Guardada".

## 8. Mission Properties

Encabezado: `nombre` + `Área/Corredor · Guardada ✓ / Cambios sin guardar`. Se mantienen secciones actuales.

## 9. Generate y Save (separados, de 15B)

`Generate Grid/Corridor` calcula y actualiza planner state (no crea/guarda). `Save Mission`
(`useSaveMission`) persiste sobre `selectedMissionId` (o crea), conservando lineage/version.

## 10. Dirty state

`planningStore` añade `dirty` (true en setters de parámetros/geometría/plan). `markSaved()` tras Save/Load.
Al cambiar de misión/proyecto con cambios sin guardar → confirmación
"Hay cambios sin guardar. ¿Deseas descartarlos?" (en `MissionPanel`).

## 11. Eliminar misión

`DELETE /missions/{id}` (ya soportado) expuesto en la card ("Eliminar") con confirmación
"Eliminar {name} · Esta acción no se puede deshacer."

## 12. Compatibilidad legacy

Las 43 misiones legacy: se listan (tipo legacy normalizado), se abren (loader con fallback de centerline 15B),
y se pueden volver a guardar (persiste `centerline_geojson`). Sin migración manual del usuario.

## 13. Tests / gates

- Frontend: `typecheck` OK + **86 tests passed** (`vitest`) — nuevo `missionTypes.test.ts` (3 tests).
- Backend: **351 passed** (sin cambios en 15C; persistencia/lineage de 15B intacta).
- `mobile/` intacto; exportadores sin cambios; sin migraciones nuevas.

## 14. DB

No se eliminaron `map2drone.db` / `map2drone_v2.db` / `app/map2drone.db`; no se hicieron nuevas migraciones.
**No se stagea/commitea `backend/map2drone.db`.**

## 15. Deuda para 15D

- Export por misión seleccionada + `.m2d` nativo vía `/export/umm/m2d` (quitar input "Project name").
- Restaurar el filtro de manufacturer en `PropertiesPanel` al abrir misión (`selectedMfr` local).
- (opcional) vaciar/limpiar los `.db` stale/stray una vez estabilizada la migración.

## 16. Restricciones

Sin MissionRevision · sin autosave · sin Cloud Sync · sin tocar `mobile/` · sin tocar MissionEngine ·
sin V5 · sin commit.
