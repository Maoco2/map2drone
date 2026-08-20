# Fase 12A — Android Flight Shell + Simulación

**Fecha:** 2026-08-19
**Estado:** IMPLEMENTADA Y VERIFICADA — app Android Compose consumiendo `m2d-core`, simulación completa, tests en verde.
**Principio fundamental:** la app es una **capa de presentación/orquestación**. Toda la lógica de vuelo, safety y fotogrametría vive en `m2d-core` (Fase 11); la app solo abre `.m2d`, conecta las piezas, expone un `StateFlow` para la UI y registra `.m2dlog`.

---

## A. Visión

```
.m2d (SAF) → MissionRepository → MissionDocument → FlightSession
                                                     ├─ SimulatorAdapter (AircraftAdapter)
                                                     ├─ SafetyEngine (home = wp0)
                                                     ├─ FlightController
                                                     └─ MissionEngine
   FlightSession.state (StateFlow) → FlightViewModel → FlightScreen (Compose)
   FlightSession → M2dLogWriter → LogSink → filesDir/flight-logs/*.m2dlog
```

- Módulo `mobile/flight-android` (minSdk 26, targetSdk 34, Compose BOM 2024.06.00, Material3).
- El target **android de `m2d-core`** se activó leyendo `sdk.dir` de `local.properties` (AGP auto-instaló Platform 34 y Build-Tools 34.0.0).
- Sin emulador disponible (no hay AVDs/system-images en el SDK): la validación es **build + JVM unit tests**.

---

## B. Decisiones de arquitectura

| # | Decisión |
|---|---|
| 1 | La app NO duplica lógica: `MissionRepository` es un consumidor fino de `M2dReader` (el móvil nunca es fuente de verdad). |
| 2 | `FlightSession` orquesta SimulatorAdapter + SafetyEngine + FlightController + MissionEngine en un único tick loop y publica un `StateFlow<SessionUiState>` de solo lectura para la UI. |
| 3 | Los intents del operador (`start/pause/resume/abort/rth`) pasan siempre por el **FlightController** (prioridad Safety > User > Mission); la app no llama al MissionEngine directamente. |
| 4 | **SafetyEngine es el gate autoritativo**: un ABORT de safety termina la misión (`engine.abort("safety: …")`) desde el tick loop. |
| 5 | `AircraftCapabilities` (sección 13 de la arquitectura) es **genérico**, sin vendor hardcodeado; `SimulatorAdapter` declara `SIMULATOR`. La app lee `capabilities` y las muestra como estado, no como lógica de vuelo. |
| 6 | `.m2dlog` se genera igual que en `m2d-core` (mismo M2dLogWriter); el linaje se deriva de `lineage_id` del `.m2d` a 16 bytes (`lineageBytes`). |
| 7 | `FlightViewModel` extiende `androidx.lifecycle.ViewModel`; en tests JVM se inyecta un `CoroutineScope` explícito (`UnconfinedTestDispatcher`). |
| 8 | La proyección de mapa es **solo-display** (equirectangular, en `map/MapProjection`); no hay GIS ni georreferenciación. |

---

## C. Módulos de la app (`flight-android/src/main/kotlin/com/map2drone/flight/`)

| Fichero | Responsabilidad |
|---|---|
| `MainActivity.kt` | SAF `OpenDocument` para `.m2d`, `MissionSource` vía `ContentResolver`, `LogSink` a `filesDir/flight-logs/`, `viewModelFactory`. |
| `FlightViewModel.kt` | Presentación/orquestación: `openMission`, intents (`start/pause/resume/abort/rth/dismissError`), mapeo `SessionUiState → FlightUiState`, `MissionSource` y `FlightUiState`. |
| `mission/MissionRepository.kt` | Abre y valida el `.m2d` (delega en `M2dReader`); falla con `IllegalArgumentException("m2d rejected: …")`. |
| `session/FlightSession.kt` | Orquestador: wiring de adapters, tick loop, safety auto-abort, logging, `SessionUiState`/`FlightSummary`, `LogSink`, `lineageBytes` (internal, reutilizado por tests). |
| `session/SessionUiState.kt` | `DisplayPhase` + `MissionPhase.toDisplayPhase()`, `SessionUiState`, `FlightSummary`. |
| `map/MapState.kt` | Estado del mapa + `MapProjection` (equirectangular solo-display, `toRadiansSafe`). |
| `ui/FlightScreen.kt` | Header, StatusChips (GPS/RTK/BATERÍA), SafetyBanner, TelemetryGrid (ALT/VEL/DIST/ETA), MissionStatusRow + barra de progreso, ControlsRow (START/PAUSE/RESUME/ABORT/RTH), ErrorDialog, SummaryDialog. |
| `ui/MissionMap.kt` | Canvas: cuadrícula, ruta pendiente (gris)/completada (verde), waypoints, home, triángulo del dron rotado por heading. |
| `ui/theme/Theme.kt` | Material3 dark-first. |

---

## D. Flujo de la sesión

1. **Conectar** → `sim.connect()` + `engine.armReady()` → `READY`.
2. **START** → `engine.start()` (takeoff + navegación) + `launchTick()`.
   - Tick: `sim.advance()` → `engine.updateTelemetry()` → `safety.evaluate()` → `controller.syncSafety()` → `writeTelemetry()` → publica estado.
   - `paceMs=0` (tests) → completa la misión de forma **síncrona** (yield); en producción `paceMs=100` (10 Hz).
3. **PAUSE/RESUME/RTH** → `controller.userPause/userResume/userRtl` + `engine.pause()/resume()`.
4. **ABORT** (operador) → `controller.userRtl()` + `engine.abort(reason)`; (safety) → auto-abort del tick. Ambos terminan en `finish(completed=false)`.
5. **COMPLETE** → `finish(completed=true)` → `M2dLogWriter.finish()` → `LogSink.save()` → `FlightSummary`.

---

## E. Simulación

- `SimulatorAdapter` de `m2d-core` (mismas 4 interfaces que un adapter DJI real): dinámica aceleración/heading suave, batería decreciente, RTK/GPS simulados, cámara/gimbal.
- `speedOverrideMps=10.0` en los tests para determinismo; `samplePeriodMs=100`.
- Safety: home = waypoint 0, `DistanceFromHomeRule` (máx 5000 m por defecto) verificado con misiones de ~7 km.
- Fotografía: `action_type=1` → `PhotoCapture` por waypoint; contador en `SessionUiState.photosCaptured`.

---

## F. Cambio mínimo en `m2d-core` (documentado)

- `FlightController.translateForLog(cmd): FlightCommand? = translate(cmd)` — expone la traducción para registrar comandos en `.m2dlog` sin duplicar la tabla de traducción.
- `AircraftCapabilities` (nuevo modelo genérico en `aircraft/`): `NONE` y `SIMULATOR`; `AircraftAdapter.capabilities` con default `NONE` (fakes existentes intactos).
- No se modificaron MissionEngine, SafetyEngine ni M2dWriter/M2dReader.

---

## G. Tests (JVM, `flight-android/src/test/kotlin/com/map2drone/flight/`)

| Test | Cubre |
|---|---|
| `TestMissions.kt` | Fixtures `.m2d` (envelope + payload canónico vía `M2dWriter.writeInitial`/`serialize`). |
| `MissionRepositoryTest` | Válido / sha256 manipulado / format_version no soportada / JSON malformado / format marker incorrecto. |
| `FlightSessionTest` | `connect→READY`; `start→COMPLETE` con telemetría, progreso, fotos y `.m2dlog` validado con `M2dLogReader` (linaje, version, records); pause/resume; abort con summary; **safety ABORT** (distancia > 5000 m); RTH. |
| `FlightViewModelTest` | open/error/checksum/read-failure; `start/pause/resume/abort` vía intents con scope `UnconfinedTestDispatcher`; capacidades genéricas. |

- 17 tests de app en verde + 38 jvmTest de `m2d-core` + 339 pytest del backend + ruff limpio.
- Bugs encontrados y corregidos durante la fase:
  - `hexToBytes` devolvía siempre 16 bytes → `payload_sha256` inválido en `.m2dlog`; ahora dimensiona por longitud de hex (32 bytes para sha256).
  - Tests con `paceMs=0` completaban la misión antes de poder observar abort/pause → `paceMs=100` (reloj virtual).
  - Faltaba `kotlin-test` para `kotlin.test.*` en unit tests Android → `testImplementation(kotlin("test"))`.

---

## H. Estado final

- `:flight-android:testDebugUnitTest` ✓ (17), `:m2d-core:jvmTest` ✓ (38), `:flight-android:assembleDebug` ✓.
- Backend: `pytest` ✓ (339), `ruff check app tests` ✓.
- Sin commit (regla de la fase); archivos de estado generados restaurados.
- **Preparación Fase 13 (DJI)**: sustituir `SimulatorAdapter` por un `AircraftAdapter` DJI real manteniendo la misma interfaz; la app y `FlightSession` no cambian.