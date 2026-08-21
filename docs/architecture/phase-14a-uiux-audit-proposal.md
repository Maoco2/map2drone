# Fase 14A — Auditoría y propuesta de arquitectura UI/UX (Map2Drone Flight)

**Estado:** PROPUESTA para aprobación · Sin modificaciones de código · Sin commit · Sin V5 ·
Congelado el desarrollo funcional de pruebas físicas (13C-D / movimiento / misiones reales congelados) ·
`REAL_MISSION_EXECUTION_NOT_ENABLED` activo · Todo lo validado hasta 13C-C permanece funcional.

Objetivo: transformar `flight-android` en una aplicación Android de **campo** (fotogrametría, topografía,
levantamientos por área/corredores, inspección/cartografía), separando claramente la **Operator UI** de la
**Developer Diagnostics**, sin regresiones y sin tocar `dji-bridge`, `m2d-core`, formatos `.m2d/.m2dlog`,
`MissionEngine` ni backend.

---

## 1. Auditoría de la UI Compose actual

### 1.1 Inventario de pantallas existentes

| Pantalla | Archivo | Rol actual | Observación |
|---|---|---|---|
| Library | `ui/LibraryScreen.kt` | Raíz; recents + all missions, import `.m2d`, botón **"DJI CONNECTION TEST"** | Diagnóstico expuesto en flujo de operador |
| Mission detail | `ui/MissionDetailScreen.kt` | Metadatos de misión + Remove / Run preflight | Sin tipo/duración/distancia/GSD en vista previa |
| Preflight | `ui/PreflightScreen.kt` | Checklist de checks + Run / Start flight | Checklist textual genérico |
| Flight | `ui/FlightScreen.kt` | Mapa Canvas 260 dp + chips + telemetría + controles | Mapa pequeño, layout scroll vertical |
| History | `ui/FlightHistoryScreen.kt` | Entradas de vuelo + Review log | Correcto pero plano |
| Review | `ui/FlightReviewScreen.kt` | Resumen + timeline de `.m2dlog` | Correcto |
| DJI Connection Test | `ui/DjiConnectionTestScreen.kt` | SDK/telemetría/cámara/gimbal/RTK/probe/virtual stick | Pantalla de diagnóstico (13B/13C) |

### 1.2 Navegación actual

- `nav/AppNavigator.kt`: navegación propia con back-stack (`AppScreen` sealed interface) y `AppViewModel`.
- No hay bottom navigation; el operador navega con botones "Back" y enlaces puntuales
  (Library → History, Library → DJI CONNECTION TEST).
- Raíz = **Library** (biblioteca de misiones), no un Home de operación.

### 1.3 Design System actual

- `ui/theme/Theme.kt`: dos `ColorScheme` (dark/light) con `primary` verde, `error` rojo, fondo oscuro. Sin
  tokens semánticos propios, sin `Typography`, sin `Shapes`, sin `Spacing`.
- `ui/Components.kt`: `TopBar`, `SectionTitle`, `StatusPill`, `integrityColor`, `toStringAs`. Mínimo.
- **Colores arbitrarios dispersos** en todos los composables (`0xFF2ECC71`, `0xFFE74C3C`, `0xFFF39C12`,
  `0xFF3B82F6`, `0xFF8B98A5`, `0xFF7F8C99`, `0xFF0E1114`, `0xFFE67E22`, …).
- Título con `FontFamily.Monospace` ("MAP2DRONE FLIGHT") → estética de herramienta de desarrollo, no de campo.
- `MetricCell` duplicado en `FlightScreen` y `FlightReviewScreen`.

### 1.4 Problemas UX detectados (prioritarios)

1. **Sin navegación principal clara**: back-stack plano, sin bottom nav, sin Home.
2. **Fly no es la pantalla dominante**: mapa fijo a 260 dp en un `Column` con `verticalScroll`; la operación
   debería priorizar el mapa a pantalla completa.
3. **Diagnóstico en el flujo del operador**: "DJI CONNECTION TEST" es botón primario en Library; las
   herramientas 13B/13C deben ir a Settings → Developer/Diagnostics.
4. **Sin Design System**: colores mágicos, sin tipografía/escala/espaciado semántico, componentes duplicados.
5. **Missions sin metadatos de operador**: falta tipo (Area/Corridor), fecha, distancia, duración estimada,
   altura y GSD (hoy solo nombre + waypoints + integridad).
6. **Sin jerarquía de controles**: START/PAUSE/RESUME/ABORT/RTH con el mismo peso visual; las acciones críticas
   (ABORT/RTH) no tienen confirmación ni tratamiento visual diferenciado.
7. **Preflight textual**: sin estados visuales READY/WARNING/BLOCKED claros.
8. **Sin Home**: no hay dashboard con estado Drone/RC/GNSS/batería/misión lista y acceso rápido a Fly.
9. **Sin Settings**: no hay pantalla de configuración.
10. **Dark theme no es el principal** (sigue `isSystemInDarkTheme()`); para campo se quiere Dark por defecto.
11. **Sin estrategia responsive**: dimensiones fijas (260 dp, 320 dp, 52 dp), sin adaptación teléfono/tablet.

---

## 2. Arquitectura de navegación propuesta

Bottom navigation principal (Material 3 `NavigationBar`), **Fly con jerarquía visual mayor** (item central
destacado / color primario / mayor tamaño):

```
Home | Missions | Fly | History | Settings
```

- **Top-level tabs** (contenedores persistentes, sin destruir estado):
  - `Home` — dashboard de operación.
  - `Missions` — biblioteca `.m2d`.
  - `Fly` — pantalla principal durante una operación (mapa dominante).
  - `History` — historial `.m2dlog`.
  - `Settings` — configuración + Developer/Diagnostics.
- **Pushed screens** (full-screen sobre la bottom nav, con back):
  - `MissionDetail(missionId)` (desde Missions/Home).
  - `Preflight(missionId)` (desde MissionDetail).
  - `Review(sessionId)` (desde History).
  - `DeveloperDiagnostics` (desde Settings) — envuelve la actual `DjiConnectionTestScreen`.

**Mapeo con el modelo actual** (`AppScreen`): se refactoriza en dos niveles:
`TopLevelDestination` (tabs) + `DetailDestination` (pushed). El back-stack se mantiene para las pushed; las tabs
usan `saveState`/`restoreState` para conservar estado.

**Decisión a confirmar (14B):** si "Fly" es una tab siempre visible o una pantalla pushed que se abre desde
Home/Missions con una misión cargada. Recomendado: **Fly como tab**; sin misión cargada muestra un gate
("Selecciona una misión") con acceso rápido; con misión cargada muestra el mapa de operación.

---

## 3. Mapa de pantallas (screen map)

```
Scaffold (NavigationBar)
├─ Home            → HomeScreen (dashboard + estado sistema + misión lista + botón FLY)
│     ├─ quick pick → Missions (tab)
│     └─ FLY        → Fly (tab, con misión lista)
├─ Missions        → MissionsScreen (lista + import) → MissionDetail → Preflight → Fly
├─ Fly             → FlyScreen (mapa dominante + telemetría overlay + controles)
├─ History         → HistoryScreen → Review(sessionId)
└─ Settings        → SettingsScreen
      └─ Developer/Diagnostics → DjiConnectionTestScreen (13B/13C, capability probe, VS diag, .m2dlog)
```

---

## 4. Design System propuesto (Jetpack Compose + Material 3)

### 4.1 Principios
- **Dark Theme por defecto** para campo; Light opcional (no por defecto).
- Tokens semánticos únicos; **cero colores literales** en composables de pantalla.
- Componentes de alto nivel (chips, cards, botones, estados) reutilizables; sin duplicados.
- Tipografía sin `Monospace` para títulos (reservar mono para datos/telemetría/IDs).

### 4.2 Tokens de color semánticos (nuevos)

| Token | Uso | Dark | Light |
|---|---|---|---|
| `Success` | nominal, GPS FIXED, batería OK | `#2ECC71` | `#1E8449` |
| `Warning` | atención, GPS search, batería media | `#F39C12` | `#D68910` |
| `Critical` | abort/error, batería baja | `#E74C3C` | `#C0392B` |
| `Info` | info/acento secundario | `#3B82F6` | `#2F6FED` |
| `Connected` | enlace establecido | `#2ECC71` | `#1E8449` |
| `Disconnected` | sin enlace | `#7F8C99` | `#8B98A5` |
| `ActiveMission` | misión en curso / ruta activa | `#2ECC71` (fondo `#06230F`) | `#1E8449` |
| `Telemetry` | valores de telemetría | onSurface (mono) | onSurface |
| Superficies | `background/surface/surfaceVariant/onSurface` | `#0E1114/#151A1F/…` | `#F2F5F7/#FFF/…` |

Los colores de ruta del mapa (`#55606A` pendiente, `#2ECC71` completada, `#3B82F6` actual, `#00D4FF` siguiente,
`#F39C12` aeronave, blanco home) pasan a tokens de mapa (`Map.RoutePending/RouteDone/WpCurrent/WpNext/Aircraft/Home`).

### 4.3 Typography
Escala Material 3 extendida: `DisplayLarge/Medium/Small`, `HeadlineLarge/Medium/Small`, `TitleLarge/Medium/Small`,
`BodyLarge/Medium/Small`, `LabelLarge/Medium/Small`, `Mono` (datos). Títulos de pantalla = `TitleLarge` (no mono).

### 4.4 Spacing / Shapes / Elevation
- Spacing en rejilla de 4 dp: `xs=4, sm=8, md=12, lg=16, xl=24, xxl=32`.
- Shapes: `sm=8, md=12, lg=16` (RoundedCorner).
- Elevation: plana por defecto; `surfaceVariant`/tonal para agrupar; sin sombras fuertes en campo.

### 4.5 Componentes reutilizables (lista)
`StatusChip` (dot + label semántico) · `TelemetryTile` (label + valor + unidad + color) ·
`TelemetryBar` (row de tiles: ALT/SPEED/HS/VS/DIST/ETA) · `MissionCard` (metadatos + estado) ·
`MetricGrid` · `SafetyBanner` (NOMINAL/WARNING/CRITICAL/ABORT) · `PrimaryActionButton` ·
`FlightActionButton` · `CriticalActionButton` (con confirmación) · `ConfirmDialog` ·
`EmptyState` · `LoadingState` · `ErrorState` · `SectionHeader` · `InfoRow` · `ProgressBar`.

---

## 5. Estrategia responsive (teléfono → tablet/controlador)

- Un solo layout con `BoxWithConstraints` / `WindowSizeClass` (Material 3 adaptive) en vez de dimensiones
  hard-coded; reemplazar `260.dp`/`320.dp`/`52.dp` por fracciones o `weight`.
- **Teléfono**: mapa a pantalla completa en Fly con overlays de telemetría y panel de controles inferior.
- **Teléfono grande / tablet / controlador DJI**: grid de 2 paneles (mapa + panel lateral de telemetría/misión),
  bottom nav opcional a `NavigationRail` en pantallas anchas.
- Galaxy A12 (720×1600, 3 GB) sigue siendo objetivo: layouts ligeros, sin map SDK pesado obligatorio (mantener
  el `MissionMap` Canvas como base, reemplazable por mapa real en el futuro).

---

## 6. Separación Operator UI ↔ Developer Diagnostics

- La pantalla **DJI CONNECTION TEST** y las herramientas 13B/13C se **mantienen íntegras** (sin borrar).
- Se reubican en **Settings → Developer / Diagnostics**, accesibles solo desde ahí.
- Dentro se agrupan: `DJI Connection Test` · `Capability Probe` · `Virtual Stick diagnostics` · `.m2dlog` ·
  `SDK state` · `platform metadata` · `telemetry diagnostics`.
- El flujo normal del operador (Home/Missions/Fly/Preflight/History) **no** muestra ningún control de
  diagnóstico.
- En Settings, la entrada Developer puede requerir un gesto/flag (p. ej. build debug) para mantenerla oculta
  en producción de campo.

---

## 7. Mockup textual de pantallas principales

### 7.1 HOME
```
┌──────────────────────────────────────┐
│ MAP2DRONE                      [⚙]  │
│ ┌────────────────────────────────┐  │
│ │ DRONE   Air 2S      ● CONNECTED │  │
│ │ RC      linked      ● OK        │  │
│ │ GNSS    FIXED 12    ● OK        │  │
│ │ BATTERY 78%         ● OK        │  │
│ └────────────────────────────────┘  │
│ MISSION LISTA                       │
│ ┌────────────────────────────────┐  │
│ │ Corridor A · corridor · 3 wp   │  │
│ │ 987 m · ~2:25 · 100 m · 2.74cm │  │
│ │ [Preflight]                    │  │
│ └────────────────────────────────┘  │
│                                     │
│        ┌──────────────────┐         │
│        │      ▶ FLY        │ (botón│
│        └──────────────────┘  prim.)│
│  [Missions]  [History]              │
└──────────────────────────────────────┘
```

### 7.2 MISSIONS
```
┌──────────────────────────────────────┐
│ MISSIONS                        [＋] │
│ [Area] [Corridor] [Todos]  (filtro)  │
│ ┌────────────────────────────────┐  │
│ │ Corridor A        ● VALID      │  │
│ │ corridor · 12 ago 2026         │  │
│ │ 987 m · ~2:25 · 3 wp · 100 m   │  │
│ │ GSD 2.74 cm                    │  │
│ │ [Open]  [Review]  [Fly]        │  │
│ └────────────────────────────────┘  │
│ ┌────────────────────────────────┐  │
│ │ Grid B (Área)    ● VALID       │  │
│ │ area · 11 ago 2026 · 24 wp …  │  │
│ └────────────────────────────────┘  │
└──────────────────────────────────────┘
```

### 7.3 FLY (mapa dominante)
```
┌──────────────────────────────────────┐
│ ░░░░░░░░░ MAPA (ocupa ~75%) ░░░░░░░░ │
│ ░  ruta pendiente ── ruta hecha ░    │
│ ░  waypoints · aeronave ▲ · home ○ ░ │
│ ░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░ │
│ ┌────────────────────────────────┐  │
│ │ ●GNSS ●RC ●BAT 78%  ALT 100m  │  │
│ │ SPEED 6.8  DIST 430m  ETA 1:04│  │
│ └────────────────────────────────┘  │
│ ┌────────────────────────────────┐  │
│ │ MISSION: RUNNING   WP 4/24     │  │
│ │ ████████░░░░░░ 33%             │  │
│ └────────────────────────────────┘  │
│ ┌────────────────────────────────┐  │
│ │ [PAUSE]  [RESUME]              │  │
│ │   [ABORT]  (confirmación)      │  │
│ └────────────────────────────────┘  │
└──────────────────────────────────────┘
```

### 7.4 PREFLIGHT (checklist visual)
```
┌──────────────────────────────────────┐
│ PREFLIGHT · Corridor A               │
│ ┌────────────────────────────────┐  │
│ │ ✓ Drone      READY             │  │
│ │ ✓ RC         READY             │  │
│ │ ✓ GPS        READY             │  │
│ │ ✓ Home       READY             │  │
│ │ ⚠ Battery    WARNING (78%)     │  │
│ │ ✓ Camera     READY             │  │
│ │ ✓ Storage    READY             │  │
│ │ ✓ Mission    READY             │  │
│ │ ⚠ Flight limits WARNING        │  │
│ └────────────────────────────────┘  │
│  [READY — Start flight]  (verde)    │
│  (si BLOCKED → botón deshabilitado) │
└──────────────────────────────────────┘
```

### 7.5 SETTINGS → Developer/Diagnostics
```
┌──────────────────────────────────────┐
│ SETTINGS                             │
│ General · Flight · Display           │
│ ────────────────────────────────     │
│ DEVELOPER / DIAGNOSTICS              │
│  [DJI Connection Test]               │
│  [Capability Probe]                  │
│  [Virtual Stick diagnostics]         │
│  [.m2dlog] · [SDK state] · [metadata]│
└──────────────────────────────────────┘
```

---

## 8. Seguridad UX (jerarquía de acciones)

Cuatro niveles explícitos, con tratamiento visual y confirmación diferenciados:

1. **Información** — texto/valores sin acción.
2. **Acción normal** — `OutlinedButton`/`Button` neutro (Open, Import, Refresh, Re-run).
3. **Acción de vuelo** — `FlightActionButton` (Start/Pause/Resume), color primario, sin confirmación.
4. **Acción crítica** — `CriticalActionButton` (Abort, RTH, Emergency): rojo/ámbar, **diálogo de confirmación
   obligatorio** con resumen de consecuencias, y deshabilitada si no aplica.

Regla: ninguna acción crítica futura (abortar misión, RTH, Emergency, armado) se ejecuta sin confirmación;
en 14A solo se **diseña** (no se implementan comandos reales).

---

## 9. Archivos que sería necesario crear/modificar (inventario previsto)

**Nuevos (design system)**
- `ui/theme/Color.kt`, `ui/theme/Type.kt`, `ui/theme/Dimens.kt` (tokens) · refactor `ui/theme/Theme.kt`.
- `ui/components/StatusChip.kt`, `TelemetryTile.kt`, `MissionCard.kt`, `Buttons.kt`,
  `StateViews.kt` (empty/loading/error), `ConfirmDialog.kt`, `SafetyBanner.kt`, `SectionHeader.kt`.

**Nuevos (pantallas)**
- `ui/home/HomeScreen.kt` · `ui/settings/SettingsScreen.kt` · `ui/settings/DeveloperDiagnosticsScreen.kt`
  (envuelve la actual `DjiConnectionTestScreen`).

**Modificar**
- `nav/AppNavigator.kt` (tabs + pushed), `MainActivity.kt` (Scaffold + NavigationBar + rutas).
- `ui/LibraryScreen.kt` → `ui/missions/MissionsScreen.kt` (MissionCard + filtros + metadatos).
- `ui/MissionDetailScreen.kt` (añadir distancia/duración/GSD/tipo/fecha).
- `ui/FlightScreen.kt` (mapa dominante + overlays + jerarquía de controles).
- `ui/PreflightScreen.kt` (checklist visual READY/WARNING/BLOCKED).
- `ui/FlightHistoryScreen.kt`, `ui/FlightReviewScreen.kt` (aplicar design system).
- `library/MissionDetail.kt` / `library/LibraryEntry.kt` (metadatos: tipo, fecha, distancia, duración, altura,
  GSD — derivados del `MissionDocument`/payload ya leído, **sin tocar m2d-core ni `.m2d`**).

**Sin tocar**: `dji-bridge`, `m2d-core`, formatos `.m2d/.m2dlog`, `MissionEngine`, backend (salvo que sea
estrictamente necesario para compilar).

---

## 10. Plan incremental (14A → 14B → 14C → 14D → 14E)

- **14A (esta propuesta)** — auditoría + arquitectura. Sin código. Aprobación requerida.
- **14B — Fundación Design System + navegación**: tokens (color/tipo/espaciado/shape), componentes base,
  Scaffold con bottom nav, Home + Settings shell, reubicar DJI CONNECTION TEST a Settings→Developer.
  Aplicar el sistema a pantallas existentes sin cambiar flujos. Gates verdes.
- **14C — Missions + Preflight**: MissionCard con metadatos (tipo/fecha/distancia/duración/altura/GSD/estado),
  filtros, detail enriquecido, checklist visual de preflight (READY/WARNING/BLOCKED).
- **14D — Fly**: mapa dominante, overlays de telemetría, jerarquía de controles + confirmación de acciones
  críticas (diseñadas, no activas), History/Review pulidos.
- **14E — Responsive + pulido**: adaptación tablet/controlador (`WindowSizeClass`), accesibilidad, QA final.

Cada fase termina con gates verdes y se detiene para revisión antes de la siguiente.

---

## 11. Restricciones globales (invariantes)

Sin V5 · sin commit · congelado el desarrollo funcional de pruebas físicas · no implementar comandos reales
(abort/RTH/emergency/armado) en 14A · `REAL_MISSION_EXECUTION_NOT_ENABLED` activo · `TAKEOFF/LANDING/RTH =
NOT VALIDATED` · no tocar `dji-bridge`/`m2d-core`/formatos/MissionEngine/backend · no eliminar DJI CONNECTION
TEST ni herramientas 13B/13C (solo reubicarlas) · Galaxy A12 sigue siendo objetivo válido.
