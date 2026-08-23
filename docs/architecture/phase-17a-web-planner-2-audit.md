# Fase 17A - Auditoría UX/Funcional del Planner Web y Diseño Planner 2.0

**Estado:** auditoría completada. Sin cambios de código (fase de análisis puro). Sin commit.
**Baselines obligatorios:** `1327771` (web persistent project/mission workflow) · `e9e8139` (Web→Flight `.m2d` certified contract — **baseline contractual intocable**).
**Predecesoras:** `phase-16a…16d` (contrato certificado y congelado).
**Restricciones respetadas:** NO `mobile/`, NO DJI/Virtual Stick/13C-D/V5/MissionEngine, NO segundo encoder `.m2d`, NO modificación del contrato certificado sin bug demostrado, NO schema/encoder/reader en 17A.

---

## 1. Objetivo

Map2Drone Web debe permitir **crear, editar, guardar y administrar** proyectos/misiones fotogramétricas con una experiencia comparable a un planner UAV profesional (DJI Pilot Plan / DroneDeploy / Pix4Dcapture como referencia de género), manteniendo el contrato Web→Flight certificado: Flight obtiene misiones por API o importa el mismo `.m2d` offline.

Este documento audita el planner actual punto por punto, analiza el mapa, define el mockup objetivo y propone las fases incrementales 17B–17E.

## 2. Método

Lectura completa del código frontend (`frontend/src`, ~50 archivos) más contratos API relevantes (`endpoints.py`, `schemas.py`) y tipos compartidos (`shared/types/project.ts`). Todos los hallazgos citan archivo:línea verificables. Sin ejecución de gates (no hubo cambios).

## 3. Flujo actual Proyecto → Misión → Planner

```
App.tsx (rutas)
 ├─ "/" Landing · "/privacy" · "/about"
 └─ ProtectedRoute → MainLayout (Sidebar izq. 288px + Outlet + StatusBar)
     └─ /projects y /projects/:projectId  ← ÚNICA ruta del planner (ProjectPage)
         ├─ Sidebar tabs: Projects | Basemap | Missions | Export (+ads, usuario)
         │   ├─ ProjectTree   → CRUD proyectos, navega a /projects/:id
         │   ├─ LayerPanel    → basemap OSM-topo | Satélite | Híbrido
         │   ├─ MissionPanel  → lista/filtro/crear/eliminar misiones del proyecto,
         │   │                  selecciona misión → useMissionLoader restaura estado
         │   └─ ExportPanel   → exportación multi-formato (.m2d nativo primero)
         ├─ Mapa (MapView + DrawingToolbar + DrawLayers + FlightLinesLayer + MeasureInfo)
         └─ PropertiesPanel (derecha 288px): tipo → dron → parámetros → Generate → Save → resultados
```

Observaciones estructurales:

- **La selección de misión vive solo en Zustand** (`missionListStore.selectedMissionId`); la URL nunca incluye la misión. F5 o compartir enlace pierde el contexto de misión (solo sobrevive el proyecto). No hay deep-linking de misión.
- La creación de misión (modal en `MissionPanel`) crea fila vacía y limpia mapa/planner; el nombre se fija al crear y **nunca puede renombrarse** (el primer `Save` autogenera `"${projectName} Mission"` si no había id seleccionado, `useSaveMission.ts:96-105`).
- El estado global se reparte en 8 stores Zustand (projects, missions-list, mission-planning, draw, map, sidebar, turn-radius, export) sin una única "sesión de planificación".

## 4. Auditoría punto por punto

| # | Ítem | Estado actual | Veredicto |
|---|---|---|---|
| 1 | Flujo Proyecto→Misión→Planner | Funcional: crear/seleccionar/eliminar proyecto y misión; cargar misión reconstruye dibujo+params+plan (`useMissionLoader`). Sin deep-link, sin renombrar misión, sin papelera/undo de eliminación (confirm() nativo) | **Base sólida, brechas de gestión** |
| 2 | Mapa y herramientas de dibujo | maplibre-gl + react-map-gl; raster OpenTopoMap (default)/Esri satélite/híbrido; herramientas pan/polygon/rectangle/circle/polyline/measure/delete/import/clear (`DrawingToolbar.tsx:7-19`) | **Falta lo esencial de edición** (ver §5) |
| 3 | AREA_GRID | Dibujo polígono libre/rect/círculo, import GeoJSON/KML/KMZ/SHP/CSV; grid_type simple/cross; área m²/ha en panel | Funciona; **sin orientación**, cross-grid poco explicado |
| 4 | LINEAR_CORRIDOR | Centerline dibujada (polyline) o importada (endpoint `corridorParse`: KML/KMZ/SHP/GPKG/GeoJSON); width_left/right 1–10000 m; longitud/área de corredor en resultados | Funciona bien |
| 5 | Edición posterior de geometría | **INEXISTENTE**: una figura completada solo puede borrarse entera (`useDrawTools` nunca entra en `drawMode:'editing'`; `updateFeature`/`selectedFeatureId` sin llamador efectivo). Reabrir misión redibuja el polígono como genérico (pierde procedencia rect/círculo, `useMissionLoader.ts:59`) | **GAP CRÍTICO** |
| 6 | Selección drone/cámara | Cascada fabricante→modelo desde DB real; cámara derivada del dron (texto). Sin tarjeta de especificaciones (sensor/GSD teórico) ni búsqueda | Suficiente, mejorable |
| 7 | Altura | Input numérico 10–500 m step 5 + modo Takeoff/AGL | OK (sin slider ni presets fotogramétricos) |
| 8 | GSD | Solo **salida** (resultado engine). No hay GSD objetivo inverso (altitud sugerida para GSD deseado) | GAP menor de UX experta |
| 9 | Overlap/sidelap | Inputs frontales 50–95 %, lateral 30–90 % | OK |
| 10 | Orientación/azimuth del grid | **NO existe**: el sweep lo calcula el engine; el usuario no puede rotar la retícula (ni rotando el polígono — herramienta inexistente) | **GAP profesional clave** (solucionable client-side sin contrato: rotar vértices antes de enviar) |
| 11 | Velocidad | Solo salida `recommended_speed_ms`; override existe únicamente dentro de Turn Radius avanzado (afecta cálculo de giros, no el plan enviado) | GAP medio |
| 12 | Captura TIME/DISTANCE/NONE | Backend certificado 16C (**Literal en GridRequest/CorridorRequest**) pero **la UI jamás envía `capture_mode`** — grep: cero referencias fuera de tipos/Litchi. El modo TIME implícito siempre; NONE/DISTANCE inalcanzables desde Web | **GAP CRÍTICO: funcionalidad certificada invisible** |
| 13 | Radios de giro AUTO/MANUAL/NONE | Panel completo post-Generate (modo, radio manual, velocidad override, factor seguridad, clearance, a_lat, mín/máx; estado VALID/CONSTRAINED; geometría de arcos/buffer en mapa; recomputo local 350 ms) | Buen módulo; **solo visible tras Generate** y su estado no se persiste/restaura |
| 14 | Waypoints | Marcadores numerados + etiqueta altitud sobre el mapa (`FlightLinesLayer`); **no clicables**, sin inspección, sin lista lateral, sin reordenar/insertar/mover | GAP medio-alto |
| 15 | Estimaciones distancia/duración/fotos/baterías | Bloque resultados: distancia, tiempo (min), fotos, baterías, GSD, footprint, spacings, CRS + tarjeta de captura con estado semáforo y copiar-configuración | Contenido completo, presentación mejorable |
| 16 | Warnings y restricciones | Lista cruda `⚠ texto` naranja bajo resultados (`PropertiesPanel.tsx:661-667`); sin severidad, sin códigos, sin anclaje a mapa/parámetro causante | GAP medio |
| 17 | Generate | Valida dron+cámara y centroline; llama `/planning/{grid,corridor}`; guarda snapshot de inputs para frescura del bloque de captura | OK; **sin fitBounds al resultado** (solo import/reopen hacen zoom) |
| 18 | Save | Botón explícito desacoplado (15B); guarda geojson+params+grid_result; dirty tracking con guard en navegación/cambio de misión | OK; `parameters_json` **no persiste** grid_type, configuración de giros, ni (futuro) capture_mode → reopen pierde esas decisiones |
| 19 | Reopen/Edit | Restaura variante, geometría, params, plan y hace fitBounds | Casi completo; ver gaps §5 (estado TR/grid_type/procedencia) |
| 20 | Export .m2d | Panel dedicado: gate (proyecto+misión+UMM persistido+limpio), resumen previo, formato nativo preseleccionado, checks de compatibilidad por formato, progreso, disclaimer legal | **El módulo más maduro** |
| 21 | Visualización ruta final | Líneas de escaneo verdes, giros naranja punteado, triggers de foto ámbar, polígono corredor, centroline roja, arcos/buffer de giro magenta, waypoints numerados con altitud | Rico en capas; sin leyenda, sin toggle por capa, marcadores no interactivos |
| 22 | Desktop/Tablet/Mobile | **Solo landing/auth tienen media queries.** El planner es desktop-only de facto: sidebar fija 288px + panel fijo 288px + toolbar flotante; en <1024px queda ~pantalla útil mínima; touch sin targets adaptados | **GAP CRÍTICO responsive** |

### 4.1 Bugs/defectos detectados (sin cambiar código en 17A)

1. **Snap roto:** el botón ⚡ activa `activeTool='snap'`, pero `useDrawTools` usa un `snapEnabledRef` local inicializado en `false` que **nadie sincroniza** con `toggleSnap()` del store (`useDrawTools.ts:7,29`). Además `'snap'` cae al camino genérico creando features tipo `'snap'` que no renderizan geometría (basura en estado).
2. **Atajo Delete muerto:** `handleKeyDown` elimina `selectedFeatureId`, pero nada lo establece nunca (solo se setea a null) → imposible borrar con teclado.
3. **Herramienta waypoint fantasma:** `drawStore`/`useDrawTools` soportan `type:'waypoint'` pero la barra no expone el botón.
4. **Measure contamina el dibujo:** los segmentos de medición (`type:'line'`) permanecen en `features` y se renderizan azul como límites de área, confundibles con el perímetro real.
5. **Dirty falso al cargar:** `setGridResult` marca `dirty:true` incluso cuando la carga proviene de `useMissionLoader` (corregido después con `markSaved`, pero cualquier re-set intermedio dispara guards de confirmación).
6. **Mezcla de idiomas ES/EN** sistemática en la UI ("Aeronave"/"Flight Parameters", "Guardada ✓"/"Generate") — inconsistencia perceptible de producto.

## 5. Gap analysis del mapa vs. planner UAV profesional

Referencias de género: DJI Pilot 2 (Mission Planning), DroneDeploy, Pix4Dcapture, UgCS.

| Capacidad profesional | Estado Map2Drone | Acción propuesta (fase) |
|---|---|---|
| Selección de figura + handles de vértice arrastrables (mover/añadir/eliminar vértices) | Ausente | **17B** — editor geométrico sobre GeoJSON propio (turf disponible) |
| Mover figura completa / rotar | Ausente | **17B** mover · **17C** rotar (= orientación de retícula sin tocar backend) |
| Fit/zoom a la misión (botón + tras Generate) | Solo en import/reopen | **17B** — botón "Zoom a misión" + auto-fit opcional tras Generate |
| Información de misión SOBRE el mapa (chip con ha, fotos, tiempo, baterías; escala ya existe) | Todo en panel derecho | **17B/17C** — HUD overlay superior |
| Leyenda y toggles de capas (scan/triggers/giros/waypoints) | Colores fijos sin explicación | **17B** — legend + layer toggles |
| Separación visual Parámetros vs Resultados | Un solo scroll mezclado en PropertiesPanel | **17C** — panel con pestañas/secciones colapsables (Plan ⇄ Resultados) |
| Snap/orthogonal guides al dibujar | Roto (§4.1) | **17B** — reimplementar con tolerancia px→metros |
| Undo/Redo de dibujo | Ausente | **17B** (historial en drawStore) |
| Click en waypoint → ficha (índice, alt, heading, speed, curva, foto #) | Ausente | **17B** popup + **17C** lista vinculada bidireccional |
| Estimación de GSD objetivo ↔ altitud sugerida | Ausente | **17C** (cálculo local, mismo motor matemático que `captureInterval.ts`) |
| Experiencia tablet/touch | Nula | **17E** |

## 6. Contrato certificado: compatibilidad de Planner 2.0

Regla 17A: **nada de esto toca `M2dExporter`, `M2dReader` ni schemas**. Análisis de cabida:

- **`capture_mode` (TIME/DISTANCE/NONE):** ya existe en `GridRequest`/`CorridorRequest` (certificado 16C), fluye a `parameters.capture_mode` + `capture_plan` del UMM y está congelado en la tabla 16D §8.2 (REQUIRED*). Exponerlo en UI = **solo frontend**, riesgo contractual cero.
- **Orientación de retícula:** opción recomendada **client-side** — herramienta "rotar polígono" que transforma vértices antes del POST; el engine recibe un polígono ya rotado (patrón idéntico al rect/círculo actuales que se expanden a polígono). Alternativa futura (17D+, requiere backend): parámetro opcional `grid_angle_deg` → aparecería como clave nueva en `parameters.*` del UMM; los readers actuales ignoran claves desconocidas ⇒ aditivo y compatible, pero exige re-certificar matriz → posponer.
- **Velocidad del plan:** hoy el engine decide. Un override exigiría parámetro opcional backend (misma lógica aditiva que azimuth). En 17B/17C se mantiene "recomendada + explicación"; el override de velocidad queda como candidato 17D con decisión explícita de contrato.
- **Persistencia de decisiones de UI** (grid_type, config de giros, capture_mode elegido): cabe íntegro en `parameters_json` de la MISMA fila de misión (columna existente, JSON libre). No altera blob UMM ni `.m2d`.

**Conclusión:** Planner 2.0 completo (excepto overrides backend opcionales diferidos) es construible **sin tocar el contrato congelado 16D**. `e9e8139` queda como baseline contractual de toda la Fase 17.

## 7. Mockup textual de la interfaz objetivo

### 7.1 Desktop ≥1280px (layout de 3 columnas)

```
┌──────────────────────────────────────────────────────────────────────────────┐
│ TopBar: [☰] logo Map2Drone   ▸ Proyecto: Viñedo Norte ▸ Misión: Cuadro 3 [v2]│
│         …………………… breadcrumb editable (renombrar misión inline) ……  [🌙][user]│
├──────────┬──────────────────────────────────────────────────┬───────────────┤
│ Sidebar  │                 MAP CANVAS                       │ Inspector     │
│ (280px,  │                                                  │ (320px,       │
│ colaps.) │  ┌─ HUD misión (overlay sup-centro) ─────────┐  │ pestañas)     │
│          │  │ 📐 12.4 ha · 📷 3,214 fotos · ⏱ 84 min    │  │               │
│ [📁][🗺️] │  │ 🔋 2 baterías · 📏 41.2 km · GSD 2.1 cm   │  │ ┌───────────┐ │
│ [✈️][📤] │  └────────────────────────────────────────────┘  │ │ PLAN│RES. │ │
│          │                                                  │ └───────────┘ │
│ Proyectos│ ┌─ Toolbar dibujo (grupos, izquierda) ─┐        │  PESTAÑA PLAN │
│ ├ ViñedoN│ │ ✋ Pan   ⬡ Polígono  ▭ Rect  ◯ Círculo│       │  ┌ Aeronave ┐ │
│ │ └ Cuadr│ ├───────────────────────────────────────┤      │  │ fabricante│ │
│ └ Olivar │ │ 〰 Corredor  📐 Medir  ↺ Rotar        │      │  │ modelo    │ │
│          │ ├───────────────────────────────────────┤      │  │ cámara ⓘ  │ │
│ Misiones │ │ ✥ Seleccionar/editar  ⚡ Snap  🗑 Del │      │  └───────────┘ │
│ ├ Cuadr.3│ ├───────────────────────────────────────┤      │  Altitud [120] │
│ └ Lin.01 │ │ 📂 Importar   ✕ Limpiar   ↩ ↪ (undo)  │      │  Overlap F[75] │
│ (filtro) │ └───────────────────────────────────────┘      │  Overlap L[65] │
│ [+Nueva] │                                                  │  Modo captura  │
│          │        (polígono azul + retícula verde           │  [TIEMPO|DIST|∅]│
│ Basemaps │         triggers ámbar, giros magenta,           │  Giros[AUTO|M|∅]│
│ ◉ Satelite│          waypoints numerados clicables)         │  (corredor: W) │
│ ○ Topo   │                                                  │  ───────────── │
│ ○ Híbrid │                              ┌─ Controles ─────┐│  [⚡ GENERATE] │
│          │                              │ ➕ ➖ ⤢ fit 🧭  ││  [💾 GUARDAR ] │
│          │                              └─────────────────┘│  estado: ✓sinc │
│ usuario  │  ┌─ Leyenda (overlay inf-der, colapsable) ────┐ │               │
│ [Salir]  │  │ ── escaneo · ┄ giro · ● foto · ◉ WP       │ │               │
├──────────┴──┴────────────────────────────────────────────┴─┴───────────────┤
│ StatusBar: lat/lon cursor · escala · EPSG · CRS · warnings activos (badge)  │
└──────────────────────────────────────────────────────────────────────────────┘
```

Comportamientos clave del mockup:

- **TopBar** con breadcrumb `Proyecto › Misión (v2)` — renombrar misión con doble clic; versión visible; menú ☰ colapsa sidebar.
- **HUD de misión sobre el mapa:** chips con las métricas del resultado vigente; clic en chip → abre pestaña RESULTADOS. Desaparece si no hay plan.
- **Toolbar agrupada** con separadores, tooltips + atajos (V=pán, P=polígono, R=rect, C=círculo, L=línea, M=medir, E=editar, Esc=cancelar, Enter=cerrar, Supr=borrar selección, Ctrl+Z/Y undo-redo).
- **Inspector con 2 pestañas:**
  - *PLAN:* secciones colapsables — Aeronave (tarjeta con sensor/tamaños/GSD teórico), Geometría (tipo, orientación con slider/grados cuando exista rotación, anchos de corredor), Vuelo (altitud con slider+número, overlaps con presets "Fotogrametría 75/65", "Rápida 70/60"), Captura (**segmented control TIEMPO | DISTANCIA | DESACTIVADA** — expone el `capture_mode` certificado; DISTANCIA muestra el espaciado requerido calculado), Giros (AUTO/MANUAL/NINGUNO), acciones GENERATE/GUARDAR con estado de sincronización.
  - *RESULTADOS:* métricas grandes (fotos, ha, minutos, baterías), tarjeta de captura semáforo actual, radio de giro con detalles, tabla compacta de waypoints (virtualizada; fila↔mapa bidireccional), warnings agrupados por severidad con icono y acción ("ajustar overlap").
- **Waypoints interactivos:** hover resalta; clic abre mini-popup (WP 47/140 · 120 m · 8.2 m/s · hdg 90° · curva 3.1 m · foto sí/no) con botón "centrar".
- **Controles de mapa:** zoom +/−, botón FIT a la misión, brújula; basemap switcher rápido (miniaturas) además del tab.
- **Leyenda** explicando cada color de capa + toggles por capa.
- **Ads** relegados al pie de Sidebar (fuera del canvas de trabajo y del Inspector).

### 7.2 Tablet 768–1279px

- Sidebar → drawer superpuesto colgable (☰); Inspector → panel deslizante inferior-derecho a 360px, colapsable a una pastilla flotante "Plan ▾".
- HUD de misión compacto (2 chips + overflow "+5").
- Toolbar de dibujo horizontal abajo-centro (thumb-friendly, targets 44px).

### 7.3 Mobile <768px

```
┌────────────────────────┐
│ ☰ Cuadro 3 · v2   [💾] │  ← appbar
│ ┌────────────────────┐ │
│ │ HUD: 12.4ha·3214📷 │ │  ← chip único expandible
│ └────────────────────┘ │
│                        │
│        MAPA            │  ← ocupa todo; gestos táctiles
│   (toolbar flotante    │
│    circular inferior:  │
│    ✥ dibujar · ⤢ fit)  │
│                        │
│ ┌─ Bottom Sheet ─────┐ │
│ │ [Plan][Resultados] │ │  ← arrastrable (25%⇄60%⇄90% vh)
│ │ formularios apilad.│ │
│ └────────────────────┘ │
└────────────────────────┘
```

- Bottom sheet con snap-points; el mapa nunca queda totalmente cubierto.
- Dibujo táctil: toque-a-toque para vértices (sin dblclick; botón "✓ Listo" flotante cierra figuras), long-press = menú contextual (editar/borrar).

## 8. Propuesta de fases incrementales

> Regla transversal a todas: **e9e8139 intocable**; cada fase termina con gates completos (pytest, vitest+typecheck+build, jvmTest, ambas variantes móviles) aunque solo cambie frontend — el costo es bajo y protege el contrato.

### 17B — Núcleo de interacción con el mapa (editor geométrico)

**Alcance:** selección de figuras; edición de vértices (mover/añadir/eliminar) con handles; mover figura completa; reimplementar snap (px→m, sync store-ref real); undo/redo en drawStore; herramienta waypoint expuesta o eliminada; fix Delete-shortcut (selección real por clic); measure aislado del dibujo (capa propia, estilo distintivo, auto-limpieza); botón FIT + auto-fit configurable tras Generate; leyenda + toggles de capas; waypoints clicables con popup.

**Archivos:** `modules/map/useDrawTools.ts`, `drawStore.ts`, `DrawLayers.tsx`, nuevos `VertexHandles.tsx`, `MapLegend.tsx`, `WaypointPopup.tsx`; `FlightLinesLayer.tsx` (interactividad); `DrawingToolbar.tsx` (agrupar/undo-redo); `store.ts` (map).

**Riesgos:** regresiones en generación (el polígono editado debe seguir llegando exactamente igual al backend); rendimiento de handles con círculos (36 pts). Mitigación: tests unitarios de transformaciones geométricas con @turf + fixtures E2E del pipeline (paridad con fixtures16a reutilizable).

**Tests:** unitarios de edit-ops (mover/añadir/quitar vértice, undo stack), snap tolerance, fit-bounds math; vitest de DrawingToolbar; prueba de integración "editar→generate→save→export .m2d byte-parity vs fixture equivalente".

**Aceptación:** editar un vértice de un polígono guardado y regenerar produce plan válido; snap funciona; Ctrl+Z deshace cada operación; ningún warning de consola; suite existente verde.

### 17C — Formulario Planner 2.0 y separación Plan/Resultados

**Alcance:** exponer `capture_mode` (TIME/DISTANCE/NONE) conectado al backend certificado 16C (incluye DISTANCE mostrando espaciado requerido y NONE explicando que el engine sigue informando su intervalo); Inspector con pestañas PLAN/RESULTADOS y secciones colapsables; presets de overlaps; tarjeta de aeronave con specs; GSD-objetivo informativo (altitud sugerida para GSD deseado — cálculo local espejo); warnings estructurados (severidad + acción); rotación de polígono client-side (herramienta Rotar: orienta la retícula sin backend); HUD de misión sobre el mapa; tabla de waypoints virtualizada vinculada al mapa; idioma unificado (ES por defecto, tokens i18n).

**Archivos:** `PropertiesPanel.tsx` (split en `PlanTab.tsx`/`ResultsTab.tsx`), `planningStore.ts` (añadir captureMode/gridType al estado y snapshot), `useSaveMission.ts` (persistir grid_type/capture_mode/config giros en parameters_json), `useMissionLoader.ts` (restaurarlos), nuevo `MissionHud.tsx`, `WarningsList.tsx`, `WaypointTable.tsx`, `RotateTool.tsx`; `api.ts` (tipar capture_mode en requests).

**Riesgos:** duplicar semántica de captura (UI debe respetar regla 15D/16C: bloque backend autoritativo post-Generate, espejo vivo al cambiar inputs); rotación client-side cambia el polígono enviado (debe quedar documentado que el área rotada es la enviada). Mitigación: reusar `captureSnapshot`; tests de paridad con requests de fixtures16a SIN rotación deben salir byte-idénticos.

**Tests:** vitest del segmented control y de construcción de request (assert `capture_mode` presente/ausente según selección); test de round-trip save→load de nuevos campos; test de rotación (área invariante, vértices rotados correctamente).

**Aceptación:** usuario puede crear misión AREA_GRID+NONE y CORRIDOR+DISTANCE desde la UI y exportar `.m2d` cuyo payload contiene `capture_plan` correcto (validado contra fixtures F6/F7 conceptualmente); resultados nunca mezclados con formulario; HUD refleja métricas.

### 17D — Gestión de proyectos/misiones y ciclo de vida

**Alcance:** deep-linking `/projects/:pid/missions/:mid` (selección por URL, restore completo); renombrar misión; duplicar misión; restauración integral de estado al reopen (grid_type, giros, capture_mode, procedencia rect/círculo del polígono guardado); guard dirty global (beforeunload + navegación interna coherente); historial ligero de versiones (v1/v2 visible, ya existe `mission_version`); autosave de borrador en localStorage por misión (recuperación ante cierre accidental).

**Archivos:** `App.tsx` (rutas), `ProjectPage.tsx`, `MissionPanel.tsx`, `missionListStore.ts`, `useMissionLoader.ts`, `useSaveMission.ts`, `sidebarStore.ts`; posible `draftStore.ts`.

**Riesgos:** colisiones URL/store al refrescar; autosave vs dirty-guard (definir precedencia). Mitigación: normalizador único de carga (una sola función hidrata URL→stores).

**Tests:** vitest de rutas y guards; test de restore completo comparando estado pre/post reload; E2E manual scriptado en doc.

**Aceptación:** refrescar con misión abierta la restaura íntegra; renombrar/duplicar operativos; ninguna pérdida silenciosa de trabajo.

### 17E — Responsive tablet/mobile y pulido visual

**Alcance:** breakpoints 1280/1024/768/480; sidebar→drawer; inspector→bottom sheet (mobile) / panel deslizable (tablet); toolbar táctil (targets ≥44px, cerrar figuras con botón en touch); HUD compacto; sustitución de emojis por icon library consistente (lucide-react u otro, decisión en la fase); revisión de ads (ubicaciones no intrusivas); accesibilidad básica (focus rings, aria-labels en toolbar).

**Archivos:** `MainLayout.tsx`, `Sidebar.tsx`, `PropertiesPanel`/tabs, `DrawingToolbar.tsx`, `index.css` (tokens responsive), nuevos hooks `useBreakpoint.ts`, `useIsTouch.ts`.

**Riesgos:** reflow del mapa (resize observers); gestos táctiles vs navegación maplibre. Mitigación: probar en Chrome DevTools device emulation + un dispositivo real.

**Tests:** vitest smoke por breakpoint; checklist manual tablet/mobile documentada.

**Aceptación:** planificación completa posible en tablet sin teclado; mobile permite revisar misión y ajustes menores; cero solapamientos UI/mapa.

### Fuera de alcance declarado de Fase 17 (posibles 18+)

Override de velocidad del plan y `grid_angle_deg` server-side (ambos exigen parámetro opcional backend + mini-recertificación de matriz), terreno 3D/perfiles de elevación, planificación multi-misión/lote, KML de restricciones de airspace, colaboración/compartir enlaces públicos.

## 9. Criterios de aceptación globales de la Fase 17

1. Ningún cambio de bytes en `M2dExporter`/`M2dReader`/schemas durante 17B–17E salvo bug demostrado (entonces: fase de parche contractual propia con recertificación).
2. Los exports `.m2d` generados tras cualquier refactor de UI siguen siendo válidos lado Flight (suites WebInterop16b/16c verdes sin modificación).
3. Paridad de requests: los flujos equivalentes a fixtures F1/F2/F5/F6/F7 producen planes idénticos (geometría/captura) a los certificados.
4. Gates completos verdes al cierre de cada fase.
5. Toda funcionalidad nueva de captura pasa por la misma regla autoritativa 16C (bloque del engine manda tras Generate; espejo vivo solo mientras hay inputs frescos).

## 10. Conclusión

El planner actual tiene un pipeline normativo excelente (herencia 15B–16D) y un módulo de exportación maduro, pero la experiencia de **planificación** está a mitad de camino: geometría no editable, capacidades certificadas invisibles (`capture_mode`), sin orientación de retícula, sin información sobre el mapa, sin responsive y con defectos de interacción (snap/undo/selección). El plan 17B→17E ataca primero los fundamentos de mapa, luego el formulario y la separación Plan/Resultados, después el ciclo de vida de datos y finalmente el alcance multidispositivo — todo ello **sin tocar el contrato certificado**, usando metadata opcional existente (`parameters_json`) y, solo si el producto lo exige más adelante, claves aditivas evaluadas con recertificación.

**PLANNER_2_0_AUDIT = DELIVERED**
**WEB_TO_FLIGHT_M2D_INTEROPERABILITY = CERTIFIED (intacto)**
