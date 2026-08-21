# Fase 13B — DJI SDK Wiring + Connection + Telemetry — Informe final

**Fecha:** 2026-08-20
**Referencia:** `docs/architecture/phase-13b-dji-sdk-wiring.md` (diseño y decisiones), `phase-13b-dji-hardware-validation.md` (protocolo físico, pendiente de ejecutar).
**Gates finales:**
- `:dji-v4:assembleDebug` **BUILD SUCCESSFUL**
- `:flight-android:assembleSimDebug` y `:flight-android:assembleDjiV4Debug` **BUILD SUCCESSFUL**
- `:flight-android:testSimDebugUnitTest` **46 passed** · `testDjiV4DebugUnitTest` **46 passed**
- `:dji-bridge:test` **82 passed** · `:m2d-core:jvmTest` **40 passed**
- Manifest mergeado `djiV4Debug`: `com.dji.sdk.version`=4.18 + `com.dji.sdk.API_KEY` (placeholder `${DJI_API_KEY}` resuelto).
- **Total 214 tests en móvil, 0 fallos.** Backend **sin cambios** (pytest/ruff intactos de fases previas).

**Sin commit.** Validación de hardware pendiente (requiere Air 2S + clave DJI).

## Entregado

### `mobile/dji-v4` (nuevo módulo)
Adaptador MSDK V4: `DjiV4SdkBridge` implementa `DjiSdkBridge` (flows: lifecycle, connection, product,
productInfo, telemetry, camera, gimbal, rtk, error) vía `DJISDKManager` + SDK 4.18, con `attachProduct`
para FlightController/Battery/Camera/Gimbal y mapeo de estado normalizado. Compila y empaqueta el SDK V4.

### `mobile/flight-android` — abstracción de plataforma
- `FlightPlatform` / `PlatformProvider` / `ConnectionTestUiState` + `ConnectionTestViewModel` + `DjiConnectionTestScreen`.
- `FlightSession` con `PlatformAdapters?` opcionales: `aircraft/camera/gimbal` resueltos del adaptador real o del simulador; `launchTick` bifurcado (loop sim vs `telemetry.collect`); `elapsedMs()` para reloj sim/real.
- `FlightViewModel` y `PreflightViewModel/Service` con `allowsMissionExecution`; check `mission-execution` bloquea START en `djiV4` (`REAL_MISSION_EXECUTION_NOT_ENABLED`).
- `MainActivity` + `AppNavigator` + `LibraryScreen` con acceso a **DJI CONNECTION TEST**.

### Flavors
- `src/sim/SimPlatformProvider.kt` → `SimPlatform` (adapters null, ejecución permitida, connection test "SIMULATOR").
- `src/djiV4/DjiV4PlatformProvider.kt` → `DjiV4Platform` (bridge + runtime + adapters read-only, `allowsMissionExecution=false`, metadata de plataforma).
- `src/djiV4/AndroidManifest.xml` con permisos DJI + `uses-library` (dentro de `<application>`) + meta-data `com.dji.sdk.API_KEY`.

### `mobile/m2d-core` — `.m2dlog` `TAG_PLATFORM` (0x09)
Registro aditivo (formato v1) con generación/modelo/firmware del dron, escrito al `start()` de la sesión con plataforma real; leído como `FlightRecord.Platform` y mostrado en `LogReviewService`. Round-trip cubierto por tests.

## Notas de riesgo
- **SDK V4 discontinuado por DJI** (Fase 13A): el Air 2S solo soporta V4. La migración V5 queda diferida y exigirá bump de toolchain (compileSdk 35).
- La telemetría DJI (V4) se emite con motores encendidos → el protocolo de hardware exige helipad/aspas retiradas y NO arrancar motores sin ello.
- API key ausente → `REGISTRATION_REQUIRED` controlado (sin crash).

## Próximos pasos
1. Validación física según `phase-13b-dji-hardware-validation.md`.
2. `dji-v5` + bump de toolchain (diferido).
3. Al aprobar: commit y avance a Fase 13C (comandos reales read/write, RTK, `allowsMissionExecution=true`).