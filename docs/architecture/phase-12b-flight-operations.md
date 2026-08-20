# Fase 12B — Mission Library + Preflight + Flight History + Session Review

Estado: **completa** · Alcance: `mobile/flight-android` (shell Android, SimulatorAdapter, sin DJI) · Sin commit.

## Objetivo

Dar al shell de vuelo las operaciones de tierra y pos-vuelo que faltaban en 12A:

1. **Mission Library** — almacén local de `.m2d` con integridad clasificada y "recientes".
2. **Preflight Check** — evaluación prevuelo con regla de START; nada de ello vive en la UI.
3. **Flight History** — registro persistente de cada sesión de vuelo.
4. **Session/Log Review** — apertura y revisión del `.m2dlog` con `M2dLogReader` (canónico).

Reglas de la fase respetadas: sin duplicar motores (MissionEngine/FlightController/SafetyEngine/M2dReader/M2dWriter intactos); **Safety > User > Mission**; las reglas de preflight y START viven en el dominio (no en Compose); un contrato mínimo de sesión fue corregido (documentado abajo).

## Arquitectura

Navegación simple por estado (sin librería de navegación) y persistencia por ficheros JSON (sin base de datos), todo en `flight-android`.

```
AppViewModel (navigator: AppScreen + back-stack)
   │
   ├─ Library ────── MissionDetail ────── Preflight ────── Flight
   └─ History ────── Review
```

## Flujo operativo

```text
.m2d
  ↓
Mission Library
  ↓
Mission Validation / Integrity
  ↓
Mission Open
  ↓
Preflight
  ↓
canStart?
  ├── NO → mostrar FAIL / bloquear vuelo
  └── SÍ
       ↓
Flight Session
       ↓
M2dLogWriter
       ↓
Flight History
       ↓
Session / Log Review
```

Cada flecha es una frontera de dominio verificada por test:

- Un `.m2d` corrupto o de versión no soportada **nunca** llega a ejecución: la Library lo clasifica (`MissionIntegrity`), la UI deshabilita "Open/Preflight", `PreflightService` bloquea con `mission → FAIL` y `FlightViewModel.start()` está gated por `canStart`.
- `Preflight` decide `canStart = checks.none { FAIL }` (WARNING/NOT_APPLICABLE no bloquean).
- `Flight Session` escribe el log, `Flight History` lo referencia por `session_id` y `Session/Log Review` lo valida y resume con el `M2dLogReader` canónico.

## Contrato de identidad de sesión

Un único `session_id` de 16 bytes (SecureRandom) se propaga durante todo el ciclo de vida:

```text
FlightSession.start()  → newLogWriter() genera id y lo usa en M2dLogWriter(sessionId = id)
       │
       ├── sessionIdHex                 (expuesto por FlightSession)
       ├── cabecera .m2dlog             (FlightLog.sessionIdHex() == sessionIdHex)
       ├── FlightHistoryEntry.sessionId (escrito por FlightViewModel.recordHistory)
       └── FlightReviewViewModel.load   (busca la entrada por sessionId → lee el log)
```

Por qué el mismo id: permite reconstruir cadena completa sesión → log → historial → revisión y verificar que un `.m2dlog` pertenece exactamente a la sesión registrada (`Phase12BIntegrationTest` lo asevera). Se corrigió el bug por el que `newLogWriter()` generaba DOS ids distintos (el expuesto y el escrito en el log).

### Responsabilidades de cada módulo

| Módulo | Responsabilidad | Sin dependencia de |
|---|---|---|
| `library/` | Importar/validar `.m2d` (`M2dReader`), clasificar `MissionIntegrity`, persistir `missions/{id}.m2d` + `mission-library.json`, recientes, detalle verbatim | UI, motores (solo consume `M2dReader`/`MissionDocument`) |
| `preflight/` | Evaluación prevuelo tipada, SDK-agnóstica; `canStart`; reusa `AircraftAdapter` + `SafetyEngine` | UI, DJI, `SimulatorAdapter` (el servicio) |
| `history/` | Índice `flight-history.json`; escritura única por sesión; `FlightResult` desde `FlightSummary` | UI |
| `review/` | Clasificar `LogIntegrity` + timeline ligero desde `M2dLogReader` (canónico) | UI |
| `nav/` | `AppScreen` sealed + back-stack en `AppViewModel` (sobrevive rotación) | motores |
| `FlightSession` | Orquestación de m2d-core (sim + safety + controller + engine) y escritura del `.m2dlog`; genera y propaga `session_id` | — (única fuente de la sesión) |

`library/`, `preflight/`, `history/` y `review/` NO importan nada de `androidx.compose`/`androidx.activity`; la UI solo renderiza estados ya calculados. `PreflightService` no referencia `SimulatorAdapter` ni DJI: `PreflightViewModel` (capa de presentación) es quien inyecta la plataforma concreta.

### Paquetes nuevos (src/main/kotlin/com/map2drone/flight)

| Paquete | Ficheros | Responsabilidad |
|---|---|---|
| `library/` | `MissionIntegrity.kt`, `LibraryEntry.kt`, `MissionLibraryRepository.kt`, `MissionDetail.kt`, `MissionLibraryViewModel.kt`, `MissionDetailViewModel.kt` | Import/validación de `.m2d`, índice `mission-library.json`, misión bruta en `missions/{id}.m2d`, recientes, detalle (valores copiados verbatim, sin recalcular) |
| `preflight/` | `PreflightModels.kt`, `PreflightService.kt`, `PreflightViewModel.kt` | Evaluación SDK-agnóstica (consume `AircraftAdapter`/`SafetyEngine`), `canStart = checks.none { FAIL }` |
| `history/` | `FlightHistory.kt`, `FlightHistoryViewModel.kt` | `FlightHistoryEntry` + índice `flight-history.json`; `FlightResult` = COMPLETED/ABORTED/FAILED/UNKNOWN (FAILED reservado) |
| `review/` | `LogReviewModels.kt`, `LogReviewService.kt`, `FlightReviewViewModel.kt` | Clasificación `LogIntegrity` y timeline ligero desde `M2dLogReader` |
| `nav/` | `AppNavigator.kt` | `AppScreen` sealed + back-stack en `AppViewModel` (sobrevive rotación) |

### Preflight (reglas en `PreflightService`)

Checks tipados `PreflightCheck(id, title, status, message)` con `CheckStatus` PASS/WARNING/FAIL/NOT_APPLICABLE:

- `mission` — integridad `MissionIntegrity.VALID` (un misión inválida NUNCA llega a preflight/START).
- `waypoints` — misión sin waypoints → FAIL.
- `aircraft` — `connect()` + `capabilities.supportsMissionExecution` + `maxWaypointCount`.
- `battery` — espejo del `SafetyEngine.BatteryRule`: `<10` FAIL (ABORT), `<15` FAIL (CRITICAL), resto PASS. No se duplican umbrales.
- `gps` — sin fix → FAIL.
- `position` — lat/lon válidos.
- `home` — home = waypoint 0.
- `rtk` — NOT_APPLICABLE si el dron no soporta RTK; WARNING si lo soporta pero no está fijado.
- `safety` — `SafetyEngine` con home = wp0; CRITICAL/ABORT → FAIL.

`canStart = checks.none { status == FAIL }` (WARNING/NOT_APPLICABLE no bloquean). `FlightViewModel.start()` está gated por `state.canStart` (el test lo verifica).

### Persistencia (sin backend, sin DB)

- `filesDir/library/mission-library.json` + `filesDir/library/missions/{id}.m2d`
- `filesDir/history/flight-history.json`
- `filesDir/flight-logs/*.m2dlog` (ya existente desde 12A)

Tolerante a almacenamiento local corrupto: índices inexistentes, vacíos o corruptos degradan a lista vacía (`runCatching` + `getOrDefault(emptyList())`) y toda escritura de fichero/índice está envuelta en `runCatching` — ningún error de IO o JSON puede crashear la app (cubierto por tests).

### Flight History (escritura única)

`FlightViewModel.recordHistory` graba una sola vez por sesión (guard `recordedSessionId`). El resultado se deriva del `FlightSummary` persistido (`toFlightResult()`), capturando la batería inicial del primer telemetry. `logPath` apunta al `.m2dlog` guardado para la revisión posterior.

### Log Review (`LogReviewService`)

`review(bytes)` clasifica `LogIntegrity` desde el `M2dLogReader` canónico:

- `unsupported format_version N` → `UNSUPPORTED_VERSION`
- `body_sha256 mismatch` / `record_count mismatch` → `CHECKSUM_ERROR`
- resto (bad magic, cannot parse, vacío) → `READ_ERROR`
- éxito → `VALID` con `durationMs`, `waypointsEntered`, `photosCaptured`, `safetyEvents` (de records `State` con `safetyState != NOMINAL`, ya que FlightSession NO escribe `Event` de safety), `commands`, `stateEvents` y `timeline` ligera (sin reproducción 3D ni análisis GIS).

## Cambios mínimos de contrato

1. **`FlightSession.kt` (bug real de contrato):** `newLogWriter()` generaba DOS session_id aleatorios — el expuesto por `sessionIdHex` y el escrito en la cabecera del `.m2dlog`. Corregido para que el log y la sesión compartan el mismo id (la revisión puede emparejar sesión↔log).
2. **`FlightSession.kt`:** expone `sessionIdHex` y `sessionStartedAtMs` (necesarios para History/Review).
3. **`build.gradle.kts` (flight-android):** plugin `org.jetbrains.kotlin.plugin.serialization` (para `@Serializable` de índices JSON).
4. **`FlightViewModel.kt`:** parámetro `history: FlightHistoryRepository`; `openMission(id, preflight)`; gate de START; `FlightUiState` + `canStart`, `sessionId`, `historySaved`.
5. **`FlightScreen.kt`:** botón Back y START habilitado solo con `state.canStart`.
6. **`TestMissions.kt` (tests):** parámetro `name` en `envelopeJson/envelope`.

## Tests (46 en `:flight-android:testDebugUnitTest`)

Nuevos: `MissionIntegrityTest`, `MissionLibraryRepositoryTest`, `PreflightServiceTest` (FakeAircraft), `FlightHistoryRepositoryTest`, `LogReviewServiceTest`, `Phase12BIntegrationTest` (import → library → preflight → vuelo → history → review, con `sessionId` del log == sesión). `FlightViewModelTest` actualizado al contrato de preflight/history (nuevos tests `startWithoutPreflightIsGated` y `completedFlightRecordsHistoryOnce`). Tests de tolerancia de almacenamiento: índices inexistentes/vacíos/corruptos no crashean y permiten seguir importando/registrando.

## Gates (cierre de fase, todos verdes)

- `:flight-android:testDebugUnitTest` — 46 tests OK (0 fallos, 9 suites)
- `:m2d-core:jvmTest` — 38 tests OK (0 fallos, 10 suites)
- `:flight-android:assembleDebug` — OK
- `backend` `pytest -q` — 339 passed
- `backend` `ruff check app tests` — clean

## Fuera de alcance (documentado, no implementado)

- Sin DJI (Fase 13): preflight ya es SDK-agnóstico (consume `AircraftAdapter`).
- Sin cálculo en UI de geometría/fotogrametría/GSD/overlap: la app solo muestra valores del dominio.
- `FlightResult.FAILED` declarado y reservado (no inventado).
- Sin reproducción 3D ni análisis GIS en el log review.
- No se modificaron MissionEngine/FlightController/SafetyEngine/M2dReader/M2dWriter ni el backend.
- Consolidación en commit separado (`feat(flight-android): add mission operations workflow`); `backend/map2drone.db` restaurado tras los gates y excluido del repositorio.