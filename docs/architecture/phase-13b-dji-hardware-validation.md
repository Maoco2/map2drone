# Fase 13B — Protocolo de validación física (MSDK V4 / Air 2S)

Pendiente de ejecutar (requiere hardware DJI). Pasos y criterios de aceptación para el flavor `djiV4Debug`.

## Requisitos

- APK debug del flavor `djiV4` (`:flight-android:assembleDjiV4Debug`).
- `local.properties` con `DJI_API_KEY=<clave DJI del desarrollador>` (el placeholder resuelve al valor en build-time).
- Dispositivo Android (minSdk 26) con cable USB-OTG y, si el teléfono no alimenta el dron, la **RC encendida** que alimenta el Air 2S por USB.
- Dron DJI Air 2S, sin aspas montadas o en helipad, **batería cargada**, motores parados.

## Pasos

1. Instalar el APK `djiV4Debug` y abrir la app → **Library**.
2. Entrar en **DJI CONNECTION TEST**.
3. Conectar el Air 2S por USB (vía RC si el puerto no da corriente).
4. Observar la secuencia de lifecycle:
   - `REGISTERING → READY` (registro con la API key; con key ausente debe verse `REGISTRATION_REQUIRED` sin crash).
   - `CONNECTING → CONNECTED` y Producto detectado (modelo/firmware).
5. Encender el dron y verificar **Telemetría** (GPS, batería, actitud) y **Cámara/Gimbal** en vivo (el SDK V4 emite telemetría con motores encendidos; sin helipad NO arrancar motores).
6. Importar un `.m2d` del library y abrir **Preflight**: debe bloquear START con `REAL_MISSION_EXECUTION_NOT_ENABLED`.

## Criterios de aceptación

- Registro: con `DJI_API_KEY` válida → `READY`; sin key → `REGISTRATION_REQUIRED` (manejado, sin crash).
- Conexión: producto detectado con modelo/firmware correctos del Air 2S.
- Telemetría: el bridge emite `TelemetrySnapshot` con GPS/batería coherentes (motores encendidos).
- Preflight en `djiV4`: check `mission-execution` en FAIL y `canStart=false`.
- Sin vuelo real posible desde la UI (los comandos reales responden `NOT_IMPLEMENTED`).

## Registro

Anotar: modelo detectado, firmware, versión SDK, resultado de cada paso y capturas. Si el registro falla
por red, repetir en zona con cobertura; el registro DJI requiere conexión al servidor de DJI.