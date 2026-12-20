# ExtraLife — Arquitectura

ExtraLife archiva fotos (y vídeos) de un móvil Android en un PC con Windows.
Las fotos **solo** se guardan en el PC. Nada se almacena en servidores de terceros.

## 1. Visión general

```mermaid
flowchart LR
  subgraph Movil["📱 Pixel 8 Pro — app Android (Kotlin + Compose)"]
    MS[MediaStore] --> SCAN[ScanWorker<br/>WorkManager]
    SCAN --> ROOM[(Room<br/>índice local)]
    ROOM --> UPW[UploadWorker<br/>trozos + SHA-256]
    UI[UI Compose · 5 diseños<br/>galería, visor, editor,<br/>archivar, recuperar] --> ROOM
    ROOM --> MIR[GalleryMirror<br/>copias ligeras en<br/>Pictures/ExtraLife]
    UPW --> NET[Cliente HTTPS<br/>OkHttp + pinning]
  end
  subgraph Red["Conectividad (cifrada)"]
    USB[Cable USB<br/>adb reverse :8443]
    LAN[Wi-Fi de casa]
    TS[Tailscale<br/>WireGuard, NAT traversal]
    FUN[Tailscale Funnel<br/>opcional, HTTPS público]
  end
  subgraph PC["💻 Windows — ExtraLife Server (Spring Boot)"]
    API[API /api/v1<br/>HTTPS :8443] --> UPS[UploadService]
    UPS --> STORE[ArchiveStorage<br/>carpetas + manifiestos]
    UPS --> DB[(SQLite<br/>caché del índice)]
    ADMIN[Panel local en ventana propia<br/>http://127.0.0.1:8080<br/>biblioteca, cable USB, espacio] --> DB
    TRAY[Icono bandeja] --> ADMIN
    USBB[UsbBridgeService<br/>adb reverse] -.-> USB
    STORE --> DISK[(C:\ExtraLife\Archivo)]
    STORE --> BK[(Copia secundaria<br/>disco externo)]
  end
  NET --> USB --> API
  NET --> LAN --> API
  NET --> TS --> API
  NET --> FUN --> API
```

### Stack y justificación

| Capa | Elección | Por qué |
|---|---|---|
| PC backend | Java 21, Spring Boot 3, Gradle | Tu stack habitual; maduro, testeable, OpenAPI con springdoc |
| PC base de datos | SQLite + Flyway | Un único archivo, sin servicio que instalar, migraciones versionadas. **Solo es caché**: la fuente de verdad son los manifiestos |
| PC interfaz | Panel web local (HTML/CSS/JS sin framework, estilo Fluent/Windows 11) abierto como **ventana propia** (modo `--app` de Edge, o de Chrome) + `SystemTray` de AWT | Sin dependencias pesadas (JavaFX): parece una app nativa, sin pestañas, y la bandeja da presencia nativa |
| PC instalador | `jpackage` (incluye su propio Java) + **IExpress** (viene con Windows) → `ExtraLife-Setup-<versión>.exe` | Un solo `.exe`, gratis y sin WiX ni Inno Setup. Instala por usuario, crea accesos directos y se desinstala desde Configuración |
| Cable USB | `adb` (Android SDK Platform-Tools) con `adb reverse tcp:8443 tcp:8443` | Transferir sin Wi-Fi ni datos móviles, por el mismo TLS fijado |
| Android | Kotlin, Jetpack Compose, Material 3, Room, WorkManager, DataStore, OkHttp, Coil | Stack recomendado por Google, todo de código abierto |
| QR | ZXing (PC genera, Android escanea con zxing-android-embedded) | Sin Google Play Services, libre |
| Conectividad remota | **Tailscale** (+ Funnel opcional) | Ver §7 |

## 1 bis. Mapa del código

### App Android — `android/app/src/main/java/com/extralife/app`

| Paquete | Contenido |
|---|---|
| `data/db` | Room (`AppDatabase` v2): `media_item`, `activity_entry`, DAO y migraciones. Esquemas en `app/schemas/` |
| `data/secure` | `PairingStore`: vinculación con el PC (token cifrado con Android Keystore) |
| `data/settings` | `AppSettings` + DataStore: reglas, automatización, conexión (`ConnectionMode`: AUTO, USB, LAN, TAILSCALE, FUNNEL), datos móviles, apariencia, copia ligera |
| `domain` | `ArchiveRules`: qué se archiva (antigüedad, carpetas, favoritas, fechas, franja) |
| `media` | `MediaScanner` (MediaStore → índice), `MediaIo`, `GalleryMirror` (copias ligeras en la galería del sistema), `VideoTools` (Media3 Transformer: vídeo reducido y edición) |
| `net` | `ApiClient` (OkHttp con huella fijada, selección de ruta), DTO |
| `sync` | `ArchiveEngine` (subida por trozos), `Restorer` (descarga y vuelta a la galería), `Transfers` (trabajo iniciado por el usuario), `Workers` (WorkManager), `TransferRunner`, notificaciones |
| `edit` | Editor de fotos (`ImagePipeline`, `EditorScreen`) y de vídeo (`VideoEditorScreen`); `EditIo` carga el original y guarda la copia editada |
| `ui` | `AppRoot` (navegación), `MainViewModel`, `screens/` (galería, visor, archivar, recuperar, ajustes desplegables, apariencia), `components/` (efectos, barra), `theme/` (`LookSpec`: Nítido, Papel, Grafito, Terminal, Aurora) |
| raíz | `ExtraLifeApp` (grafo de dependencias, Coil con vídeo), `MainActivity`, `CrashLog` |

### Servidor de PC — `pc/src/main/java/com/extralife/server`

| Paquete | Contenido |
|---|---|
| `upload` | Subidas por trozos, preflight de espacio, pausa de recepción |
| `storage` | `ArchiveStorage` (carpetas + manifiestos), `DiskSpaceService`, `StorageUsageService` (espacio que ocupan archivo, miniaturas y copia), `PathSanitizer` |
| `asset` | Índice de archivos (`AssetRepository`), API de archivos para el móvil, `ThumbnailService` (con orientación EXIF) |
| `library` | Biblioteca del panel: listado con filtros y orden, detalles, abrir, mostrar en carpeta, editar copia, favoritas, exportar, eliminar a la Papelera |
| `device`, `pairing` | Dispositivos, tokens y emparejamiento por QR |
| `net` | `NetworkService` (rutas), `TailscaleService` (estado y Funnel), `UsbBridgeService` (cable USB por adb) |
| `integrity`, `backup`, `recovery` | Verificación SHA-256 periódica, copia secundaria, reconstrucción del índice y adopción de dispositivos |
| `admin` | API del panel local (`/admin/api/**`), incluido `UsbController` |
| `system` | Bandeja, `DesktopWindow` (ventana propia e instancia única), arranque con Windows, mantenimiento, exportación de registros |
| `config`, `settings`, `activity`, `common` | Rutas, TLS, separación de puertos, ajustes, actividad, errores |

Panel (`pc/src/main/resources/static`): `index.html`, `app.js` (Inicio, Vincular, Dispositivos, Integridad y copia, Cable USB, Acceso remoto, Actividad, Ajustes en grupos desplegables), `library.js` (Archivo: biblioteca de fotos), `app.css`, `i18n.js`.

Empaquetado (`pc/`): `build.gradle.kts` (tarea `jpackage`, icono `src/main/packaging/ExtraLife.ico` generado con `tools/MakeIcon.java`), `build-installer.ps1` + `installer/setup.ps1` (instalador `.exe` con IExpress), `install-windows.ps1` (instalación de desarrollo).

## 2. Modelo de datos

### PC (SQLite) — `pc/src/main/resources/db/migration`

```
device(id PK, name, model, folder_name, token_hash, created_at, last_seen_at, revoked)
asset(id PK, device_id FK, sha256, size, mime_type, media_type,
      original_relative_path, original_name, stored_rel_path,
      date_taken, date_modified, date_added, width, height, orientation, favorite,
      media_store_id, archived_at, last_verified_at, verify_status,
      UNIQUE(device_id, sha256))
upload(id PK, device_id, sha256, size, received_bytes, temp_file,
       metadata_json, status, created_at, updated_at)
activity(id PK, ts, level, device_id, type, message)
setting(key PK, value)
```

### Android (Room)

```
media_item(id PK, media_store_id UNIQUE?, uri, display_name, relative_path, bucket,
           size, mime_type, media_type, date_taken, date_modified, date_added,
           width, height, orientation, favorite, sha256,
           state[LOCAL|QUEUED|UPLOADING|VERIFIED|FREED|FAILED|REMOTE_ONLY|RESTORING],
           upload_id, bytes_sent, remote_asset_id, thumb_path, archived_at, last_error,
           gallery_copy_id,   -- v2: _ID de la copia ligera publicada en MediaStore (-1 = la borró el usuario)
           preview_path)      -- v3: vídeo reducido (MP4) de los vídeos
activity_entry(id PK, ts, type, message)
```

## 3. Formato del directorio de archivo (autodescriptivo)

```
C:\ExtraLife\Archivo\
├─ extralife-root.json                     ← descriptor del archivo (formato, versión)
└─ Pixel 8 Pro (3f9a)\                     ← un directorio por dispositivo
   ├─ .extralife\device.json               ← id, nombre, modelo del dispositivo
   ├─ DCIM\Camera\
   │  ├─ PXL_20240101_101500123.jpg        ← original byte a byte
   │  └─ .extralife\PXL_20240101_101500123.jpg.json   ← manifiesto
   ├─ Pictures\Screenshots\...
   └─ Android\media\com.whatsapp\WhatsApp\Media\WhatsApp Images\...
```

- Las rutas replican el `RELATIVE_PATH` de MediaStore.
- La carpeta `.extralife` se marca como oculta en Windows.
- **Nombres en Windows**: los caracteres `<>:"/\|?*` y de control pasan a `_`. También se quitan los puntos y espacios finales. Los nombres reservados (`CON`, `PRN`, `AUX`, `NUL`, `COM1-9`, `LPT1-9`) llevan el sufijo `_`. Cada componente se limita a 200 caracteres. Las rutas largas (>260) funcionan porque Java NIO usa rutas `\\?\` internamente. Si un nombre cambia, el manifiesto guarda el **nombre original** para restaurarlo tal cual.
- **Colisiones**: si existe un archivo con el mismo nombre y **distinto** hash, se guarda como `nombre (1).jpg`. Si el hash es el mismo, es un duplicado y no se copia otra vez.

### Manifiesto (`*.json`, formato `extralife.asset/1`)

```json
{
  "format": "extralife.asset/1",
  "deviceId": "3f9a…",
  "originalName": "PXL_20240101_101500123.jpg",
  "originalRelativePath": "DCIM/Camera/",
  "storedName": "PXL_20240101_101500123.jpg",
  "sha256": "9b1c…",
  "size": 4183920,
  "mimeType": "image/jpeg",
  "mediaType": "image",
  "dateTaken": 1704104100123,
  "dateModified": 1704104101,
  "dateAdded": 1704104101,
  "width": 4080, "height": 3072, "orientation": 0,
  "favorite": false,
  "mediaStoreId": 1000123,
  "bucketName": "Camera",
  "archivedAt": "2026-12-19T18:00:00Z"
}
```

Además, el archivo guardado recibe como **fecha de modificación** la de MediaStore (`dateModified`) y como **fecha de creación** la de captura (`dateTaken`). Así el Explorador de Windows las muestra de forma coherente.

## 4. API `/api/v1` (HTTPS :8443, documentada en `/v3/api-docs` y `/swagger-ui.html` del panel)

Autenticación: `Authorization: Bearer <token del dispositivo>`. El PC guarda solo el SHA-256 del token.

| Método | Ruta | Descripción |
|---|---|---|
| GET | `/api/v1/ping` | Sin autenticación. Identidad del servidor |
| POST | `/api/v1/pair` | Emparejamiento con código de un solo uso (ventana de 5 min abierta desde el PC) |
| GET | `/api/v1/server/info` | Nombre, versión, espacio libre, dispositivo actual |
| POST | `/api/v1/uploads/preflight` | Lista `{sha256?,size}` → bytes necesarios, ya archivados, espacio libre y si **se permite** (el hash es opcional para responder rápido) |
| POST | `/api/v1/uploads` | Inicia o reanuda una subida (idempotente por `deviceId+sha256`) |
| PUT | `/api/v1/uploads/{id}/chunks?offset=N` | Envía un trozo; el `offset` debe coincidir con lo recibido (409 si no, devolviendo el correcto) |
| GET | `/api/v1/uploads/{id}` | Estado de la subida (para reanudar) |
| POST | `/api/v1/uploads/{id}/complete` | El PC recalcula el SHA-256, mueve el archivo al destino, escribe el manifiesto → `VERIFIED` |
| GET | `/api/v1/assets` | Índice de archivos del dispositivo (filtros: carpeta, desde, hasta, página) |
| GET | `/api/v1/assets/folders` | Carpetas con número de archivos y bytes |
| POST | `/api/v1/assets/lookup` | ¿Qué hashes ya están archivados? |
| GET | `/api/v1/assets/{id}/content` | Original (admite `Range` para reanudar descargas) |
| GET | `/api/v1/assets/{id}/manifest` | Manifiesto |
| GET | `/api/v1/assets/{id}/thumbnail` | Miniatura JPEG de 512 px generada en el PC (para recuperación) |
| GET | `/api/v1/recovery/devices` | Dispositivos encontrados en el archivo (para recuperación) |
| POST | `/api/v1/recovery/adopt` | Este móvil nuevo adopta la identidad y el archivo de un dispositivo anterior |

El panel de administración (`/admin/api/**`) **solo** responde por el conector `127.0.0.1:8080`, nunca por 8443 ni por Funnel.

## 5. Algoritmo de sincronización

1. **Escaneo** (periódico con WorkManager o «Escanear ahora»): consulta MediaStore (`IMAGES` y, si se activa, `VIDEO`) y hace *upsert* en Room. Detecta altas, cambios (por `DATE_MODIFIED` y tamaño) y bajas.
2. **Selección** según el modo:
   - *Galería completa*: todo lo que tenga más antigüedad que el umbral (por defecto 1 mes; configurable en días, semanas o meses).
   - *Manual*: la selección múltiple del usuario.
   - *Rango de fechas*: `dateTaken` entre desde y hasta (también respeta el umbral).
   - En todos los modos se aplican las exclusiones: carpetas, favoritas y tipos (vídeo).
3. **Vista previa**: N elementos y X MB que se liberarán. Se llama a `preflight`: si el PC no tiene espacio suficiente (selección + margen de seguridad) **se bloquea** y se explica el motivo.
4. **Hash**: se calcula el SHA-256 del original leído con `MediaStore.setRequireOriginal()`, para que Android no elimine el GPS.
5. **Subida** por trozos (por defecto 4 MiB): `POST /uploads` devuelve `receivedBytes`; se continúa desde ahí. Cada trozo es idempotente. Si el PC responde 409, se reajusta al offset correcto.
6. **Verificación**: `complete` → el PC recalcula el SHA-256 completo del archivo temporal. Si coincide, lo mueve de forma atómica al destino, escribe el manifiesto y registra el asset → `VERIFIED`. Si no coincide, descarta el archivo temporal y la subida se reinicia.
7. **Copia ligera**: se genera la miniatura (tamaño y calidad configurables) en el almacenamiento privado de la app.
8. **Liberar espacio**: solo los elementos `VERIFIED` → `MediaStore.createTrashRequest` (papelera, 30 días) o `createDeleteRequest`. El sistema pide **confirmación al usuario**. Pasan a `FREED`.
9. **Descargar original / restaurar** (el botón del visor y la recuperación masiva hacen lo mismo): se comprueba el espacio libre del móvil y se descarga con `Range` a un archivo temporal. Se verifica el SHA-256. Después se devuelve a la galería:
   - con **«Acceso a todos los archivos»** concedido: se copia a su ruta exacta (también `Android/media/com.whatsapp/…` o `Download/`) con su `lastModified` y se indexa con `MediaScannerConnection`;
   - sin ese permiso: se inserta en MediaStore con el mismo `RELATIVE_PATH`, `DISPLAY_NAME` y `DATE_TAKEN`, usando `IS_PENDING` hasta terminar. Las carpetas no estándar van a `Pictures/<álbum>` y se avisa.
   En ambos casos el original aparece en todas las galerías del móvil, y su copia ligera de `Pictures/ExtraLife/` se quita.

### Ejecución en segundo plano

| Situación | Mecanismo | Por qué |
|---|---|---|
| Archivar o restaurar iniciado por el usuario, Android 14+ | Trabajo de transferencia iniciado por el usuario (`JobScheduler`, `setUserInitiated(true)`) | Diseñado para transferencias largas: sin límite de 6 h, no lo para el ahorro de batería, se reanuda con la red y persiste tras reinicio |
| Escaneo y archivado automático; Android 11–13 | WorkManager con servicio en primer plano `dataSync` | Respeta las condiciones (Wi-Fi, carga, franja) |
| Durante cualquier transferencia | `PARTIAL_WAKE_LOCK` + `WifiLock` | La pantalla apagada no duerme la CPU ni la radio Wi-Fi |

Las colas viven en Room (`QUEUED`/`UPLOADING`/`RESTORING`), así que sobreviven a cierres de la app y reinicios.

### Limitaciones de Android al restaurar (dichas explícitamente)

| Campo | ¿Se restaura? | Detalle |
|---|---|---|
| Bytes, EXIF (fecha, cámara, GPS, orientación) | ✅ Idénticos | Se verifica el SHA-256 |
| Carpeta (`RELATIVE_PATH`) | ✅ | DCIM y Pictures siempre. En `Android/media/com.whatsapp/...` o `Download/`, Android 11+ solo deja escribir con **«Acceso a todos los archivos»** (opcional, en Ajustes → Liberar y restaurar). Sin ese permiso se restaura en `Pictures/<álbum>` y se avisa |
| Nombre (`DISPLAY_NAME`) | ✅ | Si ya existe un archivo con ese nombre, Android añade un sufijo ` (1)` |
| `DATE_TAKEN` | ✅ | Se fija al insertar; además, el escáner lo lee del EXIF |
| `DATE_MODIFIED` | ⚠️ Parcial | Android lo fija al cerrar el archivo. Se intenta `File.setLastModified` (en algunos casos funciona); si no, queda la fecha de restauración. El valor original sigue en el manifiesto |
| `DATE_ADDED` | ❌ | Lo asigna siempre el sistema. Alternativa: las galerías (Google Fotos incluida) ordenan por `DATE_TAKEN` y EXIF, así que la foto aparece en su fecha correcta de la línea temporal |
| Favorita | ✅ | `MediaStore.createFavoriteRequest` (pide confirmación) |

## 6. Seguridad

- **Cifrado en tránsito**: HTTPS (TLS 1.2+/1.3) con un certificado autofirmado RSA-3072 que se genera en el PC la primera vez. La huella SHA-256 viaja en el QR y el móvil **fija** (*pinning*) ese certificado: no hace falta una CA, y un MITM es imposible aunque alguien controle la red. Por Tailscale va además dentro de WireGuard.
- **Emparejamiento**: el PC abre una ventana de 5 minutos con un código aleatorio de 128 bits dentro del QR. El código es de un solo uso y tiene límite de intentos.
- **Token por dispositivo**: 256 bits aleatorios. El PC guarda solo su SHA-256. Se puede revocar desde el panel. En el móvil se guarda cifrado con Android Keystore (AES-GCM).
- **Panel admin**: escucha solo en `127.0.0.1:8080`.
- **Funnel** (opcional): expone únicamente la API (no el panel). Tailscale termina TLS con un certificado público válido y reenvía a `https+insecure://localhost:8443`. La API exige token en todo salvo `ping` y `pair`. El emparejamiento por Funnel solo funciona si la ventana de 5 minutos está abierta. Recomendación: emparejar en casa y usar Funnel solo si no quieres instalar Tailscale en el móvil.
- **Cifrado en reposo**: se recomienda BitLocker en el disco del archivo. ExtraLife no cifra los archivos para no romper el requisito «original byte a byte y autodescriptivo».

## 7. Conectividad remota (DS-Lite)

Con DS-Lite no tienes IPv4 pública y no puedes abrir puertos.

| Opción | ¿Funciona con DS-Lite? | Datos en terceros | Coste | Veredicto |
|---|---|---|---|---|
| **Tailscale en PC + móvil** | ✅ NAT traversal y, si falla, relés DERP | No: los relés solo reenvían paquetes WireGuard cifrados | Gratis (plan personal) | **Recomendada** (ya lo tienes instalado) |
| Tailscale Funnel | ✅ | No: TLS hasta tu PC, sin almacenamiento | Gratis | Opción secundaria, sin app en el móvil |
| WireGuard propio | ❌ Necesita un puerto entrante (salvo con IPv6 nativa) | No | Gratis | Descartada |
| Cloudflare Tunnel | ✅ | Cloudflare termina TLS (ve el contenido) | Gratis | Descartada por privacidad |

El móvil guarda varios *endpoints* (LAN, IP de Tailscale `100.x`, MagicDNS y Funnel) y añade la ruta **USB** (`https://127.0.0.1:8443`, por `adb reverse`). En modo Automática prueba en orden: USB → LAN → Tailscale → Funnel, y usa el primero que responda a `ping` con el certificado esperado. Los modos fijos (Cable USB, Wi-Fi de casa, Tailscale, Funnel) usan solo esa ruta. Con «Cable USB» el trabajo de transferencia no exige red ni red no medida, así que no gasta datos.

> Gnirehtet y Tailscale no pueden estar activos a la vez en el móvil: ambos son VPN y Android solo admite una. El cable no necesita ninguna.

## 8. Comprobaciones de espacio (obligatorias)

- **Antes de archivar**: `preflight` exige `libre ≥ bytes nuevos + margen` (por defecto: 2 GiB y 5 % de la selección). Si no se cumple, **no se permite iniciar**. El servidor también lo comprueba en cada `POST /uploads` y en cada trozo, por si cambia el espacio durante la subida.
- **Antes de restaurar o descargar**: el móvil comprueba con `StatFs` que caben los originales más un margen de 500 MiB.
- **Copia secundaria**: comprueba el espacio del destino antes de copiar.
