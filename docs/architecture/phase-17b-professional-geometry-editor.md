# Fase 17B - Professional Geometry Editor (Planner Web 2.0)

**Estado:** implementación completada y verificada. Sin commit (pendiente de aprobación del operador).
**Baseline obligatorio:** `e9e8139` (Web↔Flight `.m2d` certified contract — **intocado en toda la fase**) ← `1327771`.
**Predecesora:** `phase-17a-web-planner-2-audit.md` (hallazgos P0 que esta fase repara).
**Restricciones respetadas:** NO backend (cero archivos modificados, verificado por `git status`), NO `mobile/`, NO DJI/Virtual Stick/13C-D/V5/MissionEngine, NO contrato `.m2d`/M2dExporter/UMM/Capture Interval/Turn Radius engines, NO segundo modelo geométrico, NO recálculo de planificación en frontend, desktop-first (responsive queda para 17E).

---

## 1. Objetivo

Convertir el mapa del Planner en un **editor geométrico real**: selección inequívoca, edición de vértices sobre las geometrías fuente (arrastrar, insertar en segmento, eliminar), traslado de geometrías completas, undo/redo acotado a la edición, separación total entre Measure y la geometría de misión, dirty-state honesto, encuadre Fit Mission e inspección read-only de waypoints. Todo ello sin tocar el contrato certificado ni la autoridad del backend sobre la planificación.

## 2. Arquitectura: antes → después

| Archivo | Antes (17A) | Después (17B) |
|---|---|---|
| `map/drawStore.ts` | features + drawMode muerto (`editing` nunca activado), `updateFeature` sin llamadores, snap desincronizado, tipos `line`/`waypoint` fantasma | Núcleo del editor: tipos `polygon\|rectangle\|circle\|polyline\|measure`, selección (`selectedFeatureId`, `selectedVertexIndex`), ops de vértice (`moveVertex`, `insertVertexOnSegment`, `removeVertex`), `translateFeature`, `convertToPolygon`, historial `past/future` (límite 50) con `undo/redo/beginDrag`, contador silencioso `runSilently()`, `loadFeatures/resetEditor` para restauraciones, guardia `isMissionGeometry` |
| `map/useDrawTools.ts` | click-only, snap leído de ref local muerto, Delete sin handler | Máquina de interacción completa: click por herramienta, drag vértices/cuerpo con `dragPan` suspendido, dblclick cierra figura, teclado (Esc/Enter/Delete/Backspace/Ctrl+Z/Ctrl+Shift+Z/Ctrl+Y) con cadena de prioridad, cursores por modo |
| `map/DrawLayers.tsx` | una sola fuente `draw`, measure contaminada como `type:'line'` azul | Fuente `draw` (fill/outlines/polyline/measure/temp-points) + fuente dedicada `draw-edit` con handles de vértice (cuadrados) y midpoints (+ diamantes), outline cian de selección, estilos diferenciados |
| `map/DrawingToolbar.tsx` | lista plana de 10 botones | Grupos exclusivos: Seleccionar/Pan · Dibujo (⬡▭◯〰) · Medir · Encuadrar · Eliminar · Snap · Undo/Redo (disabled según historial) · Importar · Borrar todo (con confirm). Selección se limpia al cambiar a herramienta de dibujo |
| `map/store.ts` (mapStore) | sin cambios | sin cambios (fuente de `activeTool`) |
| `missions/planningStore.ts` | derivación inline, todo setter marca dirty, restauración ensuciaba | `deriveFlightState()` extraída; setters parametrísticos siguen marcando dirty (correcto); nuevos `noteGeometryChanged()` y `hydrateMission()` (restaura parámetros+plan **sin tocar dirty**); props de waypoint enriquecidas (`curve_size_m`, `speed`, `action_*`) |
| `missions/useMissionLoader.ts` | clearAll+addFeature+setters → dirty falso al abrir | Restauración silenciosa: reconstruye features → `runSilently(loadFeatures + hydrateMission)` → fit unificado vía `computeFitBounds`; centro corredor explícito (columna nueva + fallback legacy) preservado |
| `missions/useSaveMission.ts` | matemática rect/círculo duplicada | usa `expandFeaturePoints` compartido; filtros por tipo ya excluyen measures |
| `planning/PropertiesPanel.tsx` | `getPolygonPoints`+`polygonAreaM2` locales (~50 líneas duplicadas) | delegan en `featureGeometry.ts` |
| `projects/ProjectTree.tsx`, `missions/MissionPanel.tsx` | `clearAll()` en cambios de contexto (ensuciaba) | `resetEditor()` silencioso + `clearPlanning` |
| `shared/types/project.ts` | `Waypoint` sin curva | `curve_size_m?: number` (display-only; lo emite `builder.py:162,169`) |

**Nuevos archivos:** `map/featureGeometry.ts`, `map/fitMission.ts`, `map/MapLegend.tsx`, `map/editor.test.ts`.

## 3. Fuente de verdad geométrica

```
drawStore.features            ← ÚNICO modelo editable (geometrías fuente)
  ├─ AREA_GRID:      polygon | rectangle | circle
  ├─ LINEAR_CORRIDOR: polyline (centro)
  └─ measure          ← aislado (nunca misión)

featureGeometry.ts            ← ÚNICA matemática compartida
  expandFeaturePoints / polygonAreaM2 / pointsBounds / unionBounds / snapToVertices
```

- Rect/círculo son **representaciones compactas de 2 puntos**; su expansión a anillo ocurre solo en tres lugares puros: render (`DrawLayers.featureGeometry`), guardado (`useSaveMission.polygonPoints`) y conversión a polígono editable (`convertToPolygon`). Una sola implementación.
- El resultado generado (líneas de vuelo, corredor, waypoints, disparos, arcos de giro) es **DERIVED_DISPLAY_ONLY**: vive en `planningStore.flightLinesGeoJSON/corridorPolygon` y jamás es editado. Editar siempre muta la geometría fuente; Generate re-deriva.
- El backend sigue siendo la única autoridad de planificación; el frontend no recalcula nada.

## 4. Estados de herramientas

`activeTool` (mapStore): `null | pan | select | polygon | rectangle | circle | polyline | measure | delete`. Acciones instantáneas (no estado): `fit, snap(toggle), undo, redo, import, clear`.
`drawMode` (drawStore): `none → drawing` (temp feature) `→ none` (commit) o `none ⇄ editing` (hay selección).

Reglas de exclusividad:
1. Activar select o cualquier dibujo limpia la selección (`setSelectedFeature(null)`).
2. Solo con `select`: clic en cuerpo selecciona (rect/círculo se **auto-convierten a polígono**, paso único reversible con Ctrl+Z), clic en vacío deselecciona, arrastre mueve vértice o geometría.
3. Esc: cancelar temp → soltar vértice → soltar selección → desactivar herramienta.
4. Delete/Backspace: vértice seleccionado > feature seleccionada; inerte fuera de `select`.
5. Enter: cierra polígono/línea en curso (≥2 puntos).
6. Cursor: crosshair dibujo/measure · pointer select/delete · default pan.

## 5. Undo/Redo

- Snapshot completo `{features}` **antes** de cada mutación; límite 50 entradas; `future` se trunca al editar.
- Push exacto: commit de figura · `beginDrag` (una vez por arrastre, no por frame) · insert/delete vértice · translate · convert · delete feature · clearAll. Los drags vivos usan `moveVertex/setFeaturePoints` sin push.
- Undo/redo marcan dirty (son cambios geométricos reales) salvo bajo `runSilently`.
- Parámetros de misión (altitud, overlaps, variante, widths) **no** generan entradas (testeado).
- Cambios de contexto (abrir/reabrir misión, nueva misión, cambio de proyecto) reinician historial vía `loadFeatures/resetEditor`.

## 6. Dirty-state semántico

| Acción | dirty |
|---|---|
| Seleccionar, pan, zoom, medir, popup waypoint, Fit Mission | no |
| Dibujar figura completa, mover/insertar/quitar vértice, trasladar, convertir, eliminar, borrar todo, importar, undo/redo, cambiar parámetros, Generate | sí |
| Abrir/reabrir misión, nueva misión, cambiar proyecto, hydrateMission, loadFeatures, resetEditor | **nunca** (repara el dirty falso de 17A) |

Implementación: mutaciones geométricas llaman `noteGeometryChanged()` (guardia `isMissionGeometry` + contador silencioso); restauraciones envuelven todo en `runSilently` y usan acciones dedicadas.

## 7. AREA_GRID ↔ LINEAR_CORRIDOR

- AREA_GRID edita el **polígono fuente**; LINEAR_CORRIDOR edita el **centro (polyline)**. El polígono derivado del corredor y sus líneas son solo render.
- Edición de uno no toca al otro (test de independencia bidireccional).
- Cambiar variante (`hydrateMission({missionVariant})`) muta cero geometría (testeado).
- Loader restaura ambos exactos: polígono desde `polygon_geojson`, centro desde `centerline_geojson` con fallback legacy dentro de `grid_result_json`. Guardado persiste cada cual en su columna (contrato sin cambios).

## 8. Representación visual y leyenda

| Capa | Estilo |
|---|---|
| Geometría fuente (polígono) | azul `#4f8cff`, fill 0.15, outline 3px |
| Selección | outline cian `#00e5ff` 5px |
| Vértices editables | cuadrados blancos stroke azul; seleccionado cian; midpoints `+` azules pequeños |
| Línea central corredor (fuente) | roja 3px |
| Líneas de vuelo / giros / disparos / arcos giro | verde / naranja dash / ámbar / magenta dash (sin cambios) |
| Corredor derivado | fill 0.08 + outline dash (solo lectura) |
| Waypoints | marker numerado; borde cian si inspeccionado |
| Measure | cian dashed, capa propia `draw-measure`, excluida de selección/edición |

`MapLegend` fija abajo-derecha con los 8 significados.

## 9. Inspección read-only de waypoints

Clic en marker → Popup (react-map-gl): WP #, lat/lon (6 dec), altitud m, heading °, velocidad m/s, **curva m** (`curve_size_m`), acción tipo/param según disponibilidad. Sin controles de modificación (invariante: el resultado no es editable manualmente).

## 10. Herramientas reparadas / código muerto eliminado

| Hallazgo 17A | Reparación |
|---|---|
| Snap desincronizado (`snapEnabledRef` muerto) | única fuente `snapEnabled` en store; aplicado en clicks **y** drags de vértice |
| Atajo Delete muerto | cadena de prioridad real (vértice > feature), scoped a `select` |
| `drawMode:'editing'`/`updateFeature` muertos | modo editing real con handles visuales; API muerta eliminada |
| Herramienta waypoint fantasma | tipo `'waypoint'` eliminado del union |
| Measure contaminaba misión (`type:'line'`) | tipo dedicado `'measure'`: invisible para save/loader, sin dirty ni historial de misión, no seleccionable |
| Matemática rect/círculo ×4 duplicada | `featureGeometry.ts` única |
| `hoveredFeatureId` residual | eliminado (cero referencias restantes) |
| Círculo con punto duplicado 0°/360° | anillo limpio de 36 vértices |

## 11. Tests

Nueva suite `editor.test.ts` (16 tests) mapeando los criterios de aceptación:

1. selección activa modo edición y deselección limpia · 2. mover vértice actualiza fuente de Generate · 3. insertar en segmento y mínimos (polígono≥3, línea≥2) · 4. eliminar feature deselecciona y ensucia · 5. traslado fiel · 6–7. undo×4→redo×3 restaura cada estado (dibujar→mover→insertar→eliminar); límite de historial; parámetros fuera · 8–9. snap imanta a otras geometrías y omite measures · 10. measure aislada (sin dirty, sin candidatos de misión) · 11. dirty semántico completo incluida restauración silenciosa · 12. reopen byte-a-byte (polígono + centro) · 13. independencia polígono↔centro y cambio de variante · 14. Fit Mission: solo fuente vs unión fuente∪líneas∪corredor · 15. waypoints exponen curve_size_m/acción para popup, hydrate no ensucia · 16. conversión rect/círculo→polígono reversible.

## 12. Gates ejecutados

| Gate | Resultado |
|---|---|
| `vitest --run` | **114/114** (98 previos + 16 nuevos) |
| `tsc --noEmit` | limpio |
| `vite build` | OK (22.9 s; warning chunk >500 kB preexistente) |
| `pytest -q` | **397/397** (los 2 fallos iniciales eran `ModuleNotFoundError: shapefile` por ausencia de `pyshp` en este venv; instalado y re-ejecutado: verde. Cero diff backend — no-regresión demostrada) |

## 13. Deuda transferida a 17C+

- Parámetros aún no persistidos en `parameters_json`: grid_type, giros, capture_mode/tipo de captura (requiere UI primero — 17C "Parámetros avanzados").
- Idioma mezclado ES/EN y responsive planner/tablet/mobile → 17E.
- Renombrar misión, deep-linking `/projects/:pid/missions/:mid`, edición multi-geometría simultánea, snapping ortogonal/guías, vertex editing sobre el resultado (prohibido por contrato, permanece cerrado).

---

**Flags:** `WEB_TO_FLIGHT_M2D_INTEROPERABILITY = CERTIFIED (untouched)` · `PLANNER_2_0_17B_GEOMETRY_EDITOR = DELIVERED` · `REAL_MISSION_EXECUTION_NOT_ENABLED = ACTIVE` · Fases 13C-D `PAUSED` · movimiento real NO habilitado · V5 `NOT STARTED`.
