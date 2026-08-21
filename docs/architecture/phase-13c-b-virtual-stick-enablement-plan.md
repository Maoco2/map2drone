# Fase 13C-B — Virtual Stick Enablement & State Validation (plan)

**Estado:** PLANIFICACIÓN · 13C-A-HW cerrado (Air 2S FW 02.04.2700) · Sin enviar comandos de movimiento · Sin V5 · Sin commit.
**Referencia:** `phase-13c-flight-control-capability-audit.md` (§3.2 matriz 13C-A-HW) · MSDK V4.18.

Objetivo de 13C-B (exclusivamente): caracterizar **bajo qué estados del Air 2S cambia
`isVirtualStickControlModeAvailable()`** y si **`setVirtualStickModeEnabled(true)` es aceptado**, registrando
el callback exacto (éxito/error + código DJI), el estado posterior (`getVirtualStickModeEnabled()`), y si la
disponibilidad cambia antes/después. Se implementa **sin `sendVirtualStickFlightControlData()`** y sin mover la
aeronave (solo con motores apagados / en el suelo).

## 1. Auditoría MSDK V4.18 — `setVirtualStickModeEnabled` / `isVirtualStickControlModeAvailable`

### 1.1 Firmas exactas (verificadas en la API reference y en el sample oficial)
- `boolean isVirtualStickControlModeAvailable()` — síncrona. Key `FlightControllerKey.IS_VIRTUAL_STICK_CONTROL_MODE_AVAILABLE`.
- `void setVirtualStickModeEnabled(boolean enabled, @Nullable CommonCallbacks.CompletionCallback callback)` — asíncrona. Key `VIRTUAL_STICK_CONTROL_MODE_ENABLED`.
- `void getVirtualStickModeEnabled(@NonNull CommonCallbacks.CompletionCallbackWith<Boolean> callback)` — asíncrona (ya usada en 13C-A).
- `boolean isVirtualStickAdvancedModeEnabled()` / `void setVirtualStickAdvancedModeEnabled(boolean)` — síncronas.
- `RollPitchControlMode getRollPitchControlMode()`, `YawControlMode getYawControlMode()`, `VerticalControlMode getVerticalControlMode()`, `FlightCoordinateSystem getRollPitchCoordinateSystem()` — síncronas (lectura).
- `void sendVirtualStickFlightControlData(@NonNull FlightControlData, @Nullable CompletionCallback)` — **NO se usa en 13C-B**.

### 1.2 Precondiciones documentadas de `isVirtualStickControlModeAvailable()` (docs oficiales)
Devuelve `true` solo si TODAS se cumplen:
1. **Virtual stick mode está habilitado** (de ahí que en 13C-A-HW diera `false`: aún no habilitado).
2. **No hay ninguna misión en ejecución** (waypoint, hotpoint, follow-me; también timeline no puede correr).
3. **`FlightOrientationMode` = `AIRCRAFT_HEADING`**.
4. **Terrain-follow deshabilitado** (si el modelo lo soporta).
5. **Tripod mode deshabilitado** (si el modelo lo soporta).

### 1.3 Precondiciones adicionales confirmadas por soporte DJI (ticket #41766) y evidencia en GitHub
- **RC switch en P** (Positioning). S/T no funcionan; F solo en drones antiguos (M600). En Air 2S: P.
- **Sin acciones de vuelo en curso** (takeoff, landing, go home) y aeronave **en el suelo o en hover**.
- **GPS o posicionamiento por visión disponible**: sin GPS ni visión el FC entra en ATTI y el VS no opera
  (issue #1170 — M300): se puede habilitar y `flightMode=Joystick`, pero **no responde** y
  `isVirtualStickControlModeAvailable()` puede seguir `false`.
- **Motores apagados / en el suelo**: se puede habilitar el VS con motores off (evidencia b4x, Air 2/Mini 2/Mavic 2).
- **Air 2 SÍ soporta Virtual Stick** (issue #1178, Mavic Air 2): DJI confirma soporte de la familia Air y un
  usuario habilitó el VS en Air 2 tras varios intentos (disponibilidad `false` inicial → true tras cumplir condiciones).
  → Air 2S (misma familia/firmware) se espera soportado; la comprobación es el objetivo de 13C-B.
- **`isVirtualStickAdvancedModeEnabled` se resetea a `false` al reconectar el FC** (CAUTION de docs).

### 1.4 Comportamiento de habilitar/deshabilitar SOLO (sin enviar datos)
- Habilitar VS **por sí solo NO envía comandos de movimiento**: el FC entra en modo virtual-stick y la aeronave
  mantiene su estado (en suelo/hover). El movimiento solo ocurre al llamar `sendVirtualStickFlightControlData`.
- Con VS habilitado y en vuelo, **si no se envían comandos a 5–25 Hz** la aeronave considera la conexión rota y
  **hace hover en sitio** hasta el siguiente comando. Por ello 13C-B **solo ejecuta con motores apagados**.
- La respuesta del callback de `setVirtualStickModeEnabled` es un `DJIError`: `null` = éxito; si no, `error.getErrorCode()`
  (int) y `error.getDescription()` (texto exacto para mostrar en UI y `.m2dlog`).
- **Ambigüedad documentada**: si el VS habilitado desactiva los sticks del RC es contradictorio entre fuentes
  (b4x: RC deja de controlar; sample/simulador: RC sigue funcionando). Se **observa** en 13C-B (con motores off,
  sin movimiento) y se documenta; la prueba real de takeover es de 13C-D.
- Cambiar el modo de vuelo con el interruptor del RC **cancela el modo VS** (b4x, Air 2): el estado debe
  re-verificarse tras cualquier cambio; 13C-B registra `flightMode` en cada transición.

## 2. Snapshot de precondiciones a capturar (estado del Air 2S en cada transición)

Reutiliza la telemetría existente + lecturas VS:

| Observación | Fuente (ya disponible / nueva) |
|---|---|
| RC conectado | `bridge.rcConnected` ✅ |
| GPS: `satelliteCount`, `gpsSignalLevel`, `GpsStatus` | telemetría `DjiStubTelemetry` ✅ |
| Home point fijado | `isHomeLocationSet` (telemetría) ✅ |
| Motores / en vuelo | `isArmed`, `isFlying` ✅ (isFlying = lectura nueva) |
| Modo de vuelo | `flightModeString` ✅ |
| VS enabled | `getVirtualStickModeEnabled()` (async) ✅ (13C-A) |
| VS available | `isVirtualStickControlModeAvailable()` (sync) ✅ (13C-A) |
| VS advanced mode | `isVirtualStickAdvancedModeEnabled()` (sync) — nueva |
| Modos de control (roll/pitch, yaw, vertical, coordenadas) | getters sync — nuevas |
| Error DJI exacto | callback `DJIError.code` + `description` — nueva |

## 3. Objetivos de 13C-B (alcance)

1. Determinar **bajo qué estados** del Air 2S cambia `isVirtualStickControlModeAvailable()` (P, GPS, home point,
   motores off, no volando, sin misiones, sin timeline, orientation AIRCRAFT_HEADING, terrain-follow/tripod off).
2. Verificar si **`setVirtualStickModeEnabled(true)` es aceptado** por el Air 2S y capturar el **callback exacto**
   (éxito/error + código DJI).
3. Confirmar tras el callback con **`getVirtualStickModeEnabled()`**.
4. Confirmar si la **disponibilidad cambia antes/después** de habilitarlo.
5. Determinar requisitos reales: GPS, home point, motors/armed, modo P-GPS, RC conectado, estado de vuelo, etc.
6. **Verificar que habilitar/deshabilitar VS por sí solo NO envía comandos de movimiento** (nunca se llama
   `sendVirtualStickFlightControlData` en 13C-B).
7. Implementar **`setVirtualStickModeEnabled(false)` como rollback inmediato** (siempre al terminar; y automático
   ante fallo de enable o al desconectar/salir de la pantalla).
8. **Registrar toda la transición en `.m2dlog`** (eventos nuevos, sin secretos ni objetos DJI).
9. **Mostrar estado y error DJI exacto** en DJI CONNECTION TEST.

## 4. Implementación propuesta (a ejecutar solo tras aprobación)

### 4.1 Dominio (`dji-bridge`)
- `DjiStubVirtualStickState` (available, enabled, advancedEnabled, rollPitch/yaw/vertical modes, coordinateSystem, flightMode, satelliteCount, isArmed, isFlying, homeSet, rcConnected) — snapshot read-only.
- `DjiStubVirtualStickResult` (djiErrorCode: Int?, djiErrorDescription: String?, state: DjiStubVirtualStickState?).
- En `DjiSdkBridge`: `suspend fun checkVirtualStick(): DjiStubVirtualStickResult` y `suspend fun setVirtualStickEnabled(enabled: Boolean): DjiStubVirtualStickResult`.
- Pure mapping `DjiMapping`/`DjiVirtualStickProbe` (testeable en JVM) que normaliza el estado/error → UI.

### 4.2 Bridge V4 (`dji-v4`)
- `checkVirtualStick()`: lee available/advanced/modes (sync) + enabled (async) + snapshot de telemetría; nunca envía comandos.
- `setVirtualStickEnabled(enabled)`: **guarda de seguridad** — si `enabled==true` y `isFlying` o `areMotorsOn()` → devuelve
  resultado con error propio `VS_ENABLE_BLOCKED_FLYING` y NO llama a la API (nada de movimiento). Si no, llama
  `setVirtualStickModeEnabled(enabled, callback)` capturando `DJIError` (code+description); tras callback re-lee el snapshot.

### 4.3 UI / ViewModel (`flight-android`)
- Botones separados en DJI CONNECTION TEST:
  - **Check VS availability** → `checkVirtualStick()`.
  - **Enable Virtual Stick** → snapshot previo → `setVirtualStickEnabled(true)` → snapshot posterior.
  - **Disable Virtual Stick** → `setVirtualStickEnabled(false)` (rollback manual).
- Bloqueo: Enable/Disable deshabilitados si motores on o volando (se muestra `VS_ENABLE_BLOCKED_FLYING`).
- Sección "VIRTUAL STICK" en `ConnectionTestUiState`: available/enabled/advanced/modes + último resultado
  (éxito/error + código + descripción + timestamp) + snapshot de precondiciones.
- **Rollback automático**: al salir de la pantalla o desconectar, si `enabled==true` se ejecuta
  `setVirtualStickModeEnabled(false)`.

### 4.4 `.m2dlog`
- Nuevos códigos de evento en `ConnectionTestRecorder`:
  `EVENT_VS_AVAILABILITY=0x2016`, `EVENT_VS_ENABLE=0x2017`, `EVENT_VS_DISABLE=0x2018`.
- Mensaje con el snapshot compacto (rc/gps/home/armed/flying/mode + enabled/available/advanced + modes +
  errorCode/errorDescription). Sin secretos ni objetos DJI serializados.

### 4.5 Tests
- `dji-bridge`: mapping puro (estado→UI, error DJI→texto, snapshot completo), guard de vuelo (enable bloqueado
  con motores on), rollback lógico.
- `flight-android`: UI state del VS (botones/estado/error), recorder (eventos 0x2016–0x2018).
- Fakes: `TestFakeBridge` gana `checkVirtualStick()`/`setVirtualStickEnabled()`.

### 4.6 Gates
` :dji-bridge:test`, `:m2d-core:jvmTest`, `:flight-android:testDjiV4DebugUnitTest`,
`:flight-android:testSimDebugUnitTest`, `:flight-android:assembleDjiV4Debug`, `:flight-android:assembleSimDebug`.

## 5. Riesgos y mitigaciones (documentados para aprobación)

| Riesgo | Mitigación |
|---|---|
| Habilitar VS en vuelo sin enviar comandos → hover | **Bloqueo de seguridad**: enable solo con motores off / no volando (`isFlying`/`areMotorsOn`). 13C-B es estrictamente en suelo. |
| Ambigüedad RC-sticks vs VS activo | Observar en suelo y documentar; prueba de takeover real diferida a 13C-D. |
| `isVirtualStickControlModeAvailable()` puede seguir `false` tras enable si GPS/visión insuficientes o modo no-P | Snapshot completo de precondiciones en cada transición para diagnosticar la causa raíz. |
| Cambiar modo de vuelo con el switch del RC cancela VS | Registrar `flightMode` en cada transición; re-verificar antes de concluir. |
| Fallo del enable (código DJI) | Capturar `DJIError.code`+`description` exactos; nunca proseguir; rollback automático. |
| `advancedMode` reset al reconectar | Leer siempre `isVirtualStickAdvancedModeEnabled()` (nunca asumir). |
| Error de lectura bloqueando el probe | try/catch como en 13C-A → fila ERROR con evidencia, sin crashear. |
| Ejecución accidental de movimiento | Prohibido `sendVirtualStickFlightControlData`, takeoff, landing, RTH, mission en 13C-B; `REAL_MISSION_EXECUTION_NOT_ENABLED` permanece activo. |

## 6. Entregable de 13C-B (matriz de resultados)

| # | Pregunta | Método | Resultado esperado a completar en HW |
|---|---|---|---|
| 1 | ¿`setVirtualStickModeEnabled(true)` es aceptado (callback éxito)? | Enable + callback | Pendiente HW |
| 2 | ¿Código/descripción DJI exactos si falla? | Captura de error | Pendiente HW |
| 3 | ¿`getVirtualStickModeEnabled()`=true tras callback? | re-read | Pendiente HW |
| 4 | ¿`isVirtualStickControlModeAvailable()` cambia tras enable? | before/after | Pendiente HW |
| 5 | ¿Modo P del RC requerido? | snapshot flightMode + switch | Pendiente HW |
| 6 | ¿GPS (sats) requerido para available? | snapshot sats | Pendiente HW |
| 7 | ¿Home point requerido? | snapshot homeSet | Pendiente HW |
| 8 | ¿Motores off / no volando requerido? | snapshot isArmed/isFlying | Pendiente HW |
| 9 | ¿Sin misión/timeline en ejecución? | state operators + timeline | Pendiente HW |
| 10 | ¿Orientation AIRCRAFT_HEADING requerido? | lectura orientación | Pendiente HW |
| 11 | ¿Terrain-follow / tripod off requerido? | flags si disponibles | Pendiente HW |
| 12 | ¿Habilitar/deshabilitar SOLO mueve algo? | confirmación sin `sendVirtualStickFlightControlData` | Pendiente HW |
| 13 | ¿Rollback `setVirtualStickModeEnabled(false)` funciona? | disable + re-read | Pendiente HW |
| 14 | ¿VS se cancela al cambiar modo con switch RC? | observación | Pendiente HW |

## 7. Restricciones globales (invariantes)

Sin V5 · sin commit · **sin `sendVirtualStickFlightControlData`** · sin pitch/roll/yaw/throttle · sin
takeoff/landing/RTH/waypoint en 13C-B · solo con motores apagados / en suelo · `REAL_MISSION_EXECUTION_NOT_ENABLED`
siempre activo · rollback `setVirtualStickModeEnabled(false)` obligatorio al terminar.

---

**Pendiente de aprobación del plan 13C-B antes de implementar.**