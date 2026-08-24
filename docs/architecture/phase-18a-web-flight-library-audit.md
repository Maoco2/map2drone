# Fase 18A — Auditoría Web Mission Library ↔ Flight

Estado: AUDITORÍA COMPLETADA (sin código, sin commit)
Baselines: `e56550d` Planner 2.0 · `e9e8139` interoperabilidad `.m2d` certificada · `58d96c2` Flight baseline

Objetivo de la fase mayor (18):

```text
Web Projects/Missions ──API──▶ Flight Library            (flujo online)
.m2d compartido/offline ──Open with──▶ Local Library     (flujo offline)
```

Esta fase SOLO audita y propone. Nada de esto está implementado todavía.

---

## 1. Arquitectura actual

### 1.1 Backend (FastAPI + SQLAlchemy/SQLite)

| Área | Hecho | Evidencia |
|---|---|---|
| Login | `POST /api/v1/auth/login` con body JSON `{email,password}` (no OAuth2 form) | `backend/app/api/v1/endpoints.py:90-96`, `schemas.py:21-23` |
| Token | `TokenResponse{access_token, token_type:"bearer", user}`; **sin `expires_in`**, **sin refresh** (`REFRESH_TOKEN_EXPIRE_DAYS=7` existe pero es código muerto) | `schemas.py:40-43`, `config.py:17` |
| JWT | HS256, `sub=user.id`, exp **30 min**; validación vía `HTTPBearer` + `get_current_user_id` | `core/auth.py:25-41`, `config.py:14-16` |
| Passwords | SHA-256 + salt hex (`salt$hash`) — no bcrypt/argon2 (nota, fuera de alcance) | `core/auth.py:14-22` |
| Projects | CRUD completo con ownership (`user_id`) y auth en todas las rutas | `endpoints.py:110-157` |
| Missions | Crear/listar por proyecto (con auth); **GET/PUT/DELETE `/missions/{id}` SIN auth ni ownership** | `endpoints.py:163-232` |
| Lineage | Alta asigna `lineage_id=uuid4()`, `mission_version=1`, `parent_version=null` | `endpoints.py:186-188` |
| Listados | Devuelven **el JSON completo** (waypoints_json, parameters_json, grid_result_json…) — no existe schema metadata-only | `endpoints.py:119-121,196-201`, `schemas.py:91-112` |
| updated_at | Confiable: `onupdate=utcnow` + commit/refresh en cada PUT | `models/schemas.py:46`, `endpoints.py:217-221` |
| Export `.m2d` | Solo `POST /export/umm/m2d` desde payload crudo del body. **NO EXISTE descarga por mission_id**; ningún endpoint lee la tabla `missions` para exportar | `endpoints.py:648-692`; inventario `536-739` |
| Envelope | `build_m2d_envelope`: `{format:"M2D", format_version:"1.0", mission:{lineage_id,version,parent_version,producer,created_at,modified_at,modification_reason}, payload, sha256}`; filename `{lineage_id}_0001.m2d`; MIME `application/json` + `Content-Disposition: attachment` | `modules/export/m2d.py:74-91,172-177`, `endpoints.py:597-603` |
| Checksum | sha256 solo al exportar (payload canónico); **la fila de misión no guarda checksum** | `m2d.py:45-52,90` |
| ETag/If-None-Match | **NO EXISTE** | grep 0 resultados |
| Storage | SQLite `sqlite:///./map2drone.db`; tabla `missions` con columnas `lineage_id/index`, `mission_version`, `parent_version`, Texts GeoJSON/JSON | `core/database.py:6-17`, `models/schemas.py:27-46` |
| Static/CORS | API JSON pura, sin StaticFiles; CORS localhost:5173 configurable | `main.py:10-28`, `config.py:19` |

### 1.2 Frontend Web

- Token en `localStorage['token']`, header `Authorization: Bearer` en todos los fetch; 401 → limpia credenciales y redirige (`frontend/src/shared/utils/api.ts:6-14,20-21,29`).
- El `.m2d` se genera **desde el estado en memoria del navegador** (`ExportPanel.tsx:252` → `api.export.umm('m2d', …)`), nunca re-descargándolo de la BD.
- Planner 2.0 (17A–17E): Projects/Missions completos, drafts locales, guard protegido; URL canónica `/projects/:projectId/missions/:missionId`.

### 1.3 Flight Android

- **Librería local**: `FileSystemMissionLibraryRepository` — filesystem plano, un `.m2d` por entrada + índice JSON `mission-library.json`. Sin Room/DataStore/nube ("no cloud, no sync, no backend"). Raíz real: `File(filesDir,"library")` (`MainActivity.kt:23`). | `library/MissionLibraryRepository.kt:15-42`
- **Entrada de índice** `LibraryEntry`: `id`(UUID local nuevo por import), `fileName`, `name`, `lineageId`, `missionVersion`, `producer`, `missionType`, `waypointCount`, `integrity`(VALID/INVALID/UNSUPPORTED_VERSION/CHECKSUM_ERROR/READ_ERROR), `importedAtEpochMs`, `lastOpenedAtEpochMs`. **No guarda sha256 ni origen.** | `library/LibraryEntry.kt:11-23`
- **Import SAF único**: `ActivityResultContracts.OpenDocument()` con MIME `*/*`, lectura `ContentResolver` → `vm.import(raw, lastPathSegment)` → valida con `M2dReader.read` + `MissionDocument.fromEnvelope`. | `ui/Routes.kt:69-84`, `library/MissionLibraryViewModel.kt:46-59`
- **Dedup: NO EXISTE** — cada import crea UUID y hace append; reimportar el mismo archivo duplica entradas. | `MissionLibraryRepository.kt:55-73`
- **Manifest**: una sola activity `MainActivity exported=true` con filter MAIN/LAUNCHER. **Sin ACTION_VIEW, sin FileProvider, sin permissions en main.** Flavor djiV4 añade INTERNET/VIBRATE/BT/etc + DJI meta-data; flavor sim no tiene manifest propio. | `src/main/AndroidManifest.xml:9-17`, `src/djiV4/AndroidManifest.xml:5-38`
- **Flavors**: dimensión `platform` → `sim`, `djiV4`; `applicationId` único `com.map2drone.flight` (sin sufijos); compileSdk/targetSdk 34, **minSdk 26**; Kotlin 2.0.21, AGP 8.5.2. | `build.gradle.kts:19-37`
- **UI**: `MissionsScreen(state)` con filtros ALL/AREA/CORRIDOR/RECENT; lista directa del repo re-parseando el crudo en cada refresh. **No existe concepto de origen (LOCAL/WEB).** | `ui/missions/MissionsScreen.kt:39-51`, `library/MissionSummary.kt:32-56`
- **Red: NO EXISTE NADA** (0 hits retrofit/ktor/okhttp/HttpURLConnection en mobile/). | grep verificado
- **m2d-core KMP**: `M2dReader.read(raw)→Success(envelope)|Invalid(kind)`; envelope con `lineage_id`,`version`,`sha256` (Canonical JSON + SHA-256 pure-Kotlin); `M2dWriter.writeInitial/writeNewVersion`; naming canónico `{lineage_id}_{version:04d}.m2d`. Targets: **jvm + androidTarget condicional; NO hay iosMain**. | `format/M2dReader.kt:31-70`, `format/MissionVersion.kt:24-32`, `format/M2dConstants.kt:11-12`, `m2d-core/build.gradle.kts:26-38`
- Los logs de vuelo ya nombran `{lineageId}_{timestamp}.m2dlog` — el concepto lineage ya atraviesa la app. | `session/FlightSession.kt:277`

---

## 2. Gaps (hechos, priorizados)

| # | Gap | Impacto 18 | Severidad |
|---|---|---|---|
| G1 | **Sin descarga `.m2d` por misión guardada** (ningún endpoint lee `missions` para exportar) | Bloquea flujo Web→Flight | Alta |
| G2 | **Listados devuelven JSON completo** — costoso e innecesario para catálogo móvil; sin metadata ligera | Eficiencia/batería/datos | Alta |
| G3 | **GET/PUT/DELETE `/missions/{id}` sin auth/ownership** — cualquier token válido (o nada) accede; la descarga nueva heredaría el agujero | Seguridad | Alta |
| G4 | **JWT 30 min sin refresh** — sesión móvil insostenible salvo re-login continuo o guardar password | Auth móvil | Alta |
| G5 | **Sin ACTION_VIEW/open-with** — un `.m2d` recibido por WhatsApp/correo no puede abrirse en Flight | Flujo offline | Alta |
| G6 | **Import SAF sin filtro de tipo** (`*/*`) y **sin dedup** — duplicados garantizados | Calidad datos | Media |
| G7 | Índice sin `source` ni `sha256`; archivos locales nombrados por UUID, no `{lineage}_{version}` (convención de `M2dConstants`) | Sync/dedup futuros | Media |
| G8 | Sin capa de red en Flight (puerto ni implementación) | Todo lo online | Media (esperado) |
| G9 | m2d-core sin `iosMain` — KMP nominal, no iOS-ready | Futuro iOS | Baja ahora |
| G10 | `SECRET_KEY` con fallback débil y hash de password SHA-256 (no argon2/bcrypt) | Endurecimiento general | Nota informativa |

---

## 3. Endpoints necesarios (todos ADITIVOS; cero cambios de contrato `.m2d`)

### E1 — Descarga del `.m2d` de una misión guardada (G1)

Recomendación: **`GET /api/v1/missions/{mission_id}/export/m2d`**

- Por qué GET: idempotente, cacheable, sin body, semántica de recurso derivado. Se descarta `POST` (innecesario: no hay parámetros).
- Comportamiento: carga la fila → construye UMM canónico con el mismo pipeline interno que ya usa `POST /export/umm/m2d` (`parse_mission_blob`→`from_universal_mission`→`exporter.export` con `M2D_UMM_PAYLOAD_KEY`) → responde bytes con `Content-Disposition: attachment; filename="{lineage_id}_{mission_version:04d}.m2d"` (convención ya certificada en `m2d.py:172-177` y `M2dConstants.kt:11-12`).
- Reutiliza el envelope certificado tal cual → los fixtures 16a siguen válidos byte-a-byte.
- Auth: `Depends(get_current_user_id)` + ownership vía join `missions.project_id → projects.user_id` (corrige G3 para este recurso nuevo; extender el mismo guard a GET/PUT/DELETE `/missions/{id}` es corrección pequeña recomendada en 18B — Web ya envía Bearer en todas sus llamadas, por lo que es retrocompatible).

### E2 — Catálogo ligero por proyecto (G2)

Recomendación: **`GET /api/v1/projects/{project_id}/missions/catalog`**

- Nueva ruta aditiva (no tocamos `GET .../missions`, que la Web ya consume completo).
- Respuesta `MissionCatalogItem[]` **solo con columnas existentes** (sin parsear JSONs):
  `id, name, mission_type, lineage_id, mission_version, parent_version, updated_at, has_plan (bool: waypoints_json no vacío)`.
- Sin sha256 en catálogo: el checksum vive dentro del envelope al descargar; para detectar novedades basta `(mission_version, updated_at)` (ambos confiables, §1.1).
- Opcional-no-bloqueante: `GET /catalog/projects` agregado si la UX lo pide; para el árbol Proyectos→Misiones bastan `GET /projects` (existente) + E2.

### E3 — Refresh de sesión (G4)

Recomendación: **`POST /api/v1/auth/refresh`** con refresh-token opaco (random 32B, guardado hasheado en BD con `user_id`+expiración — la constante `REFRESH_TOKEN_EXPIRE_DAYS=7` de `config.py:17` ya anticipaba esto), rotación en cada uso, devuelve nuevo `access_token`.

- Alternativa MVP si 18B debe recortarse: silent re-login (guardar credenciales en `EncryptedSharedPreferences`). Se documenta como plan B con su tradeoff (password en dispositivo).

Fuera de alcance 18: ETag, paginación, push/sync en background, endurecimiento bcrypt (G10 queda anotado).

---

## 4. Arquitectura mínima propuesta (Flight) — puertos, sin acoplar UI a HTTP

```text
┌──────────────────────────── MissionsScreen (Compose) ───────────────────────────┐
│   En este dispositivo                │            Map2Drone Web                 │
│   (LocalMissionLibrary directo)      │  (WebLibraryViewModel → puertos)         │
└──────────────▲───────────────────────┴───────────────▲──────────────────────────┘
               │                                        │
      LocalMissionLibrary                      RemoteMissionCatalog (port)
      (= MissionLibraryRepository              MissionDownloadService (port)
        evolucionado, índice v2)                       │
               │                              HttpRemoteMissionCatalog (Ktor)
               │                              HttpMissionDownloadService (Ktor)
               ▼                                        │
      archivos .m2d + índice JSON ◀── validación ── m2d-core (intacto)
```

Piezas nuevas (SOLO propuestas aquí):

1. **`MissionSource`** (enum): `LOCAL` (creada/volada en el dispositivo, futuro), `WEB` (descargada del backend), `IMPORTED_FILE` (SAF o ACTION_VIEW). Campo con default en índice v2 → migración tolerante (el `Json{ignoreUnknownKeys=true}` actual ya ignora claves nuevas al revés; los defaults cubren índices viejos).
2. **`RemoteMissionCatalog`** (port): `suspend fun projects(): Result<List<RemoteProject>>`; `suspend fun missionCatalog(projectId): Result<List<MissionCatalogItem>>`. Modelos planos espejo de E1/E2. Impl: `HttpRemoteMissionCatalog` (Ktor client, engine okhttp/Android). Ktor (y no Retrofit) por camino KMP/iOS futuro.
3. **`MissionDownloadService`** (port): `suspend fun download(item: MissionCatalogItem): Result<File>` — descarga atómica: `GET E1` → escribir a `<cacheDir>/downloads/{uuid}.part` → validar con `M2dReader` (checksum incluido) → rename atómico a `files/library/missions/{lineage_id}_{version}.m2d` → devolver ruta+entry candidata. Fallo ⇒ borrar `.part`. Cancelable por coroutine.
4. **`LocalMissionLibrary`**: evolución de `MissionLibraryRepository` (interfaz actual intacta + métodos nuevos): `findByLineageId(lineageId): List<LibraryEntry>`, `upsertDownloaded(raw, sourceName, remoteMeta): Result<LibraryEntry>` (dedup interno), `setSyncState(id, state)`. Sigue siendo filesystem+JSON (decisión 16A correcta para Galaxy A12; no introducimos Room).
5. **`MissionSyncState`** (enum por entrada WEB): `UP_TO_DATE | REMOTE_NEWER | LOCAL_NEWER | CONFLICT | ERROR`. Derivación pura: comparar `(entry.missionVersion, entry.remoteUpdatedAtEpochMs)` vs catálogo. `LOCAL_NEWER` ocurre si Flight creó versión nueva offline (hoy imposible de editar, pero `M2dWriter.writeNewVersion` ya existe y logs usan lineage).

Regla dura: **Compose solo conoce ViewModels y puertos**; Retrofit/Ktor/OkHttp quedan bajo `Http*Impl`. Esto mantiene testeable todo en JVM (fakes sin red) y deja abierta la extracción a módulo KMP multiplataforma cuando iOS entre (G9).

---

## 5. Modelo local (índice v2 — aditivo)

```kotlin
// LibraryEntry v2 (nuevos campos con defaults; v1 sigue leyéndose)
val source: MissionSource = MissionSource.IMPORTED_FILE,
val sha256: String? = null,            // del envelope validado al entrar
val remoteMissionId: String? = null,   // id en Web, solo source=WEB
val remoteUpdatedAtEpochMs: Long? = null,
val syncState: MissionSyncState? = null, // solo relevante para WEB
// fileName pasa a ser informativo; el archivo físico se guarda como
// "{lineage_id}_{version:04d}.m2d" (alineado a M2dConstants) con fallback UUID
// para entradas legacy existentes (no se renombran en disco).
```

Dedup (G6/G7): clave primaria lógica `lineageId` + `missionVersion` + `sha256`.
- Importar archivo idéntico ⇒ no duplica: actualiza `fileName`/`importedAt` y devuelve la entrada existente.
- Misma lineage, versión distinta ⇒ coexisten como historial (v0001, v0002…), la UI marca cuál es la máxima.

---

## 6. Auth / token strategy (Flight)

1. Login propio en Flight (email/password) → `POST /auth/login` → guardar `access_token` + `refresh_token` (E3) + `user` en **EncryptedSharedPreferences** (androidx.security-crypto; minSdk 26 OK).
2. Interceptor: adjunta `Authorization: Bearer`; ante 401 → `POST /auth/refresh` una vez → reintento; si falla → estado `SessionExpired` y pantalla de login (nunca loop infinito).
3. Logout (§10): borra keystore prefs + detiene refresh + política de biblioteca (abajo).
4. La Web no cambia (ya usa Bearer siempre). El endurecimiento G3 en 18B es retrocompatible porque toda llamada Web lleva token desde hoy (`api.ts:20-21`).
5. TLS: solo HTTPS en producción; en dev, cleartext a 10.0.2.2 quedaría limitado al flavor `sim` mediante `networkSecurityConfig` si hiciera falta (decisión pendiente de 18D, no del manifiesto compartido).

## 7. Sync strategy

- **Pull-only MVP** (Web→dispositivo). No hay push en 18 (Flight no edita misiones).
- Al abrir la pestaña *Map2Drone Web*: cargar catálogo remoto → diff contra biblioteca local (`remoteMissionId`/`lineageId`) → clasificar cada item con `MissionSyncState`.
- Actualización de misión: si `REMOTE_NEWER`, acción explícita **“Actualizar a vNNNN”** → `MissionDownloadService.download` → `upsertDownloaded` guarda la nueva versión junto a la anterior (historial por versión) y marca la vieja `supersededBy` en UI. **Nunca se sobreescribe un archivo local silenciosamente.**
- `CONFLICT` (versión local > versión remota, caso raro): mostrar ambas, ofrecer “Publicar a Web” como acción futura (fuera de 18) o “Conservar local”.
- Refresco manual (pull-to-refresh) + timestamp `última sincronización`; **sin polling ni WorkManager en 18** (batería en A12).

## 8. Offline strategy

- Biblioteca local 100% operable offline (archivos en disco; Preflight/START no cambian).
- Pestaña Web sin red: muestra el **catálogo cacheado** (snapshot JSON en `files/library/web-cache.json` con `fetchedAt`) + banner “Sin conexión · catálogo del dd/MM HH:mm”; acciones de descarga deshabilitadas con explicación; reintento manual al volver la red.
- Descargas: timeout corto (15 s connect / 30 s read), cancelables, y `.part` temporal garantiza que jamás queda un `.m2d` truncado en la biblioteca (§4.3).
- Vuelo con misión local seleccionada: idéntico a hoy; nada de 18 introduce red en el camino crítico de vuelo.

## 9. Intent / Open-with strategy (G5) — sin interferir flavors

En `src/main/AndroidManifest.xml` (compartido por `sim` y `djiV4`; no se crean manifests de flavor), segundo `intent-filter` en `MainActivity` (ya `exported=true`):

```xml
<intent-filter android:autoVerify="false">
    <action android:name="android.intent.action.VIEW" />
    <category android:name="android.intent.category.DEFAULT" />
    <category android:name="android.intent.category.BROWSABLE" />
    <!-- Proveedores típicos (Chrome descargas, WhatsApp, gestores) -->
    <data android:mimeType="application/octet-stream" />
    <data android:mimeType="application/json" />
    <!-- Gestores que exponen file:// o nombre: capturar por extensión -->
    <data android:mimeType="*/*"
          android:pathPattern=".*\\.m2d" />
</intent-filter>
```

Notas técnicas:
- `.m2d` no tiene MIME registrado universalmente; la combinación octet-stream + json + pathPattern cubre Files/WhatsApp/Drive/Chrome en Android 8–14. Limitación conocida: algunos proveedores ignoran `pathPattern` con puntos (por eso se mantienen los MIME amplios y el picker interno como fallback).
- Manejo: `MainActivity.onCreate/onNewIntent` → `intent.data` → `ContentResolver.openInputStream` (mismo camino que SAF) → pipeline de import con `source=IMPORTED_FILE`, `sourceName` desde `OpenableColumns.DISPLAY_NAME`. Si el archivo ya existe (dedup §5) → abrir la entrada existente.
- El filter MAIN/LAUNCHER actual queda intacto; `djiV4` no cambia (su manifest solo añade permissions/application name). Riesgo de regresión en flavors: cero toques en Gradle/DJI.
- FileProvider: no requerido para *abrir*; se anota como futuro para *compartir* `.m2d` hacia fuera.
- Compat Galaxy A12 / Android 13 (One UI Core): ACTION_VIEW desde “Mis archivos” y desde apps de mensajería verificable en device lab 18D; minSdk 26 ≤ A12 API 31 ✓; targetSdk 34 no afecta VIEW con DEFAULT+BROWSABLE.

## 10. Logout

- Borra `access_token`/`refresh_token`/usuario cifrados, cancela corutinas de red y resetea ViewModels Web.
- Biblioteca: preguntar “¿También eliminar las misiones descargadas de la Web?” — recomendado **conservar por defecto** (son trabajo del usuario ya en disco); si elimina, borrar solo entradas `source=WEB` (archivos + índice) y limpiar `SelectedMissionStore` si apuntaba a una eliminada. Entradas `IMPORTED_FILE` jamás se tocan.
- Snapshot de catálogo web-cache.json se elimina siempre en logout.

---

## 11. UX propuesta (árbol Android)

```text
Misiones (bottom nav, existente)
├── [segmented] En este dispositivo | Map2Drone Web
│
├── En este dispositivo
│     ├── [ Acción principal: 📂 Abrir archivo .m2d ]   ← absorbe el SAF actual
│     ├── chips por tarjeta: Archivo · Web · Local
│     └── historial de versiones agrupado por lineageId (colapsable)
│
└── Map2Drone Web
      ├── sin sesión → pantalla Login (email/password) + estado seguro
      ├── con sesión →
      │     Proyecto A
      │       ├── Misión 1            [✓ En el dispositivo · actualizada]
      │       ├── Misión 2            [⬇ Descargar]
      │       └── Misión 3            [⟳ Nueva versión v0003 → Actualizar]
      │     Proyecto B …
      ├── pull-to-refresh · “Última sincronización 12:40”
      └── offline → banner ámbar + catálogo cacheado + descargas bloqueadas
```

Detalle/tarjeta y Preflight permanecen intactos: solo gana un campo visible de procedencia.

## 12. Compatibilidad y deuda anotada

- **Galaxy A12**: persistencia filesystem (ya elegida), índice JSON pequeño, sin WorkManager/polling, descargas con cancelación — presupuesto de memoria/RAM respetado. Verificación física en 18D.
- **iOS/KMP futuro**: elegir Ktor (multiplataforma) y mantener puertos sin tipos Android; extraer `RemoteMissionCatalog/DownloadService` a módulo KMP cuando `m2d-core` gane `iosMain` (G9 — no bloquea 18).
- G10 (bcrypt/SECRET_KEY) y ETag: backlog posterior a 18.

---

## 13. Plan incremental propuesto

### 18B — Backend: catálogo + descarga + sesión (todo aditivo, riesgo bajo)
1. `GET /projects/{project_id}/missions/catalog` (E2) con schema `MissionCatalogItem` solo-columnas.
2. `GET /missions/{mission_id}/export/m2d` (E1) reusando pipeline UMM/m2d exacto; filename `{lineage}_{version}.m2d`.
3. Auth+ownership: en los dos endpoints nuevos y, como corrección de seguridad pequeña, en `GET/PUT/DELETE /missions/{id}` (retrocompatible con Web).
4. `POST /auth/refresh` (E3) con refresh opaco rotatorio (activa `REFRESH_TOKEN_EXPIRE_DAYS`).
5. Pytest: unitarios de catálogo, descarga (bytes+headers+ownership 403/404), refresh (rotación/expiración), y suite completa verde incluyendo fixtures 16a sin cambios.

### 18C — Flight: biblioteca local v2 + Open-with (sin red)
1. `MissionSource`, índice v2 con defaults, migración tolerante de `mission-library.json` existentes (no renombrar archivos legacy).
2. Dedup por `lineageId+version+sha256`; naming físico `{lineage}_{version}.m2d` para entradas nuevas; `findByLineageId/upsert`.
3. Filtro SAF `.m2d`/octet-stream en el picker existente + acción renombrada “Abrir archivo .m2d”.
4. `ACTION_VIEW` intent-filter + manejo en `MainActivity` (§9) — main sourceSet, flavors intactos.
5. Tests JVM del repositorio (dedup, migración, integridad) + builds `sim` y `djiV4` + suite backend/vitest sin cambios.

### 18D — Flight: pestaña Map2Drone Web (red, sync, pulido)
1. Login + EncryptedSharedPreferences + interceptor refresh (usa E3) + SessionExpired.
2. `RemoteMissionCatalog`/`MissionDownloadService` (Ktor) + fakes en tests.
3. Pestaña Web según §11, estados `MissionSyncState`, descarga atómica, actualización de versiones, offline banner + caché de catálogo.
4. Logout con política §10; dedup cruzado WEB↔archivo.
5. Verificación en Galaxy A12 (open-with WhatsApp/Files, descarga, vuelo offline) + gates completos (mobile ambos flavors, pytest, vitest, build).

Cada fase termina commiteada por separado y deja gates verdes; 18B no requiere cambios en Web ni en mobile; 18C no requiere red; 18D activa el flujo online completo.

---

## 14. Conclusión

El flujo **Web→Flight** es viable con **dos endpoints aditivos** sobre el backend actual y **cero cambios** al contrato `.m2d` certificado (`e9e8139`): el envelope que Flight ya sabe validar (`M2dReader`) es exactamente el que el pipeline de export produce. El flujo **offline/Open-with** requiere solo manifest + dedup + modelo de origen en la librería filesystem existente. Los riesgos reales están en sesión móvil (G4) y seguridad de rutas (G3), ambos cerrados en 18B con cambios pequeños y retrocompatibles.
