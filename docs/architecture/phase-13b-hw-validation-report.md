# Fase 13B-HW — Validación física Mavic Air 2S (informe)

**Fecha de validación:** 2026-08-20
**Dispositivo:** Galaxy A12 (SM-A127M, Android 13, SDK 33, arm64-v8a) · RC + Air 2S por USB/OTG
**APK:** flavor `djiV4Debug` · MSDK 4.18 · `REAL_MISSION_EXECUTION_NOT_ENABLED` activo
**Sin commit · Sin V5**

> Marca final:
> **DJI V4 / AIR 2S CONNECTION & TELEMETRY = ✅ HARDWARE VALIDATED**
> **MISSION EXECUTION = NOT VALIDATED** (siempre) · **VIRTUAL STICK = NOT VALIDATED** (siempre) · **FLIGHT CONTROL = NOT VALIDATED** (siempre)

> Esta prueba valida SOLO la capa de conexión/telemetría V4. «El SDK conecta» no significa «podemos ejecutar misiones». Los comandos reales responden `REAL_MISSION_EXECUTION_NOT_ENABLED` y no se ejecutó ningún movimiento de la aeronave.

## 1. Resultado de la prueba

| Check | Expected | Observed | PASS/FAIL |
|---|---|---|---|
| SDK initialization + registration | READY | `Registered: YES` · `Load state: READY` | ✅ PASS |
| RC connected | YES | RC detectado por USB (host conectado) | ✅ PASS |
| Aircraft connected | CONNECTED | CONNECTED tras `startConnectionToProduct()` | ✅ PASS |
| Air 2S detected | AIR_2S | Modelo Air 2S mapeado | ✅ PASS |
| sdk_generation | V4 | V4 | ✅ PASS |
| Firmware | disponible | disponible | ✅ PASS |
| Telemetry | continua | continua (muestras periódicas) | ✅ PASS |
| Latitude/longitude | válidos | **coordenadas reales** (prueba exterior) | ✅ PASS |
| Altitude / Speed / Heading | válidos | válidos | ✅ PASS |
| Satellite count / GNSS | válido | **GNSS FIXED, 10 satélites** (exterior) | ✅ PASS |
| Battery percentage | válido | válido | ✅ PASS |
| Home point | válido | **ver aclaración §3** | ⏭ re-verificar en exterior |
| Camera detected + state | detectada | detectada | ✅ PASS |
| Gimbal pitch/yaw/roll | detectado | detectado | ✅ PASS |
| RTK | N/A (Air 2S) | N/A | ✅ PASS |
| `.m2dlog` platform | V4/Air 2S/fw | pendiente de adjuntar evidencia | ⏳ |

## 2. Crashes resueltos durante la validación (hardware real)

| # | Síntoma | ROOT CAUSE | Fix | Estado |
|---|---|---|---|---|
| 1 | `NoClassDefFoundError DJISDKManager$SDKManagerCallback` al abrir DJI CONNECTION TEST | `Helper.install()` nunca llamado (sin `Application` propio) | `DjiApplication.kt` + `android:name` + packaging libs | ✅ resuelto |
| 2 | `NoClassDefFoundError org.apache.http.params.BasicHttpParams` en `registerApp` (hilo OkHttp) | Apache HTTP fuera del bootclasspath (Android 9+) | `useLibrary("org.apache.http.legacy")` + `uses-library` en manifest djiV4 | ✅ resuelto |
| 3 | `NullPointerException` en `DjiV4SdkBridge$sdkManagerCallback$1.onComponentChange` (hilo `dji_sdk_callback_thread`) al conectar RC + Air 2S | `onComponentChange` declaraba `oldComponent`/`newComponent` no-null; DJI los pasa `null` legítimamente en alta/baja de componentes | Parámetros nullable (`BaseComponent?`) | ✅ resuelto |

Tras el fix #3, CONNECT no crashea durante la component enumeration del Air 2S.

## 3. Aclaración — Home point (no es fallo ni deuda de 13B-HW)

El valor **Home point observado en interior no se registra como fallo ni deuda de 13B-HW**:

- La prueba se inició **indoor**, sin coordenadas GNSS disponibles.
- Posteriormente el Air 2S fue trasladado al **exterior**; después de ello la aplicación mostró **GNSS FIXED, 10 satélites y coordenadas reales** (lat/lon/altitud coherentes), confirmando telemetría válida.
- **El Home point se volverá a verificar en una prueba posterior** iniciando RC + Air 2S + Map2DroneFlight **directamente en exterior**, con GNSS disponible desde el comienzo.

## 4. Mantener (NO validado)

- **MISSION EXECUTION = NOT VALIDATED**
- **VIRTUAL STICK = NOT VALIDATED**
- **FLIGHT CONTROL = NOT VALIDATED**

No se ejecutó: takeoff · land · RTH real · Virtual Stick · waypoint mission · ejecución de misión `.m2d` · comandos de cámara · comandos de gimbal · movimiento de aeronave.

## 5. No ejecutar en esta prueba

takeoff · land · RTH real · Virtual Stick · waypoint mission · ejecución de misión `.m2d` ·
comandos de cámara · comandos de gimbal · movimiento de aeronave.

## 6. Registro de la prueba

- Fecha/hora/lugar: 2026-08-20 (indoor → exterior).
- Modelo/firmware: Air 2S (firmware detectado por el SDK).
- Crash logs DJI: `files/DJI/com.map2drone.flight/LOG/CRASH/crash-2026-08-20-15-52-43.txt` (evidencia del crash #3 pre-fix).
- El `.m2dlog` diagnóstico no llegó a generarse en esta ronda; se generará en la siguiente prueba exterior.

## 7. Próximo paso

Planificación de **Fase 13C — Air 2S Flight Control Capability Validation** (auditoría de capacidades MSDK V4.18 y matriz SUPPORTED / UNSUPPORTED / UNKNOWN / REQUIRES HARDWARE TEST) en `phase-13c-flight-control-capability-audit.md`. Sin movimiento real todavía.