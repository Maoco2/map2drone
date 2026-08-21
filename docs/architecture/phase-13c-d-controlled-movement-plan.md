# Fase 13C-D — Movimiento físico controlado (plan para aprobación)

**Estado:** **D-0 ✅ COMPLETADO** (validación simulada del stack de movimiento y seguridad, tests en verde) ·
**D-1 / D-2 NO habilitados** (sin botón/acción de movimiento físico) · Sin V5 · Sin commit ·
`REAL_MISSION_EXECUTION_NOT_ENABLED` activo · `TAKEOFF / LANDING / RTH = NOT VALIDATED`.
**Referencia:** `phase-13c-c-virtual-stick-command-plan.md` (13C-C-P1 HW VALIDADO: command transport 159/159) ·
`phase-13c-flight-control-capability-audit.md` (§3.2, §6).

Objetivo de 13C-D: validar **por primera vez** que el Air 2S **se mueve** bajo comandos Virtual Stick con
motores armados, en un hover a baja altitud y con desplazamientos mínimos, manteniendo prioridad absoluta del
piloto y capacidad de aborto inmediato. Es el paso intermedio entre "el FC acepta comandos" (13C-C-P1) y
cualquier navegación/misión real (13C-E). **No valida ni ejecuta** takeoff/landing/RTH automáticos ni misión
`.m2d`.

---

## 1. Principio rector (seguridad por etapas)

1. **Primero tests unitarios/simulados, después hardware.** Todo guard nuevo se implementa y testea en JVM
   antes de la prueba física.
2. **El piloto despega y aterriza con el RC**, nunca la app: `startTakeoff`/`startLanding` siguen prohibidos y
   sin validar en esta fase.
3. **Desplazamiento mínimo**: hover estable primero; después impulsos pequeños de un solo eje a la vez,
   volviendo a ZERO (hold) entre cada eje.
4. **Envelope más estricto que 13C-C** (velocidades ≤0.5 m/s) + **geofence por telemetría** (altitud y radio
   máximos) como guard adicional, ambos aplicados antes de enviar y verificados en cada tick.
5. El sistema nunca deja de controlar la aeronave: **watchdog/heartbeat**, **timeout**, **pérdida de conexión**,
   **pilot override** y **abort** fuerzan **ZERO → STOP → DISABLE VS** de emergencia.
6. El piloto tiene **prioridad inmediata**: en cualquier momento recupera el control con el switch de modo del
   RC (saca el modo de P → cancela VS) o con el botón de **Emergency disable**.
7. `REAL_MISSION_EXECUTION_NOT_ENABLED` permanece activo: 13C-D no ejecuta misión, takeoff, landing ni RTH.

---

## 2. Alcance (qué valida y qué NO)

**Valida** (conclusiones al cierre):
- `AIRCRAFT_MOVEMENT` — la aeronave responde físicamente a pitch/roll/yaw mínimos y vuelve a hover estable con ZERO.
- `HOVER_HOLD` — ZERO mantiene posición (hold) con motores armados.
- `MOVEMENT_ENVELOPE` — el clamp + geofence contienen el movimiento dentro de los límites.
- `AIRBORNE_SAFETY_STACK` — pilot override, watchdog, timeout y emergency disable actúan correctamente en vuelo.

**NO valida** (sigue `NOT VALIDATED`):
- `MISSION_EXECUTION` — sin takeoff/landing/RTH automáticos, sin misión `.m2d`, sin navegación por waypoints.
- `TAKEOFF` / `LANDING` / `RTH` — siguen `REQUIRES_MOVEMENT_TEST` (a 13C-E).

---

## 3. Precondiciones (todas obligatorias, verificadas ANTES de armar)

**Entorno físico**
- Helipad / área exterior despejada (sin personas, sin obstáculos en radio ≥ 10 m), sin viento fuerte (≤ 3 m/s).
- Zona legal para vuelo y con autorización del operador.

**Aeronave / enlace**
- Air 2S en suelo estable, batería ≥ 60 %, hélices **instaladas y en buen estado** (a diferencia de 13C-C-P1).
- RC conectado y aeronave enlazada; **switch de modo en P**.
- GPS/telemetría estables: `GPS=FIXED`, satélites ≥ 10, home point set (re-verificado en exterior con
  `refreshHomePoint`).
- SDK: `Registered=YES`, `READY`, `CONNECTED`; `isVirtualStickControlModeAvailable()==true`.

**Configuración de modos (read-back obligatorio)**
- Roll/Pitch = `VELOCITY` · Yaw = `ANGULAR_VELOCITY` · Vertical = `VELOCITY` · Coordinate = `GROUND`.
- Si existe `VS_CONFIG_MISMATCH` → **abortar sin enviar comandos ni armar**.

**Secuencia de habilitación**
1. **Enable Virtual Stick** (13C-B) → verificar `enabled=YES` y `available=YES`.
2. **Start ZERO** (heartbeat) → verificar callbacks SUCCESS con `p=0 r=0 y=0 v=0` durante ~5 s (motores aún OFF).
3. **Stop stream** (deshabilita VS). El piloto **despega manualmente con el RC** hasta hover ~1.5–2.0 m.
4. **Re-Enable Virtual Stick** con la aeronave en hover estable (el piloto mantiene el RC en P y atento).

---

## 4. Límites mínimos (envelope + geofence 13C-D)

Config dedicada `DjiVirtualStickCommandConfig` (más estricta que 13C-C), propuesta — no implementada aún:

| Parámetro | 13C-C (actual) | 13C-D (propuesto) |
|---|---|---|
| `maxHorizontalSpeedMps` | 3.0 | **0.5** |
| `maxVerticalSpeedMps` | 1.0 | **0.3** |
| `maxYawRateDegPerSec` | 30.0 | **15.0** |
| `maxPitchRollAngleDeg` | 10.0 | 10.0 (no usado en VELOCITY) |
| `sendRateHz` | 10 | 10 |
| `commandTimeoutMs` | 500 | 500 |
| `heartbeatTimeoutMs` | 600 | 600 |
| `maxConsecutiveFailures` | 3 | 2 |

**Geofence por telemetría (guard nuevo, propuesto)**
- Altitud relativa al punto de takeoff: entre 1.0 m y **3.0 m** (fuera de rango → ZERO + STOP + DISABLE).
- Radio horizontal desde el home point: ≤ **3.0 m** (fuera → ZERO + STOP + DISABLE).
- Velocidad ground medida por telemetría: ≤ **1.0 m/s** (independiente del envelope).
- Se verifica en cada tick ANTES de enviar; si se viola, se aborta inmediatamente.

---

## 5. Seguridad en vuelo

### 5.1 Pilot override
- Cada tick se lee `getVirtualStickModeEnabled()`; si `enabled=false` (el piloto cambió el switch del RC o
  deshabilitó) → **stop inmediato** (`PILOT_OVERRIDE`), sin comandos adicionales.
- El piloto **siempre** puede recuperar el control: switch del RC fuera de P (cancela VS) o botón Emergency.

### 5.2 Watchdog / heartbeat
- Si desde el último comando **aceptado** transcurren `heartbeatTimeoutMs` (600 ms) sin éxito → **EMERGENCY**
  (ZERO + disable). Detecta loop atascado y pérdida de ritmo.

### 5.3 Timeout por comando
- Cada `sendVirtualStickCommand` con `commandTimeoutMs` (500 ms). Timeout o error DJI → contador de fallos;
  `maxConsecutiveFailures=2` → EMERGENCY.

### 5.4 Pérdida de conexión / RC link
- Bridge falla la op pendiente con `PRODUCT_DISCONNECTED_DURING_OPERATION`; controlador → STOP + disable
  best-effort (`CONNECTION_LOST`). El FC queda en hover por diseño; el piloto toma el control.

### 5.5 Emergency disable
- Secuencia: **ZERO → `setVirtualStickModeEnabled(false)` → verificado → log**. Botón siempre accesible.

### 5.6 Abort criteria (cualquiera → ZERO → STOP → DISABLE y el piloto aterriza)
1. `VS_CONFIG_MISMATCH` en el read-back (nunca se emite).
2. Rechazo DJI / timeout que alcanza `maxConsecutiveFailures`.
3. Watchdog por heartbeat (sin comando aceptado > 600 ms).
4. `enabled=false` (pilot override) o desconexión del producto/RC.
5. Geofence violado: altitud fuera de [1.0, 3.0] m, radio > 3.0 m, ground speed > 1.0 m/s.
6. Telemetría anómala: `GPS!=FIXED`, `areMotorsOn()==false` estando en aire, satélites < 8.
7. Observación visual: deriva > ~1 m del hover, vibración, proximidad a obstáculo/persona.
8. Operador/piloto pulsa Stop, Emergency, o mueve el switch del RC.
9. App en background / pantalla apagada / salida de la vista de test.

---

## 6. Protocolo de prueba (13C-D-P1, hover mínimo)

**Fase D-0 — Simulado (JVM, sin hardware, ANTES de volar)**
- Tests de la config 13C-D, del geofence por telemetría, y del script de movimiento (una unidad de cada vez,
  ZERO entre ejes, dentro del envelope). Gates en verde.

**Fase D-1 — Hover hold + movimiento mínimo (hardware)**
Precondiciones §3 cumplidas. Script `HOVER_MOVEMENT_MINIMAL` propuesto (~16 s, GROUND+VELOCITY, un eje a la vez):

| # | Duración | Setpoint | Eje | Objetivo |
|---|---|---|---|---|
| 1 | 3 s | ZERO | — | hover estable, verificar hold |
| 2 | 1 s | pitch `+0.5` | adelante | impulso mínimo adelante |
| 3 | 2 s | ZERO | — | recuperar hover |
| 4 | 1 s | pitch `−0.5` | atrás | impulso mínimo atrás |
| 5 | 2 s | ZERO | — | recuperar hover |
| 6 | 1 s | roll `+0.5` | derecha | impulso mínimo derecha |
| 7 | 2 s | ZERO | — | recuperar hover |
| 8 | 1 s | roll `−0.5` | izquierda | impulso mínimo izquierda |
| 9 | 2 s | ZERO | — | recuperar hover |
| 10 | 1 s | yaw `+15` | giro | giro mínimo |
| 11 | 2 s | ZERO | — | recuperar hover |
| 12 | 1 s | yaw `−15` | giro | giro mínimo |
| 13 | 2 s | ZERO | — | hover final |
| — | — | **STOP** → ZERO → **DISABLE VS** | — | verified disabled |

- El vertical (ascenso/descenso) se **difiere** a D-2; en D-1 el piloto mantiene altitud constante.
- Registro por etapa en `.m2dlog` (reutiliza 0x2019–0x201D + telemetría): config/read-back, cada comando
  (valores, accepted, clamp), watchdog, geofence, abort y snapshot de precondiciones.

**Fase D-2 — Vertical mínimo (OPCIONAL, aprobación adicional)**
- Un impulso vertical `+0.3` y otro `−0.3` (1 s cada uno, ZERO entre ellos) dentro del rango [1.0, 3.0] m.

---

## 7. Implementación propuesta (a ejecutar SOLO tras aprobación)

### 7.1 D-0 — COMPLETADO (validación simulada, sin hardware)

- `dji-bridge`: config reducida `DjiVirtualStickCommandConfig.MOVEMENT` (0.5 / 0.3 / 15 m·s·deg/s,
  `maxConsecutiveFailures=2`) + script `HOVER_MOVEMENT_MINIMAL` (un eje a la vez, ZERO entre ejes, sin vertical);
  guard puro `DjiVirtualStickMovementGuard` + `DjiVirtualStickMovementConfig` + `DjiStubMovementState` +
  `DjiVirtualStickMovementAbort` (TELEMETRY_GAP / GNSS_DEGRADED / NO_HOME_POINT / RADIUS_EXCEEDED /
  ALTITUDE_OUT_OF_BAND / GROUND_SPEED_EXCEEDED / RC_DISCONNECTED).
- `DjiVirtualStickCommandSession` (el MISMO controlador que usará D-1): nuevo modo MOVEMENT — permite
  armed/flying y evalúa el guard cada tick ANTES de enviar; cualquier Abort ⇒ stop explícito + ZERO + Disable VS.
- `flight-android`: SIN cambios de UI de movimiento (no se añadió ningún botón de movimiento físico).

### 7.2 D-1 (PENDIENTE de aprobación) — habilitación explícita de build/debug

Para que la prueba aérea **no pueda activarse accidentalmente** desde la build normal:

1. `buildConfigField` `ENABLE_FLIGHT_MOVEMENT` en `flight-android`, por defecto **`false`**; solo se compila a
   `true` con una propiedad de build explícita (`-PenableFlightMovement=true`) o una variante dedicada
   (`djiV4` + dimension `movement`).
2. La sección de movimiento (botón "Hover test") solo se **renderiza** cuando `BuildConfig.ENABLE_FLIGHT_MOVEMENT`
   es `true`; en cualquier otra build no existe (ni en UI ni en el flujo).
3. Doble confirmación en runtime antes de iniciar: diálogo de reconocimiento de riesgo + verificación
   `!armed`/`!flying`/`VS enabled`/`READY`/`GPS FIXED` justo antes de habilitar el script.
4. El script de movimiento se mantiene en el dominio (como `HOVER_MOVEMENT_MINIMAL`) y se expone en UI SOLO
   detrás del flag; no hay ruta de código que lo invoque sin el flag.

### 7.3 Checklist del piloto (previo a D-1, verificado en el momento)

- [ ] Área exterior despejada (radio ≥ 10 m), sin personas/obstáculos, viento ≤ 3 m/s, zona legal.
- [ ] Air 2S en suelo estable, batería ≥ 60 %, hélices instaladas y en buen estado.
- [ ] RC enlazado y **switch de modo en P**; piloto listo para recuperar control con el switch.
- [ ] `Registered=YES`, `READY`, `CONNECTED`; `isVirtualStickControlModeAvailable()==true`.
- [ ] GPS `FIXED`, satélites ≥ 10, home point set y re-verificado en exterior (`Refresh`).
- [ ] Build con `ENABLE_FLIGHT_MOVEMENT=true` instalada (no la build normal).
- [ ] VS Enable → `enabled=YES`; Start ZERO (motores off) ~5 s → Stop; despega manualmente con el RC a 1.5–2.0 m.
- [ ] Re-Enable VS en hover estable; confirmar que el piloto entiende: **switch RC fuera de P = recupero inmediato**.
- [ ] Confirmar accesible el botón **Emergency disable** durante todo el vuelo.

---

## 8. Criterios de éxito y conclusiones

- Cada `sendVirtualStickCommand` → callback SUCCESS (o error DJI exacto documentado), seq sin huecos.
- `AIRCRAFT_MOVEMENT`: la aeronave se desplaza de forma perceptible y contenida con pitch/roll/yaw mínimos, y
  recupera hover estable con ZERO.
- `HOVER_HOLD`: ZERO mantiene posición sin deriva significativa.
- `MOVEMENT_ENVELOPE`: ningún comando se envía fuera del envelope; geofence nunca se viola (clamped=false,
  sin `GEOFENCE_VIOLATION` en condiciones nominales).
- `AIRBORNE_SAFETY_STACK`: se valida físicamente (botón Simulate heartbeat loss / switch RC / botón Emergency)
  que watchdog + override + emergency disable actúan en vuelo; la aeronave queda en hover y el piloto retoma.
- Conclusiones separadas al cierre:
  - `AIRCRAFT_MOVEMENT = VALIDATED/FAILED`
  - `HOVER_HOLD = VALIDATED/FAILED`
  - `MOVEMENT_ENVELOPE = VALIDATED/FAILED`
  - `AIRBORNE_SAFETY_STACK = VALIDATED/FAILED`
  - `MISSION_EXECUTION = NOT VALIDATED`
  - `TAKEOFF/LANDING/RTH = NOT VALIDATED`

---

## 9. Restricciones globales (invariantes)

Sin V5 · sin commit · sin takeoff/landing/RTH automáticos · sin misión `.m2d` · sin navegación por waypoints ·
`REAL_MISSION_EXECUTION_NOT_ENABLED` siempre activo · despegue/aterrizaje SIEMPRE con el RC (piloto) ·
todo comando dentro del envelope + geofence · comando ZERO obligatorio antes de deshabilitar · emergency disable
siempre accesible · el piloto mantiene prioridad (switch RC / botón Emergency).

---

## 10. Aprobación

**Fase D-0 (validación simulada) COMPLETADA** — todos los gates en verde (`:dji-bridge:test` ·
`:m2d-core:jvmTest` · `:flight-android:testDjiV4DebugUnitTest` · `:flight-android:testSimDebugUnitTest` ·
`:flight-android:assembleDjiV4Debug` · `:flight-android:assembleSimDebug`). El stack de movimiento/seguridad
está implementado y testeado en JVM sobre `TestFakeBridge` (sin hardware DJI). **D-1 y D-2 NO están habilitados**
(no existe botón/acción de movimiento físico en la build). Se detiene el trabajo hasta la revisión del informe
D-0 y la decisión de autorizar la primera prueba aérea controlada.
