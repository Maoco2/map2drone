# Fase 13A — DJI Compatibility & Integration Foundation

**Fecha:** 2026-08-20
**Referencia:** Arquitectura base (commits `9da325e`, `ade6696`, `036cc05`).
**Gates finales:** `:dji-bridge:testDebugUnitTest` **26 passed** · `:flight-android:testDebugUnitTest` **46 passed** · `:m2d-core:jvmTest` **38 passed** · `:flight-android:assembleDebug` **OK** · backend `pytest -q` **339 passed** · `ruff check app tests` **limpio**. **Total 449 tests, 0 fallos.**

Fase 13A es una fase de **investigación + spike mínimo** (sin ejecución real de
vuelos). Responde a la pregunta de diseño:

> ¿Cómo soportará Map2Drone el Mavic Air 2S y futuros drones DJI modernos sin
> acoplar `MissionEngine`, `SafetyEngine`, `m2d-core` ni el dominio interno al SDK de DJI?

**Sin commit** (pendiente de aprobación), **sin avance a Fase 13B**.

---

## 1. Resultado del discovery de compatibilidad

### 1.1 DJI Mavic Air 2S → MSDK V4 (no V5)

- El Air 2S es **soportado solo por Mobile SDK V4**, desde la versión **4.16**
  (firmware `02.04.21.50`), última V4 = **4.18**. Fuente: release notes de MSDK
  V4.16/4.16.1/4.16.2 (developer.dji.com) y confirmación de DJI en el roadmap
  (issue `dji-sdk/Mobile-SDK-iOS#456`).
- **No está soportado por MSDK V5.** La lista oficial de productos V5 (5.18.0,
  `dji-sdk/Mobile-SDK-Android-V5`) solo incluye: Mavic 3 Enterprise Series,
  Mavic 3TA, M30 series, M300 RTK, M350 RTK, Matrice 4 series, Matrice 400,
  H30 series, Mini 3, Mini 3 Pro, Mini 4 Pro.
- La documentación oficial del Mobile SDK lo afirma explícitamente: *"Some
  products are only supported by MSDK 4.X, but not supported by MSDK V5"*.
- **Estado de mantenimiento:** V4 está en **discontinuación** (DJI Zendesk 2026:
  *"v4 has already been discontinued and will no longer receive updates or
  maintenance"*). V5 es la línea activa (5.18.0, abril 2026).

### 1.2 Productos modernos relevantes → MSDK V5

Representante de la segunda fila de la matriz: **DJI Mavic 3 Enterprise (M3E)** —
en la lista oficial de soporte V5, transmisión O3+, RC Pro Enterprise, waypoint
missions (KMZ/WPML, waypoint 3.0) y virtual stick (incl. modo avanzado).

### 1.3 Diferencias arquitectónicas V4 vs V5 (relevantes para la integración)

| Aspecto | MSDK V4 (`dji.sdk.*`) | MSDK V5 (`dji.v5.*`) |
|---|---|---|
| Modelo de API | Objetos-componentes (`DJISDKManager` → `BaseProduct` → `Aircraft` → `FlightController`/`Gimbal`/`Camera`) + Keyed Interface (desde 4.0: `KeyManager`/`DJIKey`) | Key-value puro: `SDKManager` → `IKeyManager`/`DJIKey`/`KeyListener`/`KeyTools` |
| Registro de app | `DJISDKManager.registerApp()` + API key + `startConnectionToProduct()` | Cuenta de usuario + API keys; `Helper.install()` (anticheat) |
| Misiones | `DJIWaypointMission` 1.0 + MissionControl/Timeline | Waypoint 2.0/3.0: subida **KMZ/WPML** + `WPMZManager` (editor) + reanudación por breakpoint |
| Virtual stick | `FlightController.setVirtualStickModeEnabled` | `IVirtualStickManager` (+ `sendVirtualStickAdvancedParam`, 5.1+) |
| Control del Air 2S | Waypoint Mission 1.0 **NO** (API ref lo excluye); virtual stick **no confirmado oficialmente** | N/A (Air 2S fuera de V5) |
| Callbacks | Hilo `dji_callback_thread` (configurable) | Callbacks en main thread por diseño |
| Build | `com.dji:dji-sdk:4.18` + `dji-sdk-provided` (Maven Central) | `com.dji:dji-sdk-v5-aircraft` + `-aircraft-provided` (compileOnly) + `-networkImp` (runtimeOnly) (Maven Central) |
| Compatibilidad Android | minSdk 19+ | Android 15 desde 5.17.0; 16 KB page alignment en 5.18.0; **sin soporte compileSdk/targetSdk 36 todavía**; AGP 8.7.0 + Gradle 8.12 (oficial, 2026) |

### 1.4 ¿V4 y V5 pueden coexistir en el mismo APK?

**No.** V4 y V5 son arquitecturas incompatibles (componentes/services del
manifest en conflicto, registro de app separado con API keys distintas y
modelos de API diferentes). DJI no ofrece soporte de coexistencia; además, un
dron solo acepta una app MSDK conectada a la vez (conflictos documentados
incluso MSDK vs DJI Pilot 2). **Regla de la fase: no forzar la coexistencia.**

### 1.5 Estrategia elegida → product flavors + módulo `dji-bridge`

| Opción | Veredicto |
|---|---|
| SDK único | **No**: Air 2S exige V4 y los productos modernos exigen V5; un solo SDK deja fuera la mitad del objetivo. |
| **Product flavors** (recomendado) | **Sí**: `flight-android` con flavors `sim` (default), `djiV4`, `djiV5`; cada flavor inyecta su adaptador en la misma frontera. Un APK por SDK. |
| Módulos de app separados | Pesado; duplica shell/UI. No necesario si los flavors resuelven el wiring. |
| Builds separados (variants sin flavors) | Equivalente a flavors pero sin el modelo de variantes de Gradle; flavors son el mecanismo nativo. |

Estructura objetivo (Fase 13B+):

```text
flight-android (app, flavors sim|djiV4|djiV5)
    │  consume AircraftAdapter
    ▼
dji-bridge (ESTA FASE — biblioteca pura, sin SDK)
    │  DjiSdkBridge (seam) · DjiMapping · DjiAdapter
    ▲
dji-v4 / dji-v5 (Fase 13B — dependen del SDK real, implementan DjiSdkBridge)
```

`m2d-core` nunca depende de DJI. `SimulatorAdapter` permanece como
implementación funcional para tests y como flavor `sim`.

---

## 2. Matriz de productos / SDK

| Producto | SDK | Soporte verificado | Conexión | Telemetría | Control | Estrategia |
|---|---|---|---|---|---|---|
| **DJI Mavic Air 2S** | **MSDK V4** (4.16 → 4.18) | **Sí** (V4, desde 4.16; **NO** en V5). Fuente: release notes MSDK 4.16.x, lista V5 | O3 (12 km FCC); RC-N1 o Smart Controller; móvil → RC por USB tipo C. Fuente: dji.com/air-2s/specs, dji.com/rc/specs | Estado del flight controller (GPS, IMU, batería, velocidad, modo) vía SDK | Waypoint Mission 1.0 **NO** (API ref lo excluye explícitamente); Virtual stick **no confirmado oficialmente** → capacidades conservadoras (`supportsMissionExecution=false`, `supportsVirtualStick=false`) | **flavor `djiV4`** (solo V4) |
| **DJI Mavic 3E** (moderno relevante) | **MSDK V5** (5.18.0) | **Sí** (lista oficial V5) | O3+; RC Pro Enterprise | Key-based (`IKeyManager`): GPS, IMU, batería, velocidad, modo | Waypoint missions (KMZ/WPML, 3.0), Virtual stick (incl. avanzado) → `supportsMissionExecution=true`, `supportsVirtualStick=true` | **flavor `djiV5`** (solo V5) |

*Nota de rigor:* las capacidades de cada producto en el código son
**conservadoras** — solo lo confirmado por documentación oficial se marca como
soportado; todo lo demás queda deshabilitado (`AircraftCapabilities.NONE` para
productos desconocidos).

---

## 3. Fuentes oficiales utilizadas

1. DJI Mobile SDK V5 supported products (5.18.0) — `github.com/dji-sdk/Mobile-SDK-Android-V5`.
2. DJI Mobile SDK V4 releases/README (4.18) — `github.com/dji-sdk/Mobile-SDK-Android`.
3. Release notes MSDK V4.16 / 4.16.1 / 4.16.2 (soporte Air 2S, firmware) — `developer.dji.com/document/2c6f3a26-…`.
4. DJI Mobile SDK Introduction (V4 vs V5, "some products only supported by MSDK 4.X") — `developer.dji.com/doc/mobile-sdk-tutorial/en/basic-introduction/msdk-introduction.html`.
5. MSDK V5 API reference (IKeyManager, IVirtualStickManager, IWaypointMissionManager) — `developer.dji.com/api-reference-v5/android-api/…`.
6. MSDK V4 API reference — `DJIWaypointMission` (exclusión explícita de Air 2S) — `developer.dji.com/api-reference/android-api/…/DJIWaypointMission.html`.
7. DJI Air 2S specs (O3, RC-N1) — `dji.com/air-2s/specs` y `dji.com/rc/specs`.
8. Maven Central: `com.dji:dji-sdk:4.18` / `4.16.4` y AARs V5 — `central.sonatype.com`.
9. Soporte oficial DJI (Zendesk, 2026): V4 discontinuado; MSDK V5 AGP 8.7.0/Gradle 8.12; sin compileSdk 36; MSDK vs Pilot 2 no simultáneos — issues `dji-sdk/Mobile-SDK-Android-V5#694/#707/#713/#753`.

---

## 4. Auditoría de los contratos existentes

| Concepto requerido por la fase | ¿Existe en el dominio? | Ubicación | Veredicto |
|---|---|---|---|
| `AircraftConnectionState` | Sí (equivalente) | `AircraftState` (DISCONNECTED…FAULT) en `m2d-core/aircraft/AircraftAdapter.kt` | Suficiente |
| `AircraftTelemetry` | Sí (equivalente) | `TelemetrySnapshot` en `m2d-core/aircraft/AircraftAdapter.kt` | Suficiente |
| `AircraftCapabilities` | Sí | `AircraftCapabilities` en `m2d-core/aircraft/AircraftCapabilities.kt` | Suficiente |
| `AircraftCommandResult` | Sí (equivalente) | `Result<Unit>` + `CommandOutcome` (controller) | Suficiente |
| `AircraftError` | **No** (hueco) | — | **Introducido en `dji-bridge`** (`AircraftError`), sin tocar m2d-core |

**Conclusión:** los contratos son suficientes; el único hueco es un error
tipado. En lugar de modificar `m2d-core` (no tocar sin justificación y evitar
reabrir sus 38 tests), el error vive **en la frontera** (`dji-bridge`), se
transporta por los canales existentes (`Result<T>` / `AircraftEvent.Error`) y
no filtra tipos DJI al dominio. **No se modificó m2d-core, ni MissionEngine,
ni SafetyEngine, ni FlightController, ni SimulatorAdapter, ni el formato `.m2d`,
ni el backend.**

`FlightController`, `FlightSession`, `PreflightService` y `SimulatorAdapter`
consumen únicamente `AircraftAdapter` → ya están preparados para un
`DjiAdapter` sin cambios.

---

## 5. Arquitectura propuesta (frontera DJI)

```text
domain / m2d-core (existing contracts: AircraftAdapter, TelemetrySnapshot, …)
        ↑
        │  solo contratos internos — cero importaciones DJI
AircraftAdapter (DjiAdapter lo implementa)
        ↑
DjiSdkBridge  ← seam (dji-bridge) · stubs espejo de los valores públicos DJI
        ↑
┌───────┴────────────┐
│                    │
SimulatorAdapter    DJI boundary (dji-bridge)
                        │
                 ┌──────┴──────┐
               DJI V4       DJI V5
              (flavor)     (flavor)
```

No se crean dos dominios: **V4 y V5 normalizan al mismo contrato interno**
(`DjiMapping` → `TelemetrySnapshot`/`AircraftCapabilities`/`AircraftState`/`AircraftError`).

---

## 6. Cambios realizados (spike mínimo)

Alcance máximo ejecutado: **App → DjiAdapter → bridge → disponibilidad → estado
de conexión → producto detectado → capacidades normalizadas → telemetría básica.**

**NO implementado** (fuera de alcance): ejecución de `.m2d`, waypoint missions,
virtual stick, control de motores, takeoff/landing automáticos, cámara, gimbal,
RTH automático. `DjiAdapter.command()` responde `AircraftError.NOT_IMPLEMENTED`
y `supports() == false`.

Nuevo módulo **`mobile/dji-bridge`** (biblioteca Android pura, **sin ninguna
dependencia DJI**, minSdk 26, depende de `m2d-core`):

- `DjiSdkGeneration.kt` — V4/V5.
- `DjiProduct.kt` — identidad de producto normalizada + capacidades conservadoras.
- `AircraftError.kt` — error tipado de frontera (SDK_UNAVAILABLE, REGISTRATION_REQUIRED, PRODUCT_DISCONNECTED, UNSUPPORTED, TIMEOUT, NOT_IMPLEMENTED, Generic).
- `bridge/DjiSdkBridge.kt` — seam + stubs espejo (`DjiStubProductType`, `DjiStubConnectionState`, `DjiStubError`, `DjiStubGpsStatus`, `DjiStubTelemetry`) que imitan por nombre los valores públicos de DJI para testear sin SDK ni hardware.
- `DjiMapping.kt` — normalización pura (producto→interno, errores, conexión, GPS/RTK, telemetría, capacidades).
- `DjiAdapter.kt` — implementa `AircraftAdapter`: SDk ausente→`AircraftError.SDK_UNAVAILABLE`; sin aeronave→`AircraftCapabilities.NONE`; conectado→capacidades del producto + telemetría normalizada + eventos.

Wiring: `settings.gradle.kts` incluye `:dji-bridge`; `flight-android/build.gradle.kts`
añade `implementation(project(":dji-bridge"))` (la frontera se compila dentro del
APK y queda lista para el wiring por flavor en 13B; la app NO la usa todavía).

---

## 7. Resultado del spike

Validado con **26 tests JVM deterministas** (sin hardware):

- **Mapeo de producto**: Air 2S→V4 con capacidades conservadoras (sin mission
  execution, sin virtual stick asumido); M3E→V5 con mission+virtual stick;
  desconocido→`NONE`.
- **Mapeo de errores**: `NONE`→null; REGISTRATION_REQUIRED / SDK_NOT_INITIALIZED→SDK_UNAVAILABLE / PRODUCT_DISCONNECTED / COMMAND_TIMEOUT→TIMEOUT / UNKNOWN→Generic.
- **Estados de conexión** y **capacidades**: SDk ausente → fallo tipado y `NONE`;
  sin aeronave → `NONE` + evento `ConnectionChanged(false)`; conectado →
  capacidades del producto + telemetría (`TelemetrySnapshot`) correcta.
- **Comportamiento SDK ausente / sin aeronave**: cubiertos (tests dedicados).
- **Control**: `supports()==false`, `command()`→`NOT_IMPLEMENTED`.

La frontera queda demostrada: el dominio ve solo `AircraftAdapter`; un
`DjiSdkBridge` V4 o V5 real (13B) se enchufa en el mismo seam sin tocar
`m2d-core` ni la UI.

---

## 8. Archivos creados / modificados

Creados:
- `mobile/dji-bridge/build.gradle.kts`
- `mobile/dji-bridge/src/main/kotlin/com/map2drone/dji/DjiSdkGeneration.kt`
- `mobile/dji-bridge/src/main/kotlin/com/map2drone/dji/DjiProduct.kt`
- `mobile/dji-bridge/src/main/kotlin/com/map2drone/dji/AircraftError.kt`
- `mobile/dji-bridge/src/main/kotlin/com/map2drone/dji/DjiMapping.kt`
- `mobile/dji-bridge/src/main/kotlin/com/map2drone/dji/DjiAdapter.kt`
- `mobile/dji-bridge/src/main/kotlin/com/map2drone/dji/bridge/DjiSdkBridge.kt`
- `mobile/dji-bridge/src/test/kotlin/com/map2drone/dji/DjiProductMappingTest.kt`
- `mobile/dji-bridge/src/test/kotlin/com/map2drone/dji/DjiErrorMappingTest.kt`
- `mobile/dji-bridge/src/test/kotlin/com/map2drone/dji/DjiConnectionMappingTest.kt`
- `mobile/dji-bridge/src/test/kotlin/com/map2drone/dji/DjiAdapterTest.kt`
- `docs/architecture/phase-13a-dji-compatibility.md` (este documento)

Modificados:
- `mobile/settings.gradle.kts` (incluye `:dji-bridge`)
- `mobile/flight-android/build.gradle.kts` (dependencia `:dji-bridge`)

**No modificados:** `m2d-core`, `MissionEngine`, `SafetyEngine`, `FlightController`,
`SimulatorAdapter`, formato `.m2d`, `M2dReader`/`M2dWriter`, backend.

---

## 9. Tests y gates ejecutados

| Gate | Resultado |
|---|---|
| `:dji-bridge:testDebugUnitTest` | **26 tests, 0 fallos, 4 suites** |
| `:flight-android:testDebugUnitTest` | **46 tests, 0 fallos, 9 suites** |
| `:m2d-core:jvmTest` | **38 tests, 0 fallos, 10 suites** |
| `:flight-android:assembleDebug` | **BUILD SUCCESSFUL** |
| backend `pytest -q` | **339 passed** (75 warnings pre-existentes) |
| backend `ruff check app tests` | **All checks passed** |

---

## 10. Riesgos y decisiones pendientes

1. **Air 2S y la ejecución de misiones es el mayor riesgo de producto.** DJI no
   soporta Waypoint Mission en Air 2S (oficial) y el virtual stick no está
   confirmado oficialmente. La ejecución real de `.m2d` en Air 2S (Fase 13C+)
   dependerá de validación con hardware/firmware; si el virtual stick funciona,
   se activa una sola bandera en `DjiProduct.AIR_2S.capabilities()` (el mapeo es
   data-driven).
2. **V4 está discontinuado.** El flavor `djiV4` queda "congelado" en 4.18. A largo
   plazo, migrar el objetivo de Air 2S a un producto V5 cambiaría la arquitectura
   a un único flavor V5.
3. **Compatibilidad de build para V5:** requiere AGP 8.7.0 / Gradle 8.12 (el
   proyecto usa 8.5.2 / 8.10.2), `compileSdk 35` como máximo (V5 sin soporte de
   API 36) y `extractNativeLibs="true"`. Decisión de infraestructura para 13B.
4. **Registro DJI:** el spike no incluye API keys ni registro de app; en 13B se
   necesitará registro en developer.dji.com (package + API keys) y network en
   dispositivo real. `DjiStubError.REGISTRATION_REQUIRED` ya modela ese estado.
5. **Stubs espejo vs tipos reales:** los `Dji*Stub` imitan los valores públicos
   de DJI; los adaptadores V4/V5 (13B) traducirán los tipos reales a estos stubs
   en el borde. Documentado en `DjiSdkBridge`.
6. **`dji-bridge` dentro del APK:** `flight-android` depende de la frontera pero
   aún no la usa; ProGuard la eliminaría en release si quedara sin uso. El wiring
   por flavor es la decisión pendiente de 13B.
7. **Sin ejecución real:** ninguna ruta de vuelo fue ejecutada con hardware DJI;
   la telemetría del spike proviene del stub, no del SDK.