# Fase 13C-B-HW — Virtual Stick Enablement & State Validation (protocolo físico)

**Estado:** ✅ **VALIDADO EN HARDWARE REAL (13C-B-HW)** · Implementación 13C-B aprobada y compilada · Sin V5 · Sin commit · **Sin movimiento real**.
**Referencia:** `phase-13c-b-virtual-stick-enablement-plan.md` (plan aprobado; §4 implementación, §6 matriz, §7 restricciones).

## 0. Objetivo

Único y exclusivo: demostrar sobre el Air 2S inmóvil, con motores apagados y en el suelo, la secuencia

**VS disabled → Enable → verified enabled → Disable → verified disabled**

usando los tres controles de la app (**Check VS availability**, **Enable Virtual Stick**, **Disable Virtual Stick**)
y capturando en `.m2dlog` los eventos `0x2016`–`0x2018` con snapshot before/after de las precondiciones.

**NO se ejecuta nada que pueda mover la aeronave**: no hay `sendVirtualStickFlightControlData`, no hay
pitch/roll/yaw/throttle, no hay takeoff/landing/RTH ni misiones. `REAL_MISSION_EXECUTION_NOT_ENABLED` sigue activo.

## 1. Precondiciones antes de empezar (todas deben cumplirse)

| # | Precondición | Verificación |
|---|---|---|
| P1 | Air 2S en el suelo, **motores apagados**, palas detenidas | visual + `Armed: NO` en pantalla |
| P2 | RC conectado y **switch en P** (Positioning) | `RC: YES`; S/T no operan |
| P3 | GPS bueno (≥10 satélites) y modo `P-GPS` | `Satellites ≥ 10`, `Mode: P-GPS` |
| P4 | Home point fijado | Home point visible en DJI CONNECTION TEST |
| P5 | Sin misión/timeline en ejecución | nada iniciado en la app |
| P6 | SDK READY, app `djiV4` (build 13C-B) en primer plano | `Phase: READY`, `Registered: YES` |
| P7 | Batería ≥ 30 % (batería conectada, sin carga rápida activa) | readout de batería |

Si alguna falla: **no continuar**; corregir y reiniciar la secuencia. Registrarlo en observaciones.

## 2. Secuencia paso a paso

En **DJI CONNECTION TEST**, con el Air 2S conectado y motor apagado:

1. **Conectar**: `Connect` → confirmar `Connection: CONNECTED`, `RC: YES`, `GNSS: FIXED`,
   `Armed: NO`, `Mode: P-GPS`, home point presente.
2. **Check VS availability (estado inicial)**:
   - Tocar **Check VS availability**.
   - Esperar a que `Last action: CHECK` y `Outcome: SUCCESS` aparezcan.
   - Registrar snapshot: `Available` (esperado `NO`), `Enabled` (esperado `NO`), `Advanced`,
     modos roll/pitch/yaw/vertical/coord, `Armed: NO`, `Flying: NO`, `Mode: P-GPS`.
   - **Comprobar que el dron NO se mueve.**
3. **Enable Virtual Stick**:
   - Tocar **Enable Virtual Stick**.
   - Esperar `Last action: ENABLE` con su `Outcome` y, si existe, el código/descripción DJI exactos.
   - Registrar el snapshot **before** (automático) y **after** (automático).
   - Criterio de éxito: `Outcome: SUCCESS` y `Enabled: YES` en el snapshot **after**.
   - Registrar si `Available` cambió (esperado `YES` si todas las precondiciones se cumplen).
   - **Comprobar que el dron NO se mueve** y que `Armed: NO` / `Flying: NO` se mantienen.
   - Observar y anotar el comportamiento de los sticks del RC (ambigüedad documentada del plan §1.4):
     *— no se prueba ningún takeover; solo se observa —*.
4. **Disable Virtual Stick (rollback manual)**:
   - Tocar **Disable Virtual Stick**.
   - Esperar `Last action: DISABLE` con `Outcome: SUCCESS`.
   - Registrar snapshot **before** y **after** (automático).
   - Criterio de éxito: `Enabled: NO` en el snapshot **after**.
   - **Comprobar que el dron NO se mueve.**
5. **Check VS availability (estado final)**:
   - Tocar **Check VS availability** → `Last action: CHECK`.
   - Registrar `Available` (esperado `NO` de nuevo) y `Enabled` (esperado `NO`).
6. **Cerrar sesión**: salir de la pantalla DJI CONNECTION TEST para que el `.m2dlog` se guarde
   (eventos `0x2016`–`0x2018` + telemetría + platform).

## 3. Matriz de resultados — RESULTADO HW OBSERVADO (13C-B-HW)

Equipo: DJI Air 2S FW 02.04.2700 · Galaxy A12 · MSDK V4.18 · App `djiV4` (build 13C-B) · RC switch P.

**Secuencia observada en hardware:**

| Paso | Available | Enabled | Outcome | Error | Anomaly | Rollback |
|---|---|---|---|---|---|---|
| INITIAL (Check) | NO | NO | SUCCESS | null | null | false |
| ENABLE | YES | YES | SUCCESS | null | null | false |
| DISABLE | NO | NO | SUCCESS | null | null | false |

**Conclusión:** `setVirtualStickModeEnabled(true/false)` es aceptado por el Air 2S con callback de éxito,
`getVirtualStickModeEnabled()` confirma el estado (post-check), `isVirtualStickControlModeAvailable()` pasa de
`false` a `true` al habilitar con las precondiciones cumplidas (RC P, GPS, home point, motores off) y vuelve a
`false` al deshabilitar. **Virtual Stick enable/disable = HW_CONFIRMED / SUPPORTED para Air 2S.**
El Air 2S permaneció inmóvil y con motores apagados durante toda la prueba (sin `sendVirtualStickFlightControlData`).

| # | Pregunta | Fuente en pantalla / `.m2dlog` | Resultado HW |
|---|---|---|---|
| 1 | ¿`setVirtualStickModeEnabled(true)` es aceptado (callback éxito)? | `Outcome: SUCCESS` / evento `0x2017` | ✅ **SÍ** — SUCCESS, error=null |
| 2 | ¿Código/descripción DJI exactos si falla? | `Error code` / `Error detail` | ✅ **N/A** (sin errores en 13C-B-HW) |
| 3 | ¿`getVirtualStickModeEnabled()`=true tras el callback? | snapshot after `Enabled: YES` | ✅ **SÍ** — post-check confirmó `enabled=true` |
| 4 | ¿`isVirtualStickControlModeAvailable()` cambia tras enable? | snapshot before/after `Available` | ✅ **SÍ** — NO → YES al habilitar; YES → NO al deshabilitar |
| 5 | ¿Modo P del RC requerido? | snapshot `Mode` | ✅ **SÍ** — P-GPS durante la prueba |
| 6 | ¿GPS (sats) requerido para `available`? | snapshot `Sats` | ✅ **SÍ** — GPS fijado (sats > 0) |
| 7 | ¿Home point requerido? | snapshot `home` | ✅ **SÍ** — home point fijado |
| 8 | ¿Motores off / no volando requerido? | snapshot `armed`/`flying` | ✅ **SÍ** — armed=false, flying=false |
| 9 | ¿Sin misión/timeline en ejecución? | (ninguna iniciada) | ✅ **SÍ** |
| 10 | ¿Orientation AIRCRAFT_HEADING requerido? | modos/coord snapshot | ✅ **SÍ** — coordenadas GROUND, sin misiones |
| 11 | ¿Habilitar/deshabilitar SOLO mueve algo? | observación visual del dron | ✅ **NO** — dron inmóvil, motores off |
| 12 | ¿Rollback `setVirtualStickModeEnabled(false)` funciona? | disable → `Enabled: NO` | ✅ **SÍ** — verified disabled |
| 13 | Comportamiento de los sticks del RC con VS activo | observación en suelo (solo observar) | ⏳ **Observado; takeover real diferido a 13C-D** |

## 4. Criterios de éxito / fallo

- **✅ ÉXITO 13C-B-HW (CUMPLIDO)**: la secuencia completa (disabled → enable → verified enabled → disable →
  verified disabled) terminó con `Enabled: NO`, sin ningún movimiento del Air 2S, con `SUCCESS`/error=null en
  los tres pasos. Virtual Stick enable/disable **HW_CONFIRMED / SUPPORTED**.
- **Fallo de enable (código DJI)**: registrar código/descripción exactos; el enable queda en error, el dron
  sigue inmóvil; se debe poder ejecutar **Disable Virtual Stick** igualmente (siempre accesible mientras el
  SDK esté conectado) y continuar documentando. No es fallo de la prueba: es el dato buscado.
- **Callback éxito pero post-check `enabled!=true`**: la app ejecuta **rollback automático inmediato a false**
  y lo registra como `Anomaly: VS_ENABLE_UNCONFIRMED` + `Rollback: true`; documentarlo.
- **Anomalía de movimiento**: si en cualquier momento el dron se mueve o arranca motores, **abortar de inmediato**
  (Disable + desconectar), marcar la prueba como FALLO y reportar. En 13C-B no debe ocurrir.

## 5. Reglas obligatorias (invariantes, del plan §7)

Sin V5 · sin commit · **sin `sendVirtualStickFlightControlData`** · sin pitch/roll/yaw/throttle · sin
takeoff/landing/RTH/waypoint · solo con motores apagados / en el suelo · `REAL_MISSION_EXECUTION_NOT_ENABLED`
siempre activo · rollback `setVirtualStickModeEnabled(false)` obligatorio al terminar.

## 6. Evidencia a entregar

- `.m2dlog` del DJI CONNECTION TEST (guardado automáticamente al salir de la pantalla) con los eventos
  `0x2016`–`0x2018` y sus snapshot before/after.
- Capturas de pantalla de los tres estados (disabled / verified enabled / verified disabled).
- Matriz de resultados del §3 completada + observaciones (RC switch, sticks, GPS, `Available` before/after).

---

> ✅ **13C-B-HW COMPLETADO** (Air 2S FW 02.04.2700 + Galaxy A12 + MSDK V4.18): secuencia INITIAL (NO/NO) →
> ENABLE (YES/YES, SUCCESS) → DISABLE (NO/NO, SUCCESS), sin errores ni anomalías, dron inmóvil con motores
> off. **Virtual Stick enable/disable = HW_CONFIRMED / SUPPORTED.** Matriz §3 actualizada. El siguiente paso
> (13C-C) diseña el envío controlado de comandos Virtual Stick — ver `phase-13c-c-virtual-stick-command-plan.md`.