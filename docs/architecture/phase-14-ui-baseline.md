# Fase 14 — UI Baseline & Consolidation (Map2DroneFlight)

**Estado:** 14F — auditoría y consolidación · UI congelada como baseline · Sin integración física DJI ·
`REAL_MISSION_EXECUTION_NOT_ENABLED` activo · 13C-D congelada · Sin V5 · Sin commit.
**Referencia:** `phase-14a-uiux-audit-proposal.md`.

---

## 1. Arquitectura UI final

```
MainActivity (host delgado)
 └─ Map2DroneFlightTheme (dark-first + tokens semánticos)
     └─ Map2DroneApp
         ├─ Splash (branding map2drone · PLAN • MAP • FLY)
         └─ Scaffold
             ├─ Map2DroneBottomBar  (Inicio | Misiones | Volar | Historial | Ajustes)
             └─ contenido = tab (raíz) o DetailDestination (pushed, full-screen)
```

**Tabs (raíces, estado preservado):** Home · Missions · Fly · History · Settings.
**Destinos pushed (sobre la tab, con back):** MissionDetail · Preflight · Review · DeveloperDiagnostics · Diagnostics.

Navegación propia (`AppNavigator`, sin librería): stack de detalle **por tab**; re-seleccionar la tab limpia su stack;
`BackHandler` para back físico. `AppViewModel` sobrevive a rotación.

## 2. Navegación / flujo

```
Splash → Home → Missions → Mission Detail → Preflight → Fly
                                      └→ (Seleccionar misión)
Fly → History → Review · Settings → Developer/Diagnostics → DJI Connection Test
```

- `Mission Detail → Preflight → Fly`: "Continuar a vuelo" ⇒ `selectMission + clearDetail + selectTab(FLY)`.
- Back: `Fly (tab) es raíz`; desde detalle: `Fly→Preflight→Detail→Missions` (histórico) ya no aplica (Fly es tab).
- `selectedMission` es explícita y persistente (archivo), no "la más reciente".

## 3. Design System

- **Tokens** (`ui/theme/Color.kt`): superficies (background/surface/surfaceElevated/border), texto, marca
  (primary/brightGreen/secondary), estados semánticos (success/warning/critical/info/connected/disconnected/
  activeMission/telemetry) y tokens de mapa (`mapRoutePending/Done/Waypoint/Current/Next/Aircraft/Home/Grid/Background`).
- **Tipografía** (`Type.kt`): sans; `MonoDataStyle` solo para datos técnicos.
- **Spacing/shapes** (`Dimens.kt`): rejilla 4dp + radios.
- **Componentes** (`ui/components/`): `Map2DroneCard`, `Map2DroneTopBar`, `Map2DroneBottomBar`, `StatusChip`,
  `SystemStatusCard`, `TelemetryMetric`, `MissionCard`, `MissionTypeChip`, `PreflightRow`,
  `Primary/Secondary/Flight/CriticalActionButton`, `Empty/Error/LoadingState`, `FlightTopStatusBar`,
  `FlightMapOverlay`(+`MapControlButton`), `MissionProgressCard`, `CameraStatusCard`, `FlightTelemetryBar`,
  `FlightControlBar`, `SectionHeader`/`InfoRow`, `Formatters`, `LiveStateFormatters`.
- **Sin colores hard-coded** en pantallas migradas; `MissionMap` usa tokens de mapa. Monospace solo en
  Developer/Diagnostics (valores técnicos).

## 4. Responsive

`windowClass(widthDp)`: `<600` COMPACT · `600–840` MEDIUM · `≥840` EXPANDED.
- **Fly**: COMPACT = columna (mapa dominante + overlays); MEDIUM/EXPANDED = `Row(mapa | panel operacional 320dp)`.
  Mismos modelos/componentes alimentan ambas composiciones (sin duplicar lógica).

## 5. Selected mission (14C)

- `SelectedMissionStore` (archivo plano) persiste el id; `AppViewModel.selectedMissionId` + `selectMission()`.
- Home y Fly resuelven el id → `MissionSummary`; si fue eliminada ⇒ limpieza segura (`onInvalidSelection`).

## 6. AircraftLiveState (14E)

`live/AircraftLiveState.kt`: data class SDK-agnóstico (campos opcionales) + `AircraftLiveStateProvider` +
`EmptyAircraftLiveStateProvider` + `AircraftLiveStateStore`.
- Home y Fly combinan `SelectedMission + AircraftLiveState` → `HomeState`/`FlyState` (funciones puras
  `combineHomeState`/`combineFlyState`).
- En 14E el store está vacío ⇒ `null → "—"` (sin datos simulados).

## 7. Fly architecture

`FlyTab → FlyViewModel(SelectedMission + AircraftLiveState) → FlyScreen`.
- Barra de estado (GNSS/RC/BAT/ALT/VEL) · mapa (`MissionMap` + cámara local `MapCamera`) · overlays
  (`CameraStatusCard`, `MissionProgressCard`, `MapControlsOverlay`) · telemetría · controles.
- Controles de mapa funcionales (locales): zoom +/−, fit mission, center home. `layers` deshabilitado,
  `norte` no-op.
- Estados: `No mission` / `Prepared` activos ahora; `Ready/Running/Paused/Completed/Aborted` diseñados.
- `Pausar`/`Detener` deshabilitados (feature gate).

## 8. Separación Operator / Developer

- Operator UI (Home/Missions/Fly/History/Settings/Detail/Preflight/Review): español, sin códigos internos,
  sin monospace (salvo datos técnicos puntuales).
- Developer/Diagnostics (`Ajustes → Developer / Diagnostics`): toda la instrumentación 13B/13C (DJI Connection
  Test, Virtual Stick diagnostics, .m2dlog, capability probe, SDK state) intacta y fuera del flujo de operador.

## 9. Feature gates / seguridad

- `REAL_MISSION_EXECUTION_NOT_ENABLED` activo: ningún botón de Operator UI (Volar, Continuar a vuelo, Pausar,
  Detener) ejecuta misión ni llama `MissionEngine`, `Virtual Stick`, `startTakeoff/Landing/RTH` o
  `sendVirtualStickFlightControlData`. "Continuar a vuelo" solo navega a Fly.
- Compose no conoce DJI (sin `import dji.*` en `ui/`). Home/Fly no acceden a MSDK directamente.

## 10. Deuda conocida

- **FUTURE_EXECUTION_PATH**: `FlightScreen`, `FlightViewModel`, `FlightSession`, `FlightCallbacks` (simulador /
  MissionEngine) — conservados (usados por tests; se reintegrarán al habilitar ejecución real).
- **SAFE_TO_REMOVE**: `StatusPill`, `integrityColor`, `SectionTitle` (en `ui/Components.kt`, ya sin uso).
- **LEGACY_BUT_REQUIRED**: `TopBar` (lo usa solo `DjiConnectionTestScreen`), `Components.kt` (auxiliares).
- Sin fuente de telemetría real (`AircraftLiveStateStore` vacío); sin capas/rotación de mapa; sin optimización
  fina de tipografía/espaciado por pantalla.

## 11. Puntos de integración futura

1. **Telemetría DJI**: crear adapter `DjiV4 → AircraftLiveState` y `store.set(...)` (sin tocar UI). Punto único.
2. **Ejecución de misión**: re-conectar `MissionEngine`/`FlightSession` al estado `FlyState` (RUNNING/PAUSED/…)
   y habilitar `FlightControlBar` cuando `canControl(status)`.
3. **Mapa real / GIS**: sustituir `MissionMap` Canvas por mapa con capas; habilitar `layers`/rotación.

## 12. Diagrama de datos

```
Web ──> .m2d ──> Mission Library ──> Selected Mission ──> Preflight ──> Fly
                     (MissionSummary)     (SelectedMissionStore)

DJI / Simulator (futuro) ──> AircraftLiveStateProvider ──> Home / Fly
                                (AircraftLiveStateStore)
```
