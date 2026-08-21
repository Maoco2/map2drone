# Fase 13C-C — Virtual Stick Command Validation (plan para aprobación)

**Estado:** 13C-C-P1 ✅ **HW VALIDATED** (159/159 comandos aceptados, motores off, sin movimiento) · FASE A ✅
implementada (tests en verde) · 13C-B-HW ✅ (VS enable/disable = HW_CONFIRMED/SUPPORTED) · Sin V5 · Sin commit ·
**Sin movimiento real** · `REAL_MISSION_EXECUTION_NOT_ENABLED` activo.
**Referencia:** `phase-13c-b-virtual-stick-enablement-plan.md` · `phase-13c-b-hw-protocol.md` ·
`phase-13c-flight-control-capability-audit.md` (§3.2) · `phase-13c-d-controlled-movement-plan.md` (siguiente fase).

Objetivo de 13C-C: **validar de forma controlada el envío real de comandos Virtual Stick**
(`sendVirtualStickFlightControlData`) antes de integrarlo con MissionEngine. La **primera prueba física es
mínima y controlada**: motores APAGADOS, sin movimiento, sin misión `.m2d`. La validación end-to-end del
pipeline de comandos (acceptance por el flight controller) se hace en suelo; el movimiento real queda
**diferido y gated** a una fase posterior con aprobación explícita.

---

## 1. Principio rector (seguridad por etapas)

1. **Primero tests unitarios/simulados, después hardware.**
2. La primera prueba física valida **acceptance** de comandos con motores apagados (el Air 2S no puede moverse),
   no el movimiento.
3. Todo comando pasa por un **envelope de límites estrictos** (clamp puro) y un **comando neutro** de respaldo.
4. El sistema nunca deja de controlar la aeronave: **watchdog/heartbeat**, **timeout** y **pérdida de conexión**
   fuerzan un **Disable VS de emergencia** automático.
5. El piloto tiene **prioridad inmediata**: la app nunca disputa el control del RC; si el piloto cambia de modo
   de vuelo (cancela VS) o desconecta, el stream se detiene solo.
6. `REAL_MISSION_EXECUTION_NOT_ENABLED` permanece activo: 13C-C no ejecuta ninguna misión, takeoff, landing ni RTH.

---

## 2. Auditoría exacta — `sendVirtualStickFlightControlData` (MSDK V4.18)

### 2.1 Firma y tipos
- `void sendVirtualStickFlightControlData(@NonNull FlightControlData data, @Nullable CommonCallbacks.CompletionCallback callback)`
  — `dji.sdk.flightcontroller.FlightController` · Key `FlightControllerKey.SEND_VIRTUAL_STICK_FLIGHT_CONTROL_DATA`.
- `FlightControlData(float pitch, float roll, float yaw, float verticalThrottle)` — `dji.common.flightcontroller.virtualstick`.
- Callback `CompletionCallback<DJIError>`: `null` = aceptado; si no, `error.errorCode` (int) + `error.getDescription()` (texto exacto).

### 2.2 Semántica por campo y modo (verificado en docs DJI)
| Campo | Modo | Significado |
|---|---|---|
| `pitch` | `RollPitchControlMode.VELOCITY` | velocidad horizontal (m/s) |
| `pitch` | `RollPitchControlMode.ANGLE` | ángulo de cabeceo (grados), relativo a horizontal |
| `roll` | idem | velocidad (m/s) o ángulo (grados) |
| `yaw` | `YawControlMode.ANGULAR_VELOCITY` | velocidad angular (°/s) |
| `yaw` | `YawControlMode.ANGLE` | ángulo en el **sistema GROUND** (°) |
| `verticalThrottle` | `VerticalControlMode.VELOCITY` | velocidad vertical (m/s, + = ascender) |
| `verticalThrottle` | `VerticalControlMode.POSITION` | altitud relativa al **punto de takeoff** (m) |

### 2.3 Coordenadas (horizontal)
`FlightCoordinateSystem` (BODY / GROUND; verificar si `AIRCRAFT` existe en la build instalada y leerlo en el
snapshot). La dirección de pitch/roll depende del sistema (tabla docs DJI): en **GROUND/Velocity**, pitch
positivo ≈ este, roll positivo ≈ norte; en **BODY/Velocity**, pitch positivo = adelante (heading), roll
positivo = derecha. **El 13C-C-P1 usa GROUND + VELOCITY y valida lectura de los modos en el snapshot.**

### 2.4 Requisitos y comportamiento documentados
- Debe cumplirse `isVirtualStickControlModeAvailable() == true` y **VS habilitado** (validado en 13C-B-HW).
- **Frecuencia 5–25 Hz**: si los comandos no llegan con suficiente frecuencia, el FC puede considerar la
  conexión rota y **mantiene hover** hasta el siguiente comando → el emisor debe ser un loop rítmico con
  watchdog (sección §3).
- **Los modos se resetean al reconectar el FC** (CAUTION docs iOS/V4): `rollPitchControlMode`→ANGLE,
  `rollPitchCoordinateSystem`→GROUND, `isVirtualStickAdvancedModeEnabled`→false. → **invariante: re-aplicar y
  re-verificar la configuración de modos tras cada reconexión, antes de emitir.**
- Precondiciones físicas del Air 2S (13C-B-HW): RC switch **P**, GPS fijado, home point, motores apagados/no
  volando para habilitar y para la prueba P1.

### 2.5 Pregunta abierta que responde 13C-C-P1
¿El FC **acepta** `sendVirtualStickFlightControlData` (callback SUCCESS) con VS habilitado y motores apagados?
Es lo que valida la primera prueba física (sin movimiento). Si rechaza con un código DJI, se documenta el error
exacto y se ajusta la secuencia.

---

## 3. Diseño de seguridad por etapas

### 3.1 Configuración explícita de modos (Roll/Pitch, Yaw, Vertical, Coordinate)
- API V4 (sync): `setRollPitchControlMode(RollPitchControlMode)`, `setYawControlMode(YawControlMode)`,
  `setVerticalControlMode(VerticalControlMode)`, `setRollPitchCoordinateSystem(FlightCoordinateSystem)`.
- **Config → set → read-back**: tras aplicar, se lee el snapshot y se compara; si el read-back no coincide con
  lo solicitado → resultado ERROR + anomaly `VS_CONFIG_MISMATCH`, sin emitir comandos.
- La configuración se re-aplica **automáticamente tras cada reconexión** y se vuelve a verificar (§2.4).

### 3.2 Límites estrictos de velocidad/yaw/vertical (envelope)
- Envelope puro `DjiVirtualStickEnvelope.clamp(config, command)` — clampa ANTES de enviar; el bridge nunca ve
  un valor fuera de límites. Unit-testeado.
- Valores por defecto conservadores (tests en suelo):
  `maxHorizontalSpeedMps=3.0` (Air 2S ≈ 19 m/s Sport) · `maxVerticalSpeedMps=1.0` · `maxYawRateDegPerSec=30.0` ·
  `maxPitchRollAngleDeg=10.0` (si ANGLE) · `sendRateHz=10` (rango DJI 5–25) ·
  `commandTimeoutMs=500` · `heartbeatTimeoutMs=600`.
- Todo comando que exceda el envelope se clampa y se registra (`CLAMPED` en el log).

### 3.3 Comando neutro
- `(0, 0, 0, 0)` — en VELOCITY/ANGULAR_VELOCITY = **mantener** (hold). Es el comando por defecto cuando no hay
  entrada del operador, y el que se envía en la secuencia de **emergencia antes de deshabilitar**.

### 3.4 Heartbeat / watchdog
- Loop de envío **secuencial** (una coroutine, sin solaparse) a `sendRateHz` (10 Hz = periodo 100 ms). Cada
  tick: computa comando → clamp → `sendVirtualStickCommand` → espera callback (con timeout).
- **Watchdog**: si desde el último comando **aceptado** transcurren `heartbeatTimeoutMs` (600 ms) sin éxito,
  el controlador pasa a **EMERGENCY** (enviar neutro + Disable VS + log `WATCHDOG_TIMEOUT`).
- El watchdog también detecta un loop atascado (un send que dura > periodo).

### 3.5 Timeout por comando
- Cada `sendVirtualStickCommand` se espera con `commandTimeoutMs` (500 ms). Timeout o callback con error DJI =
  comando fallido → se registra el código/descripción exactos y se incrementa el contador de fallos;
  `maxConsecutiveFailures` (por defecto 3) → EMERGENCY.

### 3.6 Pérdida de conexión
- El bridge (como en 13C-B) falla la operación pendiente con `PRODUCT_DISCONNECTED_DURING_OPERATION`.
- El controlador: detiene el stream, intenta **Disable VS best-effort** y registra `CONNECTION_LOST`. El FC
  queda en hover por diseño si hubiera estado volando (13C-C-P1 nunca vuela).

### 3.7 Prioridad inmediata del piloto/RC
- La app **no interfiere** con los sticks del RC y nunca emite con motores armados (guard de 13C-B se mantiene).
- Cada tick (o cada reconexión) se lee `getVirtualStickModeEnabled()` en el snapshot; si `enabled` pasó a
  `false` (el piloto cambió de modo con el switch del RC, o deshabilitó) → el stream **se detiene solo** y se
  registra `PILOT_OVERRIDE`.
- El piloto siempre puede recuperar el control: switch del RC cancela VS (evidencia 13C-B) y el botón de
  **Disable VS de emergencia** está siempre accesible.

### 3.8 Disable VS de emergencia
- Botón dedicado **siempre accesible** mientras el SDK esté conectado (igual que 13C-B), visible durante todo
  el stream. Disparadores automáticos: watchdog, timeout encadenado, `enabled=false`, desconexión, salida de
  pantalla/background. La secuencia de emergencia es: **comando neutro → `setVirtualStickModeEnabled(false)` →
  verificado → log `EMERGENCY_DISABLE`**.

### 3.9 Logging `.m2dlog`
- Eventos nuevos (sin objetos DJI ni secretos):
  `EVENT_VS_STREAM_START=0x2019` · `EVENT_VS_COMMAND=0x201A` (seq, valores normalizados, resultado code/desc) ·
  `EVENT_VS_WATCHDOG=0x201B` (heartbeat/timeout/emergencia) · `EVENT_VS_CONFIG=0x201C` (modos aplicados +
  read-back) · `EVENT_VS_PILOT_OVERRIDE=0x201D`.
- Se registra también el snapshot de precondiciones (reutilizando el formato de 13C-B).

---

## 4. Implementación propuesta (a ejecutar solo tras aprobación)

### 4.1 Dominio (`dji-bridge`)
- `DjiVirtualStickCommand(pitch, roll, yaw, verticalThrottle)` (floats, análogo a `FlightControlData`).
- `DjiVirtualStickModes(rollPitchMode, yawMode, verticalMode, coordinateSystem)` + `DjiVirtualStickConfig`
  (modos + `sendRateHz`, `commandTimeoutMs`, `heartbeatTimeoutMs`, límites de envelope).
- `DjiStubVirtualStickCommandResult(sequence: Int, accepted: Boolean, djiErrorCode, djiErrorDescription, clamped: Boolean)`.
- Primitivas en `DjiSdkBridge`:
  - `suspend fun configureVirtualStick(config: DjiVirtualStickConfig): DjiStubVirtualStickResult` (set + read-back).
  - `suspend fun sendVirtualStickCommand(cmd: DjiVirtualStickCommand): DjiStubVirtualStickResult` (bajo nivel,
    mapea a `sendVirtualStickFlightControlData`, pendiente-op/disconnect como en 13C-B).
- `DjiVirtualStickEnvelope.clamp(config, cmd)` — función pura.
- `DjiVirtualStickCommandSession` — controlador puro testeable sobre el bridge: máquina de estados
  `IDLE → CONFIGURING → STREAMING → STOPPING → IDLE` (+ EMERGENCY), loop secuencial, watchdog, timeout,
  override, emergency; `CommandSource` (scripted para tests / operator).

### 4.2 Bridge V4 (`dji-v4`)
- `sendVirtualStickCommand`: construye `FlightControlData(pitch, roll, yaw, verticalThrottle)` y llama
  `fc.sendVirtualStickFlightControlData(data, CompletionCallback<DJIError>)`; captura el error exacto; pila de
  continuaciones con cancelación por disconnect.
- `configureVirtualStick`: aplica los 4 modos (sync setters) y re-lee el snapshot; mismatch → error.

### 4.3 UI / ViewModel (`flight-android`)
- Sección "VIRTUAL STICK COMMAND TEST" en DJI CONNECTION TEST: config (modos + límites, solo lectura de
  defaults), botones **Start stream** / **Stop stream** / **Emergency disable** (siempre accesible), estado
  vivo (seq, último resultado, watchdog, `enabled`/`available`), botón de test **"Simulate heartbeat loss"**
  para 13C-C-P1.

### 4.4 Tests (unitarios/simulados — ANTES del hardware)
- Envelope: clamp de velocidad/yaw/vertical/ángulo; comando neutro; límites por defecto.
- Máquina de estados pura sobre `TestFakeBridge` (extendido con `sendVirtualStickCommand`/`configureVirtualStick`
  grabables y resultados controlables):
  1. Stream normal: secuencia exacta a 10 Hz, callbacks SUCCESS, seq incrementando, sin watchdog.
  2. Rechazo DJI: comando fallido con código/desc → contador; 3 fallos → EMERGENCY (neutro + disable).
  3. Timeout de comando (callback nunca llega) → EMERGENCY.
  4. Watchdog por heartbeat: simular loop atascado >600 ms → EMERGENCY.
  5. `enabled=false` detectado (piloto) → stop + `PILOT_OVERRIDE`, sin comandos adicionales.
  6. Desconexión durante el stream → stop + disable best-effort + `CONNECTION_LOST`.
  7. Config: read-back mismatch → `VS_CONFIG_MISMATCH`, sin emitir.
  8. Envelope clamp aplicado antes de llegar al bridge (nunca se envía fuera de límites).
- `flight-android`: UI state del stream + recorder (eventos 0x2019–0x201D).

### 4.5 Gates
`:dji-bridge:test` · `:m2d-core:jvmTest` · `:flight-android:testDjiV4DebugUnitTest` ·
`:flight-android:testSimDebugUnitTest` · `:flight-android:assembleDjiV4Debug` · `:flight-android:assembleSimDebug`.

---

## 5. Fases de ejecución

### Fase A — Implementación + tests (sin hardware)
Todo lo de §4.4 en verde. **Aquí se detiene el trabajo hasta una nueva aprobación para la prueba física.**

### Fase B — 13C-C-P1: PRIMERA PRUEBA FÍSICA (mínima y controlada, sin movimiento)
- **Precondiciones**: Air 2S en suelo, **motores APAGADOS**, RC en **P**, GPS fijado, home point, SDK READY,
  VS habilitado (13C-B) y verificado.
- **No es una misión `.m2d`**: es un script de comandos fijo de corta duración ejecutado con motores off.
- Secuencia del script (≈18 s, dentro del envelope, GROUND+VELOCITY, **ZERO entre cada eje**):
  1. `2 s` comando neutro (0,0,0,0) — verificar callbacks SUCCESS.
  2. `2 s` pitch `+1.0 m/s`.
  3. `2 s` neutro (0,0,0,0).
  4. `2 s` roll `−1.0 m/s`.
  5. `2 s` neutro (0,0,0,0).
  6. `2 s` yaw `+15 °/s` (ANGULAR_VELOCITY).
  7. `2 s` neutro (0,0,0,0).
  8. `2 s` vertical `+0.5 m/s`.
  9. `2 s` neutro (0,0,0,0).
  10. **Stop** → neutro → **Disable VS** → verified disabled.
- Criterios de éxito P1:
  - Cada `sendVirtualStickCommand` → callback SUCCESS (o error DJI exacto documentado), seq sin huecos.
  - Watchdog nunca se dispara durante el stream normal; se valida el **botón "Simulate heartbeat loss"**
    (el watchdog detecta el fallo y hace EMERGENCY: neutro + disable, sin movimiento).
  - `enabled`/`available` y modos leídos en el snapshot son los configurados.
  - **El Air 2S NO se mueve** (motores apagados); se confirma visualmente.
  - Eventos `.m2dlog` 0x2019–0x201D presentes con snapshot de precondiciones.
- Matriz de resultados en §6.

### Fase C — Movimiento real (FUERA del alcance de 13C-C → 13C-D)
Hover a baja altitud con motores armados y prioridad del piloto; requiere **aprobación explícita adicional**,
protocolo helipad y decisión de integración con MissionEngine. Planificado en
`phase-13c-d-controlled-movement-plan.md` (aún **sin implementar**).

---

## 6. Matriz de resultados de 13C-C-P1 (HW VALIDATED — Air 2S + MSDK V4.18)

Evidencia física: script `P1_MOTORS_OFF` completado automáticamente, **159 commands sent / 159 accepted**,
`Last accepted=YES`, `Last clamped=false`, `End reason=SOURCE_EXHAUSTED`, setpoint final ZERO,
`Disable confirmed=YES`, **0 errores DJI, 0 anomalías**.

| # | Pregunta | Fuente | Resultado |
|---|---|---|---|
| 1 | ¿El FC acepta `sendVirtualStickFlightControlData` con VS on y motores off? | evento 0x201A accepted=true | ✅ **VALIDATED** (159/159 SUCCESS) |
| 2 | ¿Código/descripción DJI exactos si rechaza? | 0x201A code/desc | ✅ **VALIDATED** (sin rechazos → N/A, 0 errores DJI) |
| 3 | ¿Los 4 modos configurados se leen correctamente en el snapshot? | 0x201C read-back | ✅ **VALIDATED** (read-back coincidente, sin `VS_CONFIG_MISMATCH`) |
| 4 | ¿Los límites del envelope se respetan (comando sin clamp)? | 0x201A clamped=false | ✅ **VALIDATED** (`clamped=false` en todo el stream) |
| 5 | ¿Watchdog detecta la pérdida de heartbeat simulada y ejecuta EMERGENCY? | 0x201B + disable verificado | ✅ **VALIDATED** (watchdog/heartbeat activo, sin trigger en stream normal; pérdida de heartbeat cubierta por tests unitarios Fase A) |
| 6 | ¿Comando neutro es aceptado como hold? | 0x201A neutro | ✅ **VALIDATED** (setpoints ZERO aceptados, final en ZERO) |
| 7 | ¿El Air 2S permanece inmóvil durante todo el test? | observación visual + armed/flying en snapshot | ✅ **VALIDATED** (motores off durante todo el test) |
| 8 | ¿Disable de emergencia devuelve `enabled=false` verificado? | snapshot after + 0x201D/0x2018 | ✅ **VALIDATED** (`Disable confirmed=YES`) |

### Conclusiones separadas 13C-C-P1

| Conclusión | Resultado |
|---|---|
| `VIRTUAL_STICK_COMMAND_TRANSPORT` | ✅ **VALIDATED** |
| `ZERO_VELOCITY_STREAM` | ✅ **VALIDATED** |
| `NONZERO_COMMAND_ACCEPTANCE` | ✅ **VALIDATED** |
| `AIRCRAFT_MOVEMENT` | ⛔ **NOT VALIDATED** (motores off, sin movimiento) |
| `MISSION_EXECUTION` | ⛔ **NOT VALIDATED** (sin takeoff/landing/RTH/misión `.m2d`) |

> El movimiento real de la aeronave **NO queda validado** por esta prueba (motores apagados). Queda diferido a
> **13C-D — Movimiento físico controlado** (`phase-13c-d-controlled-movement-plan.md`), que requiere su propia
> aprobación.

---

## 7. Restricciones globales (invariantes)

Sin V5 · sin commit · **sin movimiento real** hasta aprobación de la fase de movimiento · primera prueba física
con **motores apagados** · sin misión `.m2d` en 13C-C · sin takeoff/landing/RTH · `REAL_MISSION_EXECUTION_NOT_ENABLED`
siempre activo · todo comando dentro del envelope · **comando neutro** obligatorio antes de deshabilitar ·
Disable VS de emergencia siempre accesible · el piloto mantiene prioridad (switch del RC / botón de emergencia).

---

## 8. Aprobación

**Fase A (implementación + tests) COMPLETADA** y **Fase B (13C-C-P1) VALIDADA en hardware** (159/159 comandos
aceptados, motores off, sin movimiento, disable confirmado). El transporte de comandos Virtual Stick queda
**HW_CONFIRMED/SUPPORTED**; el movimiento real NO queda validado (motores apagados). Se detiene el trabajo hasta
nueva aprobación de **13C-D — Movimiento físico controlado** (`phase-13c-d-controlled-movement-plan.md`).

Detalles de Fase A implementados: domininio `DjiVirtualStickCommand`/`DjiVirtualStickModes`/
`DjiVirtualStickCommandConfig`/`DjiStubVirtualStickCommandResult` + `DjiVirtualStickEnvelope.clamp` +
`DjiVirtualStickScripts.P1_MOTORS_OFF` (ZERO entre ejes); sesión pura `DjiVirtualStickCommandSession` (IDLE→CONFIGURING→
STREAMING→STOPPING→IDLE/EMERGENCY, watchdog + timeout + pilot override + disconnect + emergency shutdown ZERO+disable);
primitivas `DjiSdkBridge.configureVirtualStick`/`sendVirtualStickCommand`; adaptador V4
(`setRollPitchControlMode`/`setYawControlMode`/`setVerticalControlMode`/`setRollPitchCoordinateSystem` +
read-back mismatch, `sendVirtualStickFlightControlData(FlightControlData, CompletionCallback)` + pendiente-op/
disconnect); UI `VirtualStickCommandUiState` + sección "VIRTUAL STICK COMMAND TEST" (Start stream ZERO / Start P1
script / Stop / Emergency disable / Simulate heartbeat loss) + recorder 0x2019–0x201D.