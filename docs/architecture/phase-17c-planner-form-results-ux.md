# Fase 17C — Planner Form 2.0 + Capture Modes + Mission Results UX

**Estado:** Implementada · Gates verdes · **NO COMMITEADA**
**Base:** trabajo Fase 17B sin commitear sobre `e9e8139` (contrato `.m2d` certificado intacto)
**Alcance:** solo frontend + persistencia en `parameters_json`. **Cero cambios** en backend, schema,
M2dExporter, m2d-core, Flight, Mobile o MissionEngine.

---

## 1. Resumen

El panel lateral pasa de una lista plana a un flujo **PLAN | RESULTADOS** con organización
progresiva, y expone por fin las decisiones certificadas del contrato de Fase 16C:

| Decisión | Antes (17B) | Después (17C) |
|---|---|---|
| Capture Mode | No existía en UI | TIME / DISTANCE / NONE con valores del motor |
| Orientación grid | Solo `rotation_deg` óptimo automático | AUTO o grados manuales 0–359 |
| Giros | Panel técnico suelto | Sección "Giros" integrada + traducción de avisos |
| Resultados | Bloque "Grid Results" mezclado | Pestaña RESULTADOS con métricas y tabla de waypoints |
| Estado de misión | dirty / guardada | 5 estados explícitos incl. "Regenerar" |
| HUD | Ninguno | Barra colapsable sobre el mapa |

## 2. Arquitectura

### 2.1 Módulo puro nuevo — `modules/planning/generateRequest.ts`

Único lugar donde vive el mapeo UI → request → presentación:

- `buildGridRequest` / `buildCorridorRequest`: construyen los payloads certificados
  (`capture_mode`, `rotation_deg`, `grid_type`, `turn_radius`). El polígono se cierra para el
  motor y **la geometría fuente nunca se muta**: la orientación viaja como `rotation_deg` y el
  motor rota el barrido server-side.
- `normalizeRotationDeg`: cualquier entrada → entero 0–359; `null` = AUTO.
- `formatOrDash`: ausencia → `'—'`. Nunca inventa ceros.
- `missionStatusOf` + `MISSION_STATUS_META`: matriz de estados K.
- `translateEngineWarning`: avisos reales del motor (giros/elevación) a español de operador;
  si no hay traducción conocida devuelve `null` y la UI muestra el texto técnico original.
- `serializePlannerParams` / `parsePlannerParams`: ida y vuelta simétrica para
  `parameters_json` (solo decisiones del planner, **no** copia del UMM).
- `captureSummaryRows`: filas de captura por modo — TIME muestra intervalo recomendado +
  espaciado resultante; DISTANCE el espaciado requerido; NONE un único
  "Captura automática: Desactivada".

### 2.2 `planningStore` v2

Nuevos campos: `captureMode` (default `'TIME'`, comportamiento histórico), `gridRotationDeg`
(`null` = AUTO), `gridType` (migrada desde estado local del panel para poder persistirla),
`resultStale`, `selectedWaypointIndex`.

Semántica:

- Cualquier setter de input marca `dirty: true`; si existe `gridResult` además `resultStale: true`.
- `setGridResult` limpia `resultStale` y la selección de waypoint, deja `dirty: true` (hay que guardar).
- `hydrateMission` restaura todo (incluidos los tres campos nuevos) con `dirty=false`,
  `stale=false` — reabrir una misión jamás la marca sucia.
- Selección de waypoint es inspección pura: no toca flags.
- `selectEngineCapture`: el bloque de captura del motor solo se confía si `!resultStale`.

### 2.3 Componentes

| Archivo | Rol |
|---|---|
| `PropertiesPanel.tsx` (reescrito) | Shell + tabs PLAN/RESULTADOS + secciones progresivas |
| `CaptureModeCard.tsx` (nuevo) | Selector TIME/DISTANCE/NONE + hint + valores motor o "estimación local" pre-generar |
| `ResultsView.tsx` (nuevo) | Métricas con `'—'`, resumen captura, avisos traducidos, giros aplicados |
| `WaypointTable.tsx` (nuevo) | Tabla # / Lat / Lon / Alt / Rumbo / Curva / Acción, solo lectura, sincronizada |
| `MapHud.tsx` (nuevo) | Altura · GSD · Distancia · Tiempo · Fotos, colapsable (persistencia de colapso en localStorage — opción de sesión, no parámetro de misión) |
| `FlightLinesLayer.tsx` (editado) | La selección de marker vive en `planningStore` (antes estado local) → sync bidireccional con la tabla |

Eliminado: `CaptureIntervalCard.tsx` (reemplazado por CaptureModeCard + ResultsView; sus utilidades
`captureInterval.ts` siguen vivas con sus 52 tests).

## 3. Requisitos → implementación

### A. PLAN | RESULTADOS y organización progresiva ✓
Secciones PLAN en orden: Misión → Aeronave/Cámara → Geometría → Fotogrametría → Anchos
(corredor) → Vuelo → Captura → Giros → Generar/Guardar. RESULTADOS se habilita al existir plan;
tras generar se cambia automáticamente a esa pestaña.

### B. Modos de captura ✓
- TIME/DISTANCE/NONE usan el campo certificado `capture_mode` (16C) vía `buildGridRequest` /
  `buildCorridorRequest` → `api.planning.grid/corridor`.
- TIME muestra el intervalo recomendado del Capture Interval Engine; DISTANCE el espaciado
  requerido del mismo motor; NONE declara "Captura automática: Desactivada" y no inventa triggers.
- Pre-generar se muestra el espejo local etiquetado "estimación local (pendiente de generar)";
  tras generar, "Fuente: motor de captura". Si hay cambios posteriores (`resultStale`) los valores
  del motor vuelven a `'—'` hasta Regenerar.
- Persistencia y restauración verificadas por tests (roundtrip L); la cadena completa
  seleccionar→Generar→Guardar→Reabrir→Exportar usa exactamente el mismo `parameters_json` que ya
  alimenta Export (16C).

### C. Cascada Fabricante → Drone → Cámara ✓
Sin perfiles duplicados: fabricante filtra modelos, modelo fija cámara. Estado explícito sin
cámara (`data-testid="missing-camera"`): aviso ámbar y botón Generar deshabilitado. Resumen
compacto "Cámara: <nombre>".

### D. Fotogrametría INPUT vs CALCULADO ✓
Entrada: altura, overlap frontal/lateral. Calculado (borde azul, no editable): GSD, footprint,
separación entre líneas, separación entre fotos — todos del resultado del motor, `'—'` antes de
generar o si están stale. No hay recálculo en React. El GSD objetivo sigue siendo informativo
(no existe ruta normativa que lo consuma).

### E. Orientación del grid ✓ (sin transformación client-side)
Descubrimiento clave: el motor ya soporta `rotation_deg`
(`engine.py:489-493`, override del sweep óptimo). Por tanto **no hace falta rotar geometría en el
cliente**: se envía el ángulo y el polígono fuente permanece intacto → reproducibilidad garantizada
al reabrir/exportar. UI: botón Auto + input 0–359 normalizado; RESULTADOS muestra "Orientación
aplicada" con `sweep_deg` real devuelto. Se persiste en `parameters_json.rotation_deg`.

### F. Giros ✓
Panel existente embebido en sección "Giros" (AUTO/MANUAL/NONE ya operativos). Los warnings reales
del Turn Radius Engine se traducen con `translateEngineWarning`; texto desconocido se muestra como
"Detalle técnico: …". Sin recálculo frontend.

### G/H. RESULTADOS + HUD ✓
Todas las métricas pedidas con `'—'` cuando el motor no entrega valor. HUD espejo de resultados
reales únicamente (stale → `'—'`), colapsable.

### I. Tabla de waypoints ✓
Columnas # / Lat / Lon / Alt / Rumbo / Curva / Acción (etiquetas ES: Foto, Esperar…). Click en fila
↔ highlight del marker ↔ popup; sincronía vía `planningStore.selectedWaypointIndex`. Solo lectura.

### J. Presets — DIFERIDOS con justificación
No existe definición técnica de qué presets aplicar ni números respaldados (serían arbitrarios);
crearlos ahora violaría "no inventar parámetros". Se documenta como deuda para cuando el dominio
defina combos validados.

### K. Estados y sin autosave ✓
Chip de estado en cabecera: `Sin plan` / `Cambios sin generar` / `Resultado desactualizado ·
Regenerar` / `Generado · cambios sin guardar` / `Guardada ✓`. Cambiar inputs tras generar pone el
banner ámbar y convierte el botón en "Regenerar". No existe autosave (nunca lo hubo).

### L. parameters_json ✓
Añadidos: `capture_mode`, `grid_type` (ahora también en corredor vía planner), `rotation_deg`
(solo si manual), `turn_radius_mode`, `manual_turn_radius_m` (solo MANUAL). Loader restaura todo y
aplica modo/radio al `turnRadiusStore`. Misiones legacy sin claves → TIME/simple/AUTO (comportamiento
histórico). No se duplica nada del UMM.

### M. Español consistente ✓
Toda label de operador en español; nombres internos (`capture_plan`, `turn_radius_result`,
`grid_result_json`) no aparecen en UI.

### N. Tests ✓ — `plannerForm.test.ts` (21 tests)
Builders grid/corredor (capture_mode, rotación normalizada, cierre de anillo, anchos), contrato de
captura por modo (TIME/DISTANCE/NONE/'—'), matriz de estados K completa, roundtrip de
persistencia + fallback legacy + AUTO-no-serializado, traducción de warnings conocidos/desconocidos,
normalización angular, semántica stale del store (input→stale, regenerar→limpio, hydrate sin dirty,
selección-inspección). Total suite: **135 passed** (114 previas + 21).

## 4. Gates

| Gate | Resultado |
|---|---|
| vitest run | **135/135** ✓ |
| typecheck (tsc --noEmit) | limpio ✓ |
| vite build | OK (20.2s) ✓ |
| pytest backend/tests | **397/397** ✓ |

Interoperabilidad: el request sigue siendo exactamente el certificado en 16C (los tests backend
que validan `capture_mode` TIME/DISTANCE/NONE y export UMM siguen verdes sin modificación).

## 5. Invariantes respetados

- `e9e8139`, schema `.m2d`, backend, M2dExporter, m2d-core, Flight, Mobile, DJI SDK, Virtual Stick,
  13C-D, V5, MissionEngine: **sin cambios**.
- Un solo motor por concepto (fotogrametría/captura/giros/distancia): la UI solo envía decisiones y
  presenta salidas.
- Geometría fuente jamás transformada (orientación vía `rotation_deg` server-side).
- Sin autosave; Guardar es acción explícita independiente de Generar.

## 6. Deuda conocida / siguiente fase candidata

1. **Presets (J)** diferidos — requieren definición de dominio.
2. La estimación local pre-generar usa el espejo `computeLiveCapture` (sin GIS); queda marcada como
   tal para no competir con el motor.
3. El HUD podría mostrar velocidad y baterías cuando el motor las exponga por waypoint.
4. Chunk >500 kB de maplibre (preexistente) — code-splitting futuro.
