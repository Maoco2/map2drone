# Fase 11 — Map2Drone Flight: Arquitectura técnica y contratos

**Fecha:** 2026-08-19
**Estado:** APROBADA CON AJUSTES — lista para implementación.
**Principio fundamental:** Map2Drone Flight **ejecuta e interpreta** la misión; **no recalcula** GSD, fotogrametría, optimización, intervalos científicos ni geometría de misión. Consume e interpreta el UMM exportado desde Map2Drone Web.

---

## A. Visión

Map2Drone Flight es la aplicación de vuelo (companion) del ecosistema. Flujo:

```
Map2Drone Web → UMM → .m2d → Map2Drone Flight → FlightController → AircraftAdapter (DJI / Simulator / Future)
```

- Ejecuta misiones generadas por Web sin recalcular su ingeniería fotogramétrica.
- Acepta `.m2d` exportados desde Web y, posteriormente, descargados/sincronizados desde Web.
- Las modificaciones hechas en Flight generan una **nueva versión de misión**; nunca se sobrescribe la original.
- Primera plataforma: **Android (Kotlin)**. La arquitectura permite **iOS** después (Kotlin Multiplatform).
- **Liviana** para dispositivos Android de gama media (sin Room, sin librerías GIS pesadas, geometría in-house).

Alcance de esta fase: arquitectura + contratos + m2d-core + backend exporter `.m2d`. **Fuera de alcance:** DJI SDK, UI Android, sync a Web, targets iOS.

---

## B. Decisiones de arquitectura (aprobadas)

| # | Decisión |
|---|---|
| 1 | `.m2d` = **envelope JSON versionado** con versionado inmutable (lineage/version/parent) y `sha256` del payload canónico. |
| 2 | Código móvil en **monorepo** bajo `mobile/`. |
| 3 | `m2d-core` KMP con targets **android + jvm ahora**, iOS después (código 100 % commonMain sin APIs de plataforma). |
| 4 | Exporter `.m2d` en el **backend en esta fase** (contrato Web→Flight). |
| 5 | **FlightController** capa independiente entre MissionEngine y AircraftAdapter. |
| 6 | Prioridad explícita: **SafetyEngine > User Commands > MissionEngine**. |
| 7 | **SimulatorAdapter** ciudadano de primera clase: implementa las mismas 4 interfaces que los adaptadores reales. |
| 8 | `.m2dlog` con trazabilidad exacta vuelo↔misión (session_id, lineage_id, mission_version, payload_sha256) y tags reservados SAFETY/RTK. |

---

## C. Formato `.m2d` (contrato v1.0)

```jsonc
{
  "format": "M2D",
  "format_version": "1.0",
  "mission": {
    "lineage_id": "uuid",
    "version": 1,                    // mission_version, >= 1, monotónico
    "parent_version": null,          // null en v1; apunta a la versión anterior
    "producer": "MAP2DRONE_WEB",     // "MAP2DRONE_WEB" | "MAP2DRONE_FLIGHT"
    "created_at": "ISO-8601 UTC",
    "modified_at": null,
    "modification_reason": null
  },
  "payload": { /* UniversalMission v1.0 canónico */ },
  "sha256": "hex del payload canónico"
}
```

### Reglas inmutables

- El `sha256` protege el **payload canónico de esa versión exacta**.
- Modificar → payload cambia → `sha256` cambia → `version = +1` → `parent_version` apunta a la versión anterior → `modified_at` y `modification_reason` se completan.
- **Nunca se sobrescribe** la versión anterior. Convención de nombre: `{lineage_id}_{version:04d}.m2d`.
- El payload es el `UniversalMission.model_dump(mode="json")` canónico (serializer `mission_to_dict`).
- Flight valida `format`, `format_version` y `sha256` al abrir; si no cuadra → **rechaza sin mutar**.

### `MissionVersion`

```kotlin
data class MissionVersion(
    val lineageId: String,        // UUID
    val version: Int,             // >= 1
    val parentVersion: Int?,      // null en v1
    val producer: M2dProducer,    // MAP2DRONE_WEB | MAP2DRONE_FLIGHT
    val createdAt: String,        // ISO-8601 UTC
    val modifiedAt: String?,
    val modificationReason: String?
)
```

---

## D. Estructura del repositorio

```
map2drone/
  backend/                # + exporter m2d (11.2)
  frontend/
  mobile/
    settings.gradle.kts
    build.gradle.kts
    m2d-core/             # KMP: android + jvm (ios después)
      build.gradle.kts
      src/commonMain/kotlin/com/map2drone/m2d/
        format/    M2dEnvelope, M2dPayload, M2dReader, M2dWriter, MissionVersion
        mission/   MissionDocument, MissionEngine, MissionState, MissionEvent, MissionCommand
        flight/    FlightController, FlightCommand, FlightState
        safety/    SafetyEngine, SafetyState, SafetyRule, SafetyAction
        aircraft/  AircraftAdapter, AircraftState, AircraftEvent
        camera/    CameraAdapter, CameraState, CaptureEvent
        gimbal/    GimbalAdapter, GimbalState
        rtk/       RtkAdapter, RtkStatus
        log/       M2dLogWriter, M2dLogReader, FlightRecord
        sim/       SimulatorAdapter
        geometry/  Distance, Bearing, Coordinate
      src/jvmTest/kotlin/…        # tests unitarios JVM
  docs/architecture/phase-11-flight-architecture.md
```

### Dependencias `m2d-core` (liviano)

- Kotlin 2.x · `kotlinx-serialization` · `kotlinx-coroutines` · `kotlinx-datetime`.
- Geometría (UTM/haversine/bearing) **in-house** en `geometry/` — sin librería GIS pesada.
- Sin Room, sin SDK DJI, sin UI.

---

## E. MissionEngine y FlightController (separación estricta)

```
┌─────────────────┐
│ MissionEngine   │   Interpreta la misión · estado/progreso
└────────┬────────┘
         │ MissionCommand (abstracto)
         ▼
┌─────────────────┐
│ FlightController│   Traduce comandos · gate de seguridad
└────────┬────────┘
         │ FlightCommand (concreto, SDK-agnóstico)
         ▼
┌─────────────────┐
│ AircraftAdapter │   DJI / Simulator / Future
└─────────────────┘
```

- `mission/MissionCommand` (emitido por MissionEngine, abstracto):
  `GO_TO_WAYPOINT · SET_SPEED · START_PHOTO_TIME · START_PHOTO_DISTANCE · STOP_CAPTURE · SET_GIMBAL · PAUSE · RESUME · RTH · LAND · TAKE_OFF`.
- `flight/FlightCommand` (concreto, hacia los adaptadores):
  `AircraftCommand` (Goto, SetSpeed, SetHeading, TakeOff, Land, RTL, Pause, Resume, Hover) ·
  `CameraCommand` (StartInterval, StartDistance, Stop, TriggerNow) ·
  `GimbalCommand` (SetPitch, SetYaw, SetMode).
- **MissionEngine nunca conoce DJI ni ningún SDK.**
- FlightController rutea cada comando al adaptador correcto (shutter → CameraAdapter, pitch → GimbalAdapter) y aplica la autorización de SafetyEngine.

### MissionEngine — máquina de estados

```
IDLE → LOADED → READY → PREFLIGHT → TAKEOFF → ACTIVE
ACTIVE → TRANSIT | TURN | PHOTO | PAUSE   (sub-estados según el plan)
ACTIVE → LANDING → COMPLETE
cualquier estado activo → ABORTED
```

Entrada: `(MissionDocument, TelemetrySnapshot)`. Salidas: `MissionState` (fase, waypoint actual/próximo, progreso %, distancia, ETA) + cola de `MissionCommand`. **Cero fotogrametría/optimización.**

---

## F. SafetyEngine (prioridad explícita)

**Regla: `SafetyEngine > User Commands > MissionEngine`.**

```
                 ┌──────────────┐
                 │ SafetyEngine │  autorización (bloquea/pausa/aborta/forza)
                 └──────┬───────┘
                        ▼
┌─────────────┐         ▼
│ User Input  │ ──► FlightController ──► AircraftAdapter
└─────────────┘         ▲
                        │ MissionCommand
                 ┌──────┴───────┐
                 │MissionEngine │
                 └──────────────┘
```

- Ejemplo: MissionEngine CONTINUE + User CONTINUE + Safety **ABORT** → resultado **ABORT**.
- `SafetyState`: `NOMINAL | WARNING | CRITICAL | ABORT`.
- `SafetyAction`: `NONE | WARN | REDUCE_SPEED | PAUSE | RTL | LAND | ABORT`.
- `SafetyRule` (interfaz): batería mínima, geofence, distancia/altitud máx, pérdida de telemetría/conexión, GPS/RTK degradado, clearance de giro.
- El gate se aplica en **FlightController** (único punto de comando hacia los adaptadores).

---

## G. Interfaces de adaptadores (SDK-agnósticas)

```kotlin
interface AircraftAdapter {
    val type: AircraftType                     // DJI | SIMULATOR | FUTURE
    suspend fun connect(): Result<Unit>
    suspend fun disconnect()
    val telemetry: Flow<TelemetrySnapshot>
    val events: Flow<AircraftEvent>
    suspend fun command(cmd: AircraftCommand): Result<Unit>
    fun supports(cmd: AircraftCommand): Boolean
}

interface RtkAdapter   { val status: Flow<RtkStatus> }   // NONE|SINGLE|FLOAT|RTK_FIX + baseline/accuracy
interface CameraAdapter{ val state: StateFlow<CameraState>; val captures: Flow<CaptureEvent>; suspend fun triggerShutter(): Result<Unit> }
interface GimbalAdapter{ val state: Flow<GimbalState>; suspend fun setPitch(deg: Double): Result<Unit> }
```

Principio: **interfaz contra el SDK del dron, no al revés** → DJI (MSDK) e iOS la implementan sin tocar los engines.

---

## H. `.m2dlog` (contrato binario)

```
Header fijo:
  magic "M2DL" | format_version u16 = 1 | session_id uuid16
  lineage_id uuid16 | mission_version u32 | payload_sha256[32]
  started_at_ms u64 | sample_period_ms u16 | reserved

Records: tag u8 | len u16 | dt_ms u32 | payload
  0x01 TEL           (fijo 48 B: lat/lon/alt/heading/speed/battery/gps/rtk/arm)
  0x02 WAYPOINT_ENTER (u32 index)
  0x03 PHOTO         (u32 photo_index + éxito)
  0x04 STATE         (MissionState u8 + SafetyState u8)
  0x05 CMD           (FlightCommand + resultado)
  0x06 EVENT         (warning/abort: code u16 + mensaje)
  0x07 SAFETY        (RESERVADO para el futuro)
  0x08 RTK           (RESERVADO para el futuro)

Footer: record_count u32 + body_sha256[32]
```

- Trazabilidad exacta: `session_id` · `lineage_id` · `mission_version` · `payload_sha256` vinculan cada vuelo a la versión exacta de misión.
- Tope y rotación (~10 MB) para gama media; big-endian (estilo LCHM) con checksum y versión explícitos.
- Los tags SAFETY/RTK quedan **reservados**; hoy EVENT puede transportarlos.

---

## I. SimulatorAdapter (ciudadano de primera clase)

Implementa las **mismas 4 interfaces**: `AircraftAdapter`, `CameraAdapter`, `GimbalAdapter`, `RtkAdapter`. Modelo cinemático sobre la ruta interpretada por MissionEngine — mismo flujo lógico que DJI. Usos: abrir `.m2d`, ejecutar en modo simulación (ruta/velocidad/fotos/giros/warnings), revisar warnings, y luego conectarse al dron real sin cambiar el pipeline. Escribe `.m2dlog`.

```
                 ┌──────────────────────┐
                 │    MissionEngine     │
                 └──────────┬───────────┘
                            │ Interfaces
          ┌─────────────────┼─────────────────┐
          ▼                 ▼                 ▼
     SimulatorAdapter   DJIAdapter       FutureAdapter
```

---

## J. Trazabilidad completa

```
MISSION
   ├── lineage_id
   ├── mission_version
   └── payload_sha256
           │
           ▼
       FLIGHT SESSION
           │
           ▼
         .m2dlog
```

Sabemos exactamente qué versión de qué misión ejecutó cada vuelo.

---

## K. Orden de implementación

| Paso | Entregable |
|---|---|
| 11.1 | Documento de arquitectura (este) |
| 11.2 | Backend: exporter `m2d` (`export/m2d.py` + factory) |
| 11.3 | Esqueleto `mobile/` + `m2d-core` (Gradle KMP android+jvm) |
| 11.4 | Codec `.m2d` (`format/`) con versionado inmutable + sha256 |
| 11.5 | `mission/`: `MissionDocument` + `MissionEngine` |
| 11.6 | `flight/`: `FlightController` capa independiente |
| 11.7 | `safety/`: `SafetyEngine` con prioridad explícita |
| 11.8 | Interfaces `aircraft/`, `camera/`, `gimbal/`, `rtk/` |
| 11.9 | `log/`: `.m2dlog` con trazabilidad |
| 11.10 | `sim/`: `SimulatorAdapter` |
| 11.11 | Tests de integración + gates de regresión + informe final |

## L. Gates de regresión y cierre

- Backend: `pytest` (333+ passed) + `ruff check` limpio.
- `mobile/m2d-core`: `./gradlew :m2d-core:jvmTest` verde.
- Frontend intacto.
- **Sin commit.**
- Informe final: archivos creados/modificados, arquitectura final, tests, deudas para la siguiente fase (DJI SDK, UI Android, sync Web, targets iOS).