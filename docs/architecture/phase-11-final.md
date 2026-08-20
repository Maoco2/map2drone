# Fase 11 — Informe final (Map2Drone Flight: `.m2d` + núcleo móvil KMP)

**Fecha:** 2026-08-19
**Referencia:** `phase-11-flight-architecture.md` (arquitectura aprobada de la fase).
**Tests finales:** backend **339 passed** (baseline 10B: 332) · `ruff check app tests` limpio · móvil `:m2d-core:jvmTest` **38 passed**.

La Fase 11 construyó el puente entre el backend y la plataforma móvil de vuelo:
un exportador nativo **`.m2d`** (envelope versionado, inmutable, con hash y
lineage) en el backend, y un **núcleo KMP `m2d-core`** que abre, valida e
interpreta ese `.m2d`, lo traduce a comandos de vuelo vía el `FlightController`
con una única puerta de seguridad (`SafetyEngine`), y lo vuela en simulación a
través del mismo contrato de adaptadores que usará DJI.

Reglas respetadas: **no** se recalculó fotogrametría/GSD/geometría en móvil
(Flight interpreta, no optimiza); el `.m2d` es **inmutable por versión**
(modificar = versión nueva, nunca sobrescribir); la prioridad explícita es
**SafetyEngine > User > MissionEngine**; el hash canónico es **byte-idéntico**
entre Python y Kotlin. **Sin commit.**

---

## A. Qué se implementó

| Paso | Entregable |
|---|---|
| 11.1 | **`docs/architecture/phase-11-flight-architecture.md`** — decisiones, contratos (envelope v1.0, `.m2dlog`, prioridad de seguridad), orden de trabajo 11.1–11.11 |
| 11.2 | **Backend exporter `.m2d`** — `modules/export/m2d.py`: `M2dExporter` (extension `.m2d`), `build_m2d_envelope`, `new_mission_version` (versión nueva inmutable), `lineage_id_for`, `payload_sha256`, `canonical_payload_json`; `PRODUCER_WEB`/`PRODUCER_FLIGHT`; clave `M2D_UMM_PAYLOAD_KEY`. Registrado en `export/__init__.py` y expuesto en `GET /api/v1/export/umm/{fmt}` con `fmt=m2d`; `readiness.py` inyecta el payload canónico antes de validar |
| 11.3 | **Esqueleto KMP** — `mobile/` (Gradle 8.10.2, JDK 17 Temurin): `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `local.properties`, `m2d-core/build.gradle.kts`; target `jvm` siempre, `androidTarget` gated por SDK presente; wrapper generado |
| 11.4 | **`format/` + `geometry/`** — `Hashing` (SHA-256/SHA-1 puros), `CanonicalJson` (sort_keys, sin espacios, ensure_ascii=False), `M2dConstants`, `MissionVersion`, `M2dEnvelope`, `M2dPayload` (lineage + UuidV5), `M2dReader`, `M2dWriter` (writeInitial/writeNewVersion); `Coordinate`, `Distance`, `Bearing` (Geodesy haversine/bearing/destination) |
| 11.5 | **`mission/`** — `MissionDocument.fromEnvelope` (parse + validación), `MissionCommand`, `MissionState` (fases), `MissionEvent`, `MissionEngine` (interpreta waypoints, emite TakeOff/GoTo/Land, eventos de llegada, progreso/ETA) |
| 11.6 | **`flight/`** — `FlightCommand` (Aircraft/Camera/Gimbal), `FlightController` (traducción MissionCommand→adaptadores, puerta única de seguridad, `CommandOutcome`) |
| 11.7 | **`safety/`** — `SafetyEngine` + reglas `BatteryRule`, `DistanceFromHomeRule`, `AltitudeRule`, `GeofenceRule`, `TelemetryLossRule` (gap-based) |
| 11.8 | **Adaptadores** — `aircraft/`, `camera/`, `gimbal/`, `rtk/` (contratos SDK-agnósticos; cámara extendida con captura por intervalo) |
| 11.9 | **`.m2dlog` + simulador** — `log/` (Binary, códigos, `M2dLogWriter`/`M2dLogReader` con checksum), `sim/SimulatorAdapter` (cinemática sobre la ruta; implementa AircraftAdapter+RtkAdapter y delega cámara/gimbal) |
| 11.10 | **Fixture cross-lenguaje** — payload real del backend → canónico JSON + SHA-256 `0d077132…dbc367` embebidos en `CanonicalJsonTest` |
| 11.11 | **Tests móvil** — `CanonicalJsonTest`, `M2dCodecTest`, `MissionDocumentTest`, `MissionEngineTest`, `SafetyEngineTest`, `FlightControllerTest`, `SimulatorAdapterTest`, `M2dLogTest`, `IntegrationTest` + `Fixtures` |

---

## B. Arquitectura después

```
backend/
  modules/export/m2d.py          exporter .m2d (envelope, versionado, sha256, lineage)
  modules/export/__init__.py     registro "m2d" + M2D_UMM_PAYLOAD_KEY
  modules/export/readiness.py    inyección del payload canónico para m2d
  api/v1/endpoints.py            /export/umm/{fmt} → m2d
  tests/test_export_m2d.py       6 tests

mobile/  (Kotlin Multiplatform, m2d-core)
  format/     Hashing · CanonicalJson · M2dEnvelope · M2dPayload · M2dReader/Writer
  geometry/   Coordinate · Geodesy (Distance/Bearing)
  mission/    MissionDocument · MissionEngine · MissionCommand/State/Event
  flight/     FlightCommand · FlightController (gate: Safety > User > Mission)
  safety/     SafetyEngine + 5 reglas
  aircraft/ · camera/ · gimbal/ · rtk/     contratos de adaptadores
  log/        M2dLogWriter/Reader (checksum)
  sim/        SimulatorAdapter (mismo contrato que DJI)
```

**Flujo:** backend produce `.m2d` (UMM → envelope canónico + sha256) → `m2d-core`
abre/valida con `M2dReader` → `MissionDocument.fromEnvelope` → `MissionEngine`
emite `MissionCommand`s → `FlightController` traduce y aplica la puerta de
seguridad → adaptadores (simulador hoy, DJI mañana) ejecutan → telemetría realimenta
el engine (llegada de waypoints, progreso, ETA).

---

## C. Contratos clave

- **`.m2d` v1.0:** `{format:"M2D", format_version:"1.0", mission:{lineage_id,
  version, parent_version, producer, created_at, modified_at, modification_reason},
  payload, sha256}`. Nombre `{lineage_id}_{version:04d}.m2d`. Modificar = versión
  nueva (`new_mission_version`), **nunca sobrescribir**; el reader rechaza sha256
  manipulado y `format_version` no soportada.
- **Canónico:** `json.dumps(payload, sort_keys=True, separators=(",",":"),
  ensure_ascii=False)` + UTF-8. Verificado byte a byte contra Python: fixture
  `0d077132da526865805db3c222d6293314d7b1cdc536187f5186f7c2a5dbc367`.
- **Lineage:** `mission_id` → uuid5(`map2drone.m2d://{created_at|name}`) → uuid5
  del hash del payload (backend y Kotlin coinciden).
- **`.m2dlog`:** magic `M2DL`, v1; TEL 0x01 fijo 48 B (5×f64 + battery u16 +
  gps/rtk/arm u8 + 3 reservados); footer 36 B (u32 record_count + sha256[32]).
- **Prioridad:** la única autoridad de parada es `SafetyEngine.currentAction()`;
  cualquier acción distinta de NONE/WARN bloquea o sobreescribe los comandos
  (misión y usuario) y emite Land/RTL/Pause según severidad.

---

## D. Tests

- **Backend:** 6 nuevos en `test_export_m2d.py` (envelope, versionado inmutable,
  lineage estable, sha256, prod WEB/FLIGHT) → **339 passed**; `ruff check app tests`
  limpio (2 W292 corregidos).
- **Móvil (JVM, 38):** canonical byte-idéntico (3), codec `.m2d` (6), documento
  (2), engine (4), safety (7), controller (5), simulador (3), `.m2dlog` (4),
  **integración completa** (2: volar 5 waypoints a COMPLETO con gate de seguridad
  y aborto por batería crítica mid-flight).
- **Regresión:** 10B y anteriores intactas (pytest completo en verde).

---

## E. Hallazgos y decisiones de diseño

- **`toRadians`/`toDegrees` no disponibles** en `kotlin.math` para este setup
  (verificado con `javap`) → helpers privados basados en `PI` en `Geodesy`.
- **`CameraAdapter.state` vs `GimbalAdapter.state`** (mismo nombre, tipos
  distintos) impide implementar ambas interfaces en la misma clase → el
  `SimulatorAdapter` implementa aircraft+rtk y **delega** cámara/gimbal como
  objetos de primera clase (`sim.camera`, `sim.gimbal`).
- **`TelemetryLossRule` inicial** abortaba con telemetría continua porque
  interpretaba el `timestampMs` misión-relativo como edad; se corrigió a
  detección por **gap** entre snapshots (continuo nunca dispara; un corte >5 s sí).
- **`tryEmit` en SharedFlow sin suscriptores** descarta los comandos iniciales →
  los tests de engine corren el colector antes de `start()` (orden documentado).
- **Android target gated por SDK**: sin Android SDK instalado, el proyecto
  compila el target `jvm`; el warning `Missing androidTarget()` de AGP 8.5.2 es
  benigno y desaparece al configurar `ANDROID_HOME`.

---

## F. Deuda técnica y riesgos

- **Android target sin compilar aquí** (no hay Android SDK en la máquina): el
  código es `commonMain` (sin expect/actual) y quedará compilable a Android en CI.
- **`.m2dlog`**: SAFETY 0x07 y RTK 0x08 están reservados (definidos los códigos,
  sin payload binario aún); la escritura de eventos de seguridad/RTK al log se
  integra cuando se wiree el pipeline real.
- **Watchdog de telemetría**: `TelemetryLossRule` detecta gaps entre snapshots;
  la detección de corte total de telemetría (sin snapshots) es responsabilidad
  del operador/hardware, fuera del alcance del engine.

---

## G. Qué queda después de 11

- Conectar el `SimulatorAdapter`/`FlightController` a la UI de misión móvil
  (preview de advertencias del SafetyEngine antes de volar).
- Adaptador **DJI** real implementando los 4 contratos (aircraft/camera/gimbal/rtk)
  y volar la misma misión sin tocar la pipeline.
- Integrar `.m2dlog` con el telemetry/safety real y exportar el log a los
  informes de vuelo del backend.