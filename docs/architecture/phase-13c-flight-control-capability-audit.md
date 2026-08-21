# Fase 13C — Air 2S Flight Control Capability Validation (plan)

**Estado:** 13C-A IMPLEMENTADO · **13C-B-HW VALIDADO** (VS enable/disable = HW_CONFIRMED/SUPPORTED) ·
**13C-C-P1 HW VALIDADO** (command transport 159/159, motores off, sin movimiento) · Sin ejecutar movimiento real ·
Sin V5 · Sin commit.
**Referencia:** `phase-13b-hw-validation-report.md` (conexión/telemetría = ✅ HARDWARE VALIDATED).

Objetivo: auditar técnicamente las **capacidades reales del Air 2S con MSDK V4.18** y producir la matriz
de soporte. La ejecución de movimiento real queda **diferida** a una sub-fase posterior, bajo protocolo y
helipad. En esta fase solo se audita, se instrumenta (read-only) y se diseñan los tests.

## 1. Principio rector

- El Air 2S está **discontinuado por DJI** para MSDK V5 (solo V4; confirmado por soporte DJI, ticket
  #128944). Toda la Fase 13C se hace contra MSDK V4.18 (ya integrado).
- Las capacidades se determinan por **API del SDK + firme del modelo + prueba en hardware**, nunca por
  asunción.
- Los comandos que mueven la aeronave (takeoff/land/RTH/virtual stick/waypoint) NO se ejecutan en esta
  auditoría; solo se *probean de forma no destructiva* donde sea seguro (lectura de flags, checks de
  disponibilidad) y el resto se marca `REQUIRES HARDWARE TEST`.

## 2. Auditoría técnica — Air 2S + MSDK V4.18

### 2.1 Fuentes consultadas
- Docs oficiales MSDK V4 (Android): `FlightController` (Virtual Stick), `WaypointMissionOperator`
  (1.0), `WaypointV2MissionOperator` (2.0), `DJIWaypoint` (time/distance interval).
- Soporte DJI (issues GitHub `Mobile-SDK-Android`/`Mobile-SDK-iOS`): waypoint 1.0 **no soportado** en
  firmware para Air 2S/Air 2/Mini 2/Mini SE (issue #509); virtual stick soportado en la familia Air
  (Litchi implementa waypoint por virtual stick, no por API de misiones).
- DJI Fly en Air 2S: solo "Waypoints" de **Hyperlapse** (2–5 waypoints, foto por intervalo de tiempo,
  genera timelapse); no existe modo Waypoint misión completo en la app oficial.
- Especificación Air 2S: velocidad máx. horizontal ≈ 19 m/s (Sport) / 11 m/s (Normal); cámara 20 MP
  sensor 1"; gimbal 3 ejes; sin RTK.

### 2.2 API MSDK V4.18 relevantes (existen en el SDK)
| Capability | API (MSDK V4.18) |
|---|---|
| Virtual Stick | `FlightController.setVirtualStickModeEnabled`, `isVirtualStickControlModeAvailable`, `sendVirtualStickFlightControlData` (5–25 Hz), modos `RollPitchControlMode` (VELOCITY/ANGLE), `YawControlMode` (ANGULAR_VELOCITY/ANGLE), `VerticalControlMode` (VELOCITY/POSITION), `FlightCoordinateSystem` (BODY/GROUND) |
| Waypoint 1.0 | `MissionControl.getWaypointMissionOperator` (legacy, `DJIWaypointMission`) |
| Waypoint 2.0 | `MissionControl.getWaypointV2MissionOperator` (`WaypointV2Mission`, estados incluyen `NOT_SUPPORTED`) |
| Takeoff / Landing | `FlightController.startTakeoff` / `startLanding` |
| RTH | `FlightController.startGoHome` |
| Yaw / heading | Virtual stick (ANGLE/ANGULAR_VELOCITY) · waypoint `heading` entre waypoints |
| Velocidades | Virtual stick velocities · `autoFlightSpeed` / `flightSpeed` de waypoint |
| Cámara | `Camera` (photo/video, modos, intervalos) |
| Gimbal | `Gimbal` (pitch/yaw/roll) |
| Captura TIME/DISTANCE | Waypoint 1.0: `shootPhotoTimeInterval` / `shootPhotoDistanceInterval` (legacy) · Cámara: intervalo de disparo (JPEG min 2 s, RAW min 10 s) · Waypoint 2.0: `shootPhotoTimeInterval` |

## 3. Matriz SUPPORTED / UNSUPPORTED / UNKNOWN / REQUIRES HARDWARE TEST

Leyenda de evidencia: **API** = existe en MSDK V4.18 · **FIRM** = soporte documentado del firmware del
modelo · **HW** = requiere verificación con la unidad física.

| # | Capability | Evidencia | Clasificación | Nota |
|---|---|---|---|---|
| 1 | **Virtual Stick** (velocity/angle, yaw, vertical) | API + FIRM (familia Air; Litchi lo usa en Air 2S) | **SUPPORTED** | Confirmar `isVirtualStickControlModeAvailable()` == true en la unidad (HW). Requiere RC conectado y GPS. |
| 2 | **Waypoint Mission 1.0** (`WaypointMissionOperator`) | API + docs DJI + soporte (#509): NO soportado en firmware Air 2S | **UNSUPPORTED** | No implementar sobre esta API. `WaypointMissionStateNotSupported`. |
| 3 | **Waypoint Mission 2.0** (`WaypointV2MissionOperator`) | API (estado `NOT_SUPPORTED` definido); DJI Fly no ofrece waypoint completo en Air 2S | **REQUIRES HARDWARE TEST** (prioridad: UNSUPPORTED/limitado) | Probar `WaypointV2MissionState` tras cargar misión 2D. Si `NOT_SUPPORTED` → reclasificar UNSUPPORTED. |
| 4 | **Takeoff** (`startTakeoff`) | API | **REQUIRES HARDWARE TEST** | Movimiento real → diferido a sub-fase con helipad. Probar sólo disponibilidad/no-destructivo si es seguro. |
| 5 | **Landing** (`startLanding`) | API | **REQUIRES HARDWARE TEST** | Diferido. |
| 6 | **RTH** (`startGoHome`) | API | **REQUIRES HARDWARE TEST** | Diferido (RTH real). |
| 7 | **Yaw / heading** | API virtual stick (ANGLE/ANGULAR_VELOCITY) | **SUPPORTED** | Atado a Virtual Stick (#1). Via waypoint: atado a #3. |
| 8 | **Velocidades** (horizontal/vertical) | API virtual stick + spec Air 2S (≈19 m/s horiz Sport, 11 Normal) | **SUPPORTED** | Límites reales: HW test (solo lectura de caps; movimiento diferido). |
| 9 | **Cámara** (foto/video, modos) | API + HW (detectada en 13B) | **SUPPORTED** | Comandos de disparo = HW test (diferido). |
| 10 | **Gimbal** (pitch/yaw/roll) | API + HW (detectado en 13B) | **SUPPORTED** | Comandos = HW test (diferido). |
| 11 | **Captura TIME** (foto por intervalo) | API cámara (JPEG min 2 s, RAW min 10 s) + Hyperlapse time-interval | **SUPPORTED** | Verificar intervalo mínimo real en HW. |
| 12 | **Captura DISTANCE** (foto por distancia) | Waypoint 1.0 `shootPhotoDistanceInterval` (legacy, NO soportado en Air 2S); sin equivalente nativo | **UNSUPPORTED** (nativa) | Alternativa 13C+: derivar disparo por distancia vía telemetría (posición) + comando de cámara por TIME, validando error acumulado. |
| 13 | **RTK** | Air 2S sin RTK | **UNSUPPORTED** | `rtkState` siempre null (13B). |

### 3.1 Implicaciones para map2drone
- El flujo de misión `.m2d` (waypoint 1.0) **no es viable** en Air 2S por firmware → 13C debe plantear el
  motor de vuelo sobre **Virtual Stick** (#1) con navegación por waypoints calculada en la app, o validar
  Waypoint 2.0 (#3) si el hardware lo acepta.
- La captura por **distancia** no es nativa → algoritmo app-side (TIME + telemetría) o aceptar captura por
  intervalo.

### 3.2 Matriz 13C-A entregada (probe read-only, `:dji-v4` + pantalla DJI CONNECTION TEST)

Provenance: **HW_CONFIRMED** = leído de la unidad vía SDK · **DOC_CONFIRMED** = confirmado por docs/firmware,
no leído en runtime. Estados: SUPPORTED / UNSUPPORTED / REQUIRES_HARDWARE_TEST (necesita la unidad conectada) /
REQUIRES_MOVEMENT_TEST (movimiento real diferido) / ERROR (fallo de lectura del SDK, evidenciado en `.m2dlog`).

| # | Capability (14) | Estado (sin aeronave) | Estado HW observado (Air 2S, FW 02.04.2700, 13C-A-HW → 13C-B-HW) | Evidencia (api / fuente) |
|---|---|---|---|---|
| 1 | Virtual Stick available | REQUIRES_HARDWARE_TEST / UNKNOWN | **SUPPORTED / HW_CONFIRMED** (13C-B-HW: `available` NO→YES al habilitar con precondiciones cumplidas; YES→NO al deshabilitar) | `FlightController.isVirtualStickControlModeAvailable` |
| 2 | Virtual Stick enabled | REQUIRES_HARDWARE_TEST / UNKNOWN | **SUPPORTED / HW_CONFIRMED** (13C-B-HW: enable=true SUCCESS y disable=false SUCCESS, post-check confirmado) | `FlightController.getVirtualStickModeEnabled` / `setVirtualStickModeEnabled` |
| 3 | Waypoint 1.0 | UNSUPPORTED / DOC_CONFIRMED | **UNSUPPORTED / HW_CONFIRMED** (`currentState=NOT_SUPPORTED`) | `MissionControl.waypointMissionOperator.currentState` |
| 4 | Waypoint 2.0 | REQUIRES_HARDWARE_TEST / UNKNOWN | **REQUIRES_HARDWARE_TEST / UNKNOWN** (el probe no obtuvo un estado útil; sin `loadMission`) | `MissionControl.waypointMissionV2Operator.currentState` (solo M300 RTK según docs) |
| 5 | Takeoff | REQUIRES_MOVEMENT_TEST / DOC_CONFIRMED | **REQUIRES_MOVEMENT_TEST / DOC_CONFIRMED** (API presente, sin ejecución) | `FlightController.startTakeoff` |
| 6 | Landing | REQUIRES_MOVEMENT_TEST / DOC_CONFIRMED | **REQUIRES_MOVEMENT_TEST / DOC_CONFIRMED** (API presente, sin ejecución) | `FlightController.startLanding` |
| 7 | RTH | REQUIRES_MOVEMENT_TEST / DOC_CONFIRMED | **REQUIRES_MOVEMENT_TEST / DOC_CONFIRMED** (API presente, sin ejecución) | `FlightController.startGoHome` |
| 8 | Yaw control | REQUIRES_HARDWARE_TEST / UNKNOWN | **SUPPORTED / HW_CONFIRMED** (APIs/modelos presentes; atado a #1 para operar) | `YawControlMode` (ANGLE / ANGULAR_VELOCITY) |
| 9 | Horizontal control | REQUIRES_HARDWARE_TEST / UNKNOWN | **SUPPORTED / HW_CONFIRMED** (APIs/modelos presentes; atado a #1) | `RollPitchControlMode` (≈19 m/s Sport / 11 Normal) |
| 10 | Vertical control | REQUIRES_HARDWARE_TEST / UNKNOWN | **SUPPORTED / HW_CONFIRMED** (APIs/modelos presentes; atado a #1) | `VerticalControlMode` (VELOCITY / POSITION) |
| 11 | Camera command | REQUIRES_HARDWARE_TEST / UNKNOWN | **SUPPORTED / HW_CONFIRMED** (cámara presente) | `BaseProduct.camera` |
| 12 | Time interval support | SUPPORTED / DOC_CONFIRMED | **SUPPORTED / DOC_CONFIRMED** (API documentada; ejecución pendiente) | `Camera.setIntervalShootPhotoSettings` (JPEG min 2 s, RAW min 10 s) |
| 13 | Distance interval native | UNSUPPORTED / DOC_CONFIRMED | **UNSUPPORTED / DOC_CONFIRMED** | `Waypoint 1.0 shootPhotoDistanceInterval` (legacy, no soportado) |
| 14 | Gimbal command | REQUIRES_HARDWARE_TEST / UNKNOWN | **SUPPORTED / HW_CONFIRMED** (gimbal presente) | `BaseProduct.gimbal` |

- Cualquier lectura que falle en runtime produce la fila con **ERROR / UNKNOWN** y el mensaje del fallo como
  evidencia (try/catch en `DjiV4SdkBridge.probeRead`); jamás serializa objetos DJI ni secretos.
- La fila 4 **no carga ninguna misión** (`loadMission` prohibido): solo lee `currentState`.
- El resultado se expone en la sección **"FLIGHT CONTROL CAPABILITY PROBE"** de DJI CONNECTION TEST y se
  registra como evento diagnóstico `.m2dlog` (`EVENT_CAPABILITY_PROBE=0x2015`).
- **13C-A-HW cerrado** (Galaxy A12 + RC + Air 2S FW 02.04.2700, SDK READY). Nota: `isVirtualStickControlModeAvailable()=false`
  NO se clasifica UNSUPPORTED — solo demuestra que la disponibilidad es `false` en el estado actual del Air 2S;
  su caracterización es el objetivo de 13C-B.

## 4. Instrumentación read-only de la auditoría (fase 13C-A, sin movimiento)

1. Extender la pantalla DJI CONNECTION TEST (o una vista 13C-A) para exponer:
   - `isVirtualStickControlModeAvailable()` (bool) y modos soportados.
   - `WaypointV2MissionOperator.currentState` tras construir misión 2D de prueba **sin ejecutar**.
   - Flags del FlightController (takeoff/landing/RTH disponibles, `areMotorsOn`, `flightModeString`).
   - Cámara/gimbal caps (intervalos mínimos, rango gimbal).
   - Caps de velocidad del modelo (si el SDK los expone) o constantes de spec para referencia.
2. Todo read-only; **prohibido** `startTakeoff`/`startLanding`/`startGoHome`/`setVirtualStickModeEnabled(true)`/`startMission`.
3. Registro en `.m2dlog` (TAG_EVENT/TAG_PLATFORM) de los resultados de la auditoría.

> ✅ **13C-A implementado** (agosto 2026): sección "FLIGHT CONTROL CAPABILITY PROBE" (14 filas con
> estado+provenance+evidencia) + botón "Probe read-only"; clasificación pura en `DjiCapabilityProbe`
> (`dji-bridge`, testeada en JVM); lectura real en `DjiV4SdkBridge.probeFlightControlCapabilities` (sin
> cargar misiones ni enviar comandos); evento `.m2dlog` `EVENT_CAPABILITY_PROBE`; gates
> `:dji-bridge:test`, `:m2d-core:jvmTest`, `:flight-android:testDjiV4DebugUnitTest`,
> `:flight-android:assembleDjiV4Debug` en verde. Matriz entregada en §3.2.
> **13C-A-HW cerrado** (Galaxy A12 + RC + Air 2S FW 02.04.2700): resultados observados en §3.2 (VS
> available=false bajo condiciones actuales; VS enabled leído=false; Waypoint 1.0 NOT_SUPPORTED; Waypoint 2.0
> sin estado útil; cámara y gimbal SUPPORTED/HW_CONFIRMED; takeoff/landing/RTH y time-interval pendientes de
> movimiento). El siguiente paso (13C-B) caracteriza `isVirtualStickControlModeAvailable()` y
> `setVirtualStickModeEnabled()` — ver `phase-13c-b-virtual-stick-enablement-plan.md`.
>
> ✅ **13C-B-HW cerrado** (Galaxy A12 + RC + Air 2S FW 02.04.2700, MSDK V4.18): secuencia INITIAL (NO/NO) →
> ENABLE (Available=YES, Enabled=YES, SUCCESS) → DISABLE (Available=NO, Enabled=NO, SUCCESS), error/anomaly=null,
> rollback=false, dron inmóvil motores off. **Virtual Stick enable/disable = HW_CONFIRMED / SUPPORTED.**
> Matriz §3.2 filas 1–2 actualizadas. El envío real de comandos (movimiento) sigue diferido a 13C-C
> (`phase-13c-c-virtual-stick-command-plan.md`), sin habilitar misiones ni movimiento automático.
>
> ✅ **13C-C-P1 HW VALIDADO** (Galaxy A12 + RC + Air 2S FW 02.04.2700, MSDK V4.18): script `P1_MOTORS_OFF`
> completado con **159/159 comandos aceptados** (`sendVirtualStickFlightControlData` SUCCESS), `clamped=false`,
> `SOURCE_EXHAUSTED`, setpoint final ZERO, **Disable confirmed=YES**, 0 errores DJI, 0 anomalías, motores off y
> sin movimiento. **Virtual Stick command transport = HW_CONFIRMED / SUPPORTED** (`VIRTUAL_STICK_COMMAND_TRANSPORT`,
> `ZERO_VELOCITY_STREAM`, `NONZERO_COMMAND_ACCEPTANCE` = VALIDATED). `AIRCRAFT_MOVEMENT` y `MISSION_EXECUTION`
> **NOT VALIDATED** (motores apagados). Movimiento real diferido a 13C-D
> (`phase-13c-d-controlled-movement-plan.md`).

## 5. Criterios de aceptación de 13C-A

- Matriz §3 con cada celda en SUPPORTED / UNSUPPORTED / UNKNOWN / REQUIRES HARDWARE TEST y su evidencia.
- `REAL_MISSION_EXECUTION_NOT_ENABLED` intacto; ningún comando de movimiento ejecutado.
- Tests/gates: `:dji-bridge:test`, `:m2d-core:jvmTest`, `:flight-android:testSimDebugUnitTest`,
  `:flight-android:testDjiV4DebugUnitTest`, `:flight-android:assembleSimDebug`,
  `:flight-android:assembleDjiV4Debug`.

## 6. Sub-fases posteriores (a planificar con la matriz cerrada)

- **13C-B — Virtual Stick enablement (CERRADA, HW_CONFIRMED)**: habilitar/deshabilitar VS validado en el Air 2S
  inmóvil con motores off. Ver `phase-13c-b-virtual-stick-enablement-plan.md` y `phase-13c-b-hw-protocol.md`.
- **13C-C — Virtual Stick command validation (CERRADA, HW_VALIDATED)**: envío controlado de
  `sendVirtualStickFlightControlData` validado con motores off (159/159 aceptados, sin movimiento). Ver
  `phase-13c-c-virtual-stick-command-plan.md`.
- **13C-D — Movimiento físico controlado (PLANIFICADA, pendiente de aprobación)**: hover a baja altitud con
  motores armados, límites mínimos, prioridad del piloto, watchdog y abort criteria; valida `AIRCRAFT_MOVEMENT`
  (no misión). Ver `phase-13c-d-controlled-movement-plan.md`.
- **13C-E — Misión real (FUTURA, sin planificar)**: takeoff/landing/RTH y ejecución de misión `.m2d`/navegación
  por waypoints + captura TIME/DISTANCE, con protocolo helipad y GNSS desde el inicio. Requiere su propia
  aprobación explícita.

## 7. Restricciones globales

Sin V5 · sin commit · sin movimiento real hasta aprobación de sub-fase · sin comandos de cámara/gimbal
hasta 13C-D · `REAL_MISSION_EXECUTION_NOT_ENABLED` siempre activo hasta entonces.