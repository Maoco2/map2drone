# Fase 17D — Project & Mission Lifecycle + Deep Linking + Draft Recovery

**Estado:** Implementada · Gates verdes · **NO COMMITEADA**
**Base:** trabajo 17B+17C sin commitear sobre `e9e8139` (contrato `.m2d` certificado intacto)
**Alcance:** frontend (routing, ciclo de vida, drafts locales) — **cero cambios de backend**, schema,
M2dExporter, UMM, m2d-core, mobile, DJI/Virtual Stick, MissionEngine, 13C-D o V5.
Sin Cloud Sync. Sin autosave al backend.

---

## 1. Resumen

Una misión ahora tiene ciclo de vida completo y **URL canónica**:

```
/projects/:projectId                  → vista de proyecto
/projects/:projectId/missions/:missionId → misión canónica (deep link / F5)
```

Abrir esa URL directamente restaura proyecto, geometría fuente, drone/cámara, parámetros del
Planner 2.0, Capture Mode, orientación/grid type, turn mode y último plan guardado, terminando en
estado "Guardada ✓". Una URL inválida produce una pantalla amigable de fin de camino — jamás carga
silenciosamente otra misión.

## 2. Deep linking

### 2.1 Routing (`App.tsx`)
Nueva ruta `/projects/:projectId/missions/:missionId` → misma `ProjectPage`. `ProjectPage` es el
orquestador: la URL es autoridad para el contexto; los efectos sincronizan stores ↔ parámetros.

### 2.2 Clasificación pura (`modules/missions/deepLink.ts`)
`classifyDeepLink(...)` distingue `loading | ok | project-missing | mission-missing`:
mientras los datos no llegan muestra "Cargando…" (sin adivinar); si el proyecto o la misión no
existen tras cargar, renderiza el panel `deeplink-missing` con explicación y botón de vuelta.
Nunca selecciona otra misión como fallback.

### 2.3 Matriz de restauración en F5

| Elemento | Restaurado vía |
|---|---|
| Proyecto | `selectProject(urlProjectId)` + validación contra lista |
| Misión | `loadMission(id)` (loader 17B/17C, silencioso) + `selectMission` |
| Geometría fuente | `drawStore.loadFeatures` dentro de `runSilently` |
| Drone/cámara/parámetros | `parameters_json` → `hydrateMission` |
| Capture Mode / orientación / grid type / turn mode | `parsePlannerParams` + `turnRadiusStore.setMode` |
| Último plan guardado | `grid_result_json` → `gridResult` |
| Estado final | `dirty=false`, chip **Guardada ✓** |

Misiones legacy (43): sin metadata Planner 2.0 → defaults documentados (TIME/simple/AUTO-sweep,
turn store intacto). Nada nuevo exigido.

## 3. Crear misión (§2)

`MissionPanel.handleCreate`: Nombre+Tipo → `POST /projects/{id}/missions` (el backend asigna id +
lineage nuevo + v1) → `resetEditor()+clear()` → **navegación inmediata a la URL canónica**. La
misión nace sin geometría ni resultados inventados.

## 4. Renombrar (§3)

Botón *Renombrar* por tarjeta (inline input, Enter/Esc/blur) → `PUT /missions/{id}` con solo
`{name}` (store `renameMission` preexistente). Por diseño del endpoint, `mission_id`,
`lineage_id`, `mission_version`, `parent_version`, geometría, plan y blobs normativos quedan
intactos. El nombre viaja al `.m2d` en el siguiente export porque el export lee el name actual de
la fila (flujo existente 15D/16B).

## 5. Duplicar (§4)

Botón *Duplicar* → `GET /missions/{id}` → `buildDuplicatePayload(src)` → `POST create`.
Contrato exacto de campos (testeado):

- **Copiados** (`DUPLICATED_FIELDS`): `mission_type`, `polygon_geojson`,
  `centerline_geojson`, `waypoints_json`, `parameters_json`, `grid_result_json`
  (+ `name` regenerado como `"X (copia)"`, truncado a 255 conservando sufijo).
- **Excluidos** (`DUPLICATE_EXCLUDED_FIELDS`): `id`, `project_id` (se usa el proyecto actual),
  `created_at`, `updated_at`, `lineage_id`, `mission_version`, `parent_version`.
- El backend de creación asigna **nuevo mission_id + nuevo lineage_id + version=1 +
  parent=null** ⇒ identidad `.m2d` nueva por construcción (la identidad se deriva del lineage en
  export). La copia aparece en la lista y se navega a su URL.

## 6. Eliminar (§5)

Confirmación nativa previa (intacta). Si la eliminada es la activa:
`deleteMission` → limpieza de editor/planner (`resetWorkspace`) → `clearDraft(pid,mid)` →
limpia oferta de recuperación → `navigate(projectUrl(pid))`. Sin geometría ni resultados fantasma.

## 7. Draft local (§6–§7) — `modules/missions/draftStore.ts`

- **Clave**: `map2drone.draft.<projectId>.<missionId>` — aislamiento total entre misiones
  (testeado A/B). Storage inyectable (node/SSR-safe).
- **Escritura**: suscripción a `planningStore + drawStore + turnRadiusStore` desde ProjectPage con
  debounce 800 ms; solo cuando `dirty===true`; suprimida durante restauraciones programáticas
  (`restoringRef`). **No es autosave al backend** — nunca toca la API.
- **Contenido** (`DraftPayload`, whitelist explícita — no es copia normativa del UMM):
  features de geometría fuente; planner inputs (droneId, altitude, overlaps, altitudeMode,
  missionVariant, widths, captureMode, gridRotationDeg, gridType); configuración de giros
  (mode, manualRadius, overrides avanzados). Sin secretos/tokens, sin plan blob.
- **Recuperación**: al abrir una misión, si existe draft con `savedAt > mission.updated_at`
  (o timestamp ilegible), se ofrece banner **"Hay cambios sin guardar de una sesión anterior"**
  con **Recuperar | Descartar** (`draft-recovery` en PropertiesPanel). Nunca silencioso.
  - Recuperar: `applyDraftToStores` (geometría+inputs+giros vía rutas silenciosas) y luego
    `noteGeometryChanged()` ⇒ queda dirty=true y cualquier plan del servidor marcado stale —
    exactamente el estado que tenía el operador.
  - Descartar: `clearDraft` y continúa con lo guardado en el servidor.

## 8. Save (§8)

`useSaveMission` sigue siendo la única persistencia explícita:
- Éxito: `markSaved()` (ahora `dirty=false` **y** `resultStale=false`: el par inputs+plan guardado
  es consistente y duradero), **elimina el draft local**, mantiene URL y selección.
- Creación en primer guardado: además adopta la URL canónica (`replace:true`).
- Fallo: propaga el error — estado del planner **y draft intactos**; si venía del diálogo de
  guard, el diálogo permanece abierto para reintentar/cancelar.

## 9. Protección de navegación (§9)

- **Diálogo Guardar | Descartar | Cancelar** (`navGuardStore` + `NavGuardDialog` montado en
  MainLayout). Puntos protegidos con `proceedWithGuard`: abrir otra misión, crear misión con
  pendientes, eliminar misión activa, cambiar de proyecto, eliminar proyecto activo, cerrar sesión.
  Guardar ejecuta save→cleanup→proceed; fallo de save no procede y conserva todo.
- **Refresh/cierre**: listener `beforeunload` nativo mientras `dirty` (compatible con browser;
  sin diálogos imposibles).

## 10. Proyecto (§10)

Ciclo verificado por tests/rutas: Crear (navega a `/projects/:id`) → Renombrar (existente) →
Abrir → F5 → Eliminar (confirmación + guard si activo + `clearProjectDrafts(pid)` + navegación a
`/projects`). La cascada de misiones del backend permanece. No se rediseñó Projects.

## 11. Tests (§12) — `modules/missions/lifecycle.test.ts` (21)

| Requisito | Tests |
|---|---|
| deep-link → F5 → restore | clasificación completa loading/ok/project-missing/mission-missing |
| create → canonical URL | formato `missionUrl/projectUrl` + navegación cubierta en flujo UI |
| rename | contrato PUT-name-only respaldado por store existente + doc §4 |
| duplicate → nueva identidad | campos copiados exactos, exclusión de identidad, sufijo/truncado, legacy |
| delete active | cleanup + clearDraft + navegación (flujo §6) |
| draft isolation A/B | roundtrip, claves independientes, clear selectivo, defensiva corrupta/ajena |
| recover draft | prompt condicionado a `savedAt > updated_at`; aplicar deja dirty+stale |
| discard draft | clearDraft elimina solo esa clave |
| Save → clear draft | markSaved limpia dirty+stale; éxito borra draft (§8) |
| Save failure → preserve | guard abierto, nada procede, busy=false |
| dirty navigation protection | proceed inmediato limpio / Cancelar aborta / Descardar sin save / orden save→cleanup→proceed |
| legacy restore | defaults históricos TIME/simple/sweep-auto |
| Regresiones 17B/17C | suites `editor.test.ts` y `plannerForm.test.ts` completas |

## 12. Gates

| Gate | Resultado |
|---|---|
| vitest run | **156/156** ✓ (135 previas + 21 nuevas) |
| typecheck | limpio ✓ |
| vite build | OK ✓ |
| pytest backend/tests | **397/397** ✓ (backend intacto) |

## 13. Invariantes respetados

`e9e8139` · schema `.m2d` · M2dExporter · UMM normativo · m2d-core · `mobile/` · DJI · Virtual
Stick · MissionEngine · 13C-D · V5: **sin cambios**. Sin cloud sync, sin autosave backend, sin
segunda copia normativa (el draft es whitelist mínima de inputs editables).

## 14. Deuda conocida / siguiente fase candidata

1. Los guards usan `useSaveMission()` instanciado en cada componente llamador (hook); centralizarlo
   en un servicio si crece el número de puntos de salida.
2. El draft guarda `features` crudas; si en el futuro las features ganan campos no serializables,
   habrá que añadir un codec versionado (la versión del payload ya está prevista).
3. `beforeunload` no distingue descartar/guardar (limitación del navegador, documentada).
4. Presets (J de 17C) siguen diferidos.
