# Fase 17E — Planner 2.0: Responsive + Visual Polish + Baseline Audit

Estado: COMPLETADA (pendiente commit)
Alcance: frontend únicamente. Sin cambios de contrato `.m2d`, sin cambios de
backend, sin capacidades nuevas de planificación.

## 1. Arquitectura responsive

Tres regímenes de layout sobre una única fuente de verdad:

| Régimen | Ancho | Shell |
|---|---|---|
| `desktop` | ≥1024 px | Sidebar estático \| Mapa \| Inspector estático (como siempre) |
| `tablet` | 768–1023 px | Mapa a pantalla completa + top bar flotante; sidebar e inspector como drawers |
| `compact` | <768 px | Igual que tablet; toolbar del mapa con overflow ⋯ y leyenda colapsada |

Piezas nuevas:

- `shared/utils/responsive.ts` — lógica **pura** testeable:
  - `classifyViewportWidth(w)` → `'compact' | 'tablet' | 'desktop'`
    (bordes exactos: 767/768 y 1023/1024).
  - `splitToolbar(tools, bp)` → `{ inline, overflow }`. En compact los tools
    secundarios (`circle`, `measure`, `import`, `clear`) pasan al menú ⋯;
    select/polygon/polyline/fit/delete/snap/undo/redo permanecen inline.
  - `toolButtonSizeFor(bp)` → 40 px compact / 32 px desktop.
  - `isEscapeKey`, `shouldShowDraftBanner`.
- `shared/hooks/useBreakpoint.ts` — hook reactivo (`resize` con cleanup) +
  `useEscapeKey(active, handler)` (listener con cleanup) +
  `currentBreakpoint()` snapshot para efectos/handlers no reactivos.
- `app/layouts/uiStore.ts` — estado de drawers (`inspectorOpen`,
  `sidebarOpen`) puramente presentacional: **ningún dato de planificación vive
  aquí**, así desktop/tablet/compact reusan exactamente los mismos stores.

### Desktop

Igual al shell histórico: `<Sidebar variant="static"> | <Outlet> |
<PropertiesPanel>`.

### Tablet / compact

- `MainLayout` renderiza un top bar contextual (h-12) con botón ☰
  (`sidebar-open`) + logo; el mapa ocupa el resto.
- Sidebar se convierte en drawer izquierdo (`fixed inset-y-0 left-0 z-40`)
  con backdrop clicable, botón ✕ y cierre por Escape.
- El inspector es propiedad de `ProjectPage`: botón flotante 🧭
  (`data-testid="inspector-open"`, esquina superior derecha) abre un drawer
  derecho (`data-testid="inspector-drawer"`, w-80 máx 88vw) con backdrop,
  ✕ y Escape.
- Deep-link directo en tablet/compact: al terminar la restauración (17D)
  se llama `openInspector()` automáticamente — el plan restaurado es visible
  sin buscar paneles (requisito §11).

## 2. Jerarquía visual del planner (§3–§4)

`PropertiesPanel` reestructurado:

1. **Header = contexto compacto**: `Proyecto › Misión` truncado en una línea
   (`data-testid="planner-context"`), debajo chips `Área|Corredor` + estado.
   Se eliminó el título redundante "Propiedades de misión".
2. `DraftRecoveryBanner` (17D) sigue encima de las tabs, no bloqueante.
3. Tabs PLAN | RESULTADOS sin cambios de semántica.
4. **PLAN**: contenido scrollable (secciones 17C intactas) + **footer sticky**
   `data-testid="plan-actions"` con banner stale, error, Generar/Regenerar
   (azul) y Guardar (verde) siempre visibles sin depender del scroll.
5. RESULTADOS legible en drawer: `ResultsView` scrollea dentro del flex;
   tabla de waypoints con max-h propia.

## 3. Estados normalizados (§9)

`modules/planning/plannerStates.ts` — unión puramente presentacional
construida **encima** de `missionStatusOf` (17C); no hay estados nuevos de
backend:

```
no-geometry → ready → generating → plan-generated ⇄ stale ⇄ generating…
                                  └→ saving → saved
error (prioridad menor que acciones transitorias)
```

Prioridad: `generating > saving > error > estados de resultado`. Cada estado
tiene label ES único + color (`PLANNER_UI_STATE_META`), probado con matriz
completa en `responsive.test.ts`. El header usa este meta vía
`plannerUiStateOf(...)`.

## 4. Warnings unificados (§8)

`shared/components/EngineNotice.tsx` — lista única de avisos con nivel
(`warning|error|info`), texto ES principal y detalle técnico original dentro
de `<details><summary>Detalle técnico</summary>` solo cuando aporta valor
diagnóstico. Reemplaza los bloques duplicados de:

- `ResultsView` (avisos del motor grid/corredor + avisos de giros), vía
  `translateEngineWarning` → notice (traducido mantiene el técnico plegado).
- `ExportPanel` (readiness de formatos): códigos duros
  (`not_a_mission`, `no_mavlink_framing`) → nivel `error`; resto `warning`.

## 5. Toolbar del mapa responsiva (§5)

- Tamaños táctiles ≥40 px en compact (32 px desktop), atributos
  `aria-label` + `aria-pressed` + anillo `focus-visible` en todos los botones.
- Overflow ⋯ (`data-testid="toolbar-overflow-toggle"`) solo en compact,
  calculado por `splitToolbar` (puro, testeado).
- En compact el contenedor baja a `top:56px` para no quedar bajo el top bar;
  `max-h` + scroll interno de seguridad.
- Leyenda colapsable en compact: chip "▦ Leyenda" (`map-legend-toggle`)
  que expande el panel; en desktop sigue siempre visible.
- HUD de mapa (17C) sin cambios; ninguno de los overlays cubre geometría por
  defecto en compact.

## 6. Pulido de cards y touch targets (§6–§7)

- `MissionPanel`: acciones Renombrar/Duplicar/Eliminar **siempre visibles**
  (antes `opacity-0 group-hover:` — inutilizables en touch).
- `ProjectTree`: íconos editar/eliminar del proyecto igualmente visibles.
- Modal "Nueva misión" cierra con Escape; inputs de renombrado ya lo hacían.
- `NavGuardDialog` ahora `role="alertdialog"` + `aria-modal` + cierre por
  Escape (= Cancelar, mantiene al operador en el planner).

## 7. Accesibilidad (§10)

- Todos los icon-buttons críticos tienen `aria-label` (☰, ✕, 🧭, tema,
  overflow, leyenda, logout, tabs).
- `focus-visible:ring` en tabs del sidebar, botones de toolbar, Generar/
  Guardar, cerrar inspector.
- Escape consistente: NavGuardDialog, modal nueva misión, drawers
  (sidebar/inspector), edición inline (preexistente).
- Estados no dependen solo de color: labels textuales ("Cambios sin
  guardar", "Guardada ✓", chips Área/Corredor).

## 8. Auditoría técnica final (§12)

Verificaciones ejecutadas sobre todo `frontend/src`:

- `console.log` — **0 ocurrencias**.
- Listeners globales — solo 2 (`keydown` MapView, `beforeunload`
  ProjectPage); ambos con cleanup verificado en su `useEffect`.
- Strings EN residuales — corregidas: tabs del Sidebar
  (Proyectos/Mapa base/Misiones/Exportar) y StatusBar ("N proyectos").
  Barrido posterior: 0 strings EN visibles al operador.
- Alert EN → ES en importación de polígonos de DrawingToolbar.
- Estado duplicado — `gridType` única fuente desde 17C; sin snapshots
  residuales. Deuda documentada (no tocada): `turnRadiusStore.result`
  coexiste con `gridResult.turn_radius_result` por diseño (endpoint
  independiente de preview).
- Componentes muertos — `LayerPanel`, `MeasureInfo`, `AboutPage`,
  `PrivacyPage` todos referenciados en rutas o panels activos.
- Colores hard-coded: se mantienen los hex de marca (#4f8cff/#00c853/#ff5252…)
  ya existentes; migrarlos a CSS vars completos quedó como deuda (no era un
  fix pequeño demostrable y el riesgo/beneficio no acompaña en esta fase).

## 9. Tests y verificación (§13)

Nueva suite `frontend/src/modules/planning/responsive.test.ts` (12 tests):

1. Clasificación de breakpoints con bordes exactos.
2. Toolbar: desktop/tablet sin overflow; compact conserva el núcleo y manda
   solo secundarios a ⋯; tamaños táctiles ≥40.
3. Matriz completa de estados Planner (los 8) + prioridad transitorias/error.
4. Labels ES únicos con color por estado.
5. Drawers del shell (apertura/cierre/toggle, independencia sidebar/inspector).
6. Deep-link en compacto (clasificación independiente del layout — regresión).
7. Visibilidad del banner de draft.
8. Helper de teclado (`isEscapeKey`).

Regresiones: suites completas de 17B (editor), 17C (plannerForm) y 17D
(lifecycle) ejecutadas junto a las nuevas.

Gates finales:

| Gate | Resultado |
|---|---|
| vitest | **168/168** (156 previos + 12 nuevos) |
| typecheck (`tsc --noEmit`) | limpio |
| build (vite) | OK |
| pytest backend (incluye interop `.m2d`) | **397 passed** |

## 10. Deuda restante (no bloqueante)

- Tokens de color centralizados (CSS vars para acentos) — refactor cosmético.
- Drawer del inspector no recuerda su estado entre sesiones (por diseño:
  cada entrada recalcula según breakpoint).
- Tests de integración visual real (Playwright/screenshots) fuera de alcance
  de esta fase; la cobertura responsive actual es a nivel de módulos puros.

## Veredicto baseline

```text
PLANNER_2_0_BASELINE = READY
```

El planner cumple los requisitos funcionales de Planner 2.0 definidos para el
núcleo de escritorio: editor geométrico profesional (17B), formulario y
resultados con trazabilidad total (17C), ciclo de vida proyecto/misión con
drafts y navegación protegida (17D), y shell responsive con pulido/accesible-
ibilidad (17E). Contrato `.m2d`, motores de física y suite backend intactos
(397/397). Listo como base estable para las siguientes fases.
