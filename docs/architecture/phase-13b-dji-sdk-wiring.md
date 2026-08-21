# Fase 13B — DJI SDK Wiring + Connection + Telemetry (Vía MSDK V4)

Estado: **completa (alcance read-only)** · Alcance: `mobile/dji-v4` (MSDK V4), `mobile/flight-android` (flavors `sim`/`djiV4`), `mobile/dji-bridge` (13B), `mobile/m2d-core` (tag `.m2dlog`) · Sin commit.

## Objetivo

Conectar la aplicación a un dron DJI real (Air 2S) por la **vía MSDK V4** con la toolchain actual
(AGP 8.5.2 / Kotlin 2.0.21 / compileSdk 34), respetando el contrato SDK-agnóstico de `m2d-core`:

1. **Módulo `dji-v4`** — adaptador MSDK V4 (`DJISDKManager` + SDK 4.18) que emite telemetría/estado normalizados a `dji-bridge`.
2. **Flavors `sim` / `djiV4`** — la plataforma de vuelo se selecciona en build-time vía `PlatformProviderImpl`; el source set principal **nunca referencia una clase DJI**.
3. **DJI CONNECTION TEST** — pantalla que muestra lifecycle/registro/producto/firmware/telemetría en vivo.
4. **Vuelo real bloqueado** — preflight reporta `REAL_MISSION_EXECUTION_NOT_ENABLED` en el flavor `djiV4`; los adapters son read-only (`NOT_IMPLEMENTED`); RTK null (Air 2S sin RTK).
5. **`.m2dlog`** — nuevo registro `TAG_PLATFORM` (0x09, aditivo) con generación/modelo/firmware del dron.

El dji-v5 (MSDK V5 + bump de toolchain a compileSdk 35) queda **diferido** a una fase posterior.

## Arquitectura

```
DjiV4SdkBridge (dji-v4, DJISDKManager 4.18)
   → DjiSdkRuntime (dji-bridge: lifecycle/connection/product/telemetry/camera/gimbal/rtk/error)
   → DjiAdapter / DjiCameraAdapter / DjiGimbalAdapter  (dji-bridge, read-only)
   → PlatformAdapters → FlightSession (flight-android, SDK-agnóstico)
   → FlightController / SafetyEngine / MissionEngine (m2d-core, intactos)
```

`FlightPlatform` (interfaz en source set principal) expone `adapters`, `allowsMissionExecution`,
`connectionTest: StateFlow<ConnectionTestUiState>` y `platformMetadata`; el factory por flavor
`PlatformProviderImpl.create(context)` decide si el build es simulador o MSDK V4.

```
MainActivity
   ├─ LibraryScreen ── "DJI CONNECTION TEST" ── DjiConnectionTestScreen (ConnectionTestViewModel)
   ├─ PreflightRoute  ── allowsMissionExecution = platform.allowsMissionExecution
   └─ FlightRoute     ── FlightViewModel(platformAdapters, platformMetadata)
```

## Decisiones y hallazgos de API (verificados con `javap` sobre `com.dji:dji-sdk-provided:4.18`)

- `Aircraft` es `dji.sdk.products.Aircraft` (NO `dji.sdk.aircraft.Aircraft`).
- Estado de cámara = `dji.common.camera.SystemState` (+ `SystemState$Callback.onUpdate`) — **NO existe `CameraSystemState`**.
- Attitude de gimbal = `dji.common.gimbal.Attitude` vía `GimbalState.getAttitudeInDegrees()` — NO `DJIGimbalAttitude`.
- Batería: `BatteryState.getChargeRemainingInPercent()` (int); `areMotorsOn()` es método, no propiedad Kotlin.
- `Model` enum V4: `DJI_AIR_2S`, `MAVIC_AIR_2`, `MATRICE_300_RTK`, `MATRICE_350_RTK` (sin MAVIC_3/MINI_3/MATRICE_30 → el bridge mapea lo conocido y lo demás a `UNKNOWN`).
- El classes.jar del AAR 4.18 es un stub (13 entradas); la API real vive en `provided.jar` (parcialmente ofuscada).

## Quirks de build (MSDK 4.18)

- El AAR usa `layout_constraint*`/`srcCompat` → el app debe declarar `androidx.constraintlayout:constraintlayout:2.1.4` y `androidx.appcompat:appcompat:1.7.0` como dependencias `djiV4` o AAPT falla.
- En Kotlin DSL el accessor de flavor `djiV4Implementation` no resuelve → usar forma string `"djiV4Implementation"(…)`.
- `<uses-library android:name="com.android.future.usb.accessory">` debe ir **dentro de `<application>`**.
- La API key (`com.dji.sdk.API_KEY`) se declara solo en el manifest del flavor `djiV4` con placeholder `${DJI_API_KEY}` (resuelto desde `local.properties` `DJI_API_KEY`, gitignored). Key ausente → `REGISTRATION_REQUIRED` visible en el connection test, sin crash.

## `.m2dlog` — `TAG_PLATFORM` (0x09)

Aditivo y retrocompatible (formato v1 sin cambio): el lector ya degradaba tags desconocidos a `Event("[unknown tag]")`; ahora los parsea como `FlightRecord.Platform(generation, model?, firmwareVersion?)`. Se escribe una vez al `start()` de la sesión cuando hay plataforma real (`PlatformMetadata` desde `FlightPlatform.platformMetadata`).

## Gates

- `:dji-v4:assembleDebug` — BUILD SUCCESSFUL
- `:flight-android:assembleSimDebug` y `:flight-android:assembleDjiV4Debug` — BUILD SUCCESSFUL
- `:flight-android:testSimDebugUnitTest` y `:flight-android:testDjiV4DebugUnitTest` — BUILD SUCCESSFUL
- `:dji-bridge:test` y `:m2d-core:jvmTest` — BUILD SUCCESSFUL (incluye round-trip del `TAG_PLATFORM`)
- Manifest mergeado djiV4 contiene `com.dji.sdk.version`=4.18 y `com.dji.sdk.API_KEY` (placeholder).

## Pendiente (hardware)

Validación física: APK `djiV4Debug` con la API key DJI en `local.properties`, Air 2S encendido vía USB
(algunos móviles requieren alimentar el dron desde la RC), comprobar Registro → Producto → Firmware →
Telemetría → Cámara/Gimbal en la pantalla DJI CONNECTION TEST, y `REAL_MISSION_EXECUTION_NOT_ENABLED` en
Preflight. La telemtría DJI solo emite con el motor encendido (freno de seguridad: no despegar sin helipad).

## Diferido a fase posterior

- `dji-v5` (MSDK V5) + bump AGP/Gradle/compileSdk 35.
- Comandos reales (cámara/gimbal), RTK (drones con módulo RTK), `allowsMissionExecution = true` para DJI.