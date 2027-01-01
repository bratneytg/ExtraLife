# Bitácora de desarrollo

## 2027-01-01 — Eliminar y compartir en el visor y la selección (App 0.11.0)
- **Petición**: eliminar y compartir dentro de la foto y en la selección múltiple, preguntando papelera o definitivo; botones del visor más fáciles de tocar sin cambiar el diseño.
- **Eliminar ≠ liberar espacio**: «Liberar espacio» conserva la copia ligera; «Eliminar» quita el elemento de la app (fila, copia ligera y copia en Pictures/ExtraLife). El archivo del PC no se toca. Si se saca de la papelera, el escáner lo vuelve a dar de alta.
- `ui/screens/ItemActions.kt` (pregunta, tandas de 1000 y compartir), `MainViewModel.startRemoval…finishRemoval`, reglas en `domain/RemovalRules`. Android muestra además su propia confirmación.
- Lo que solo está en el PC: se comprueba con `assets/check` antes de quitar la copia ligera, porque puede ser la última. Sin conexión no se quita.
- Las copias ligeras se llaman como el hash, así que dos archivos idénticos la comparten: solo se borra si no la usa nadie.
- **Botones**: zona táctil de toda la columna en la barra inferior y de 48 dp de alto en «Original/Reducida» y HDR; las barras ya no dejan pasar los toques a la foto.
- Compilado en GitHub Actions; sin probar en el móvil.

## 2026-12-27 — Fotos por personas (App 0.10.0, PC 0.11.0)
- **Petición**: identificar fotos por personas en ambas apps, con una sección más amplia en el PC para poner nombre a los rostros; búsqueda y procesado siempre en el PC.
- **Modelos** (oficiales de OpenCV en Hugging Face, commit y SHA-256 fijados en `people/FaceModels`; se descargan al pulsar «Activar» a `%LOCALAPPDATA%\ExtraLife\models\faces`): YuNet 2023mar (MIT, 233 KB) detecta la cara y 5 puntos; SFace 2021dec (Apache 2.0, 39 MB) da un vector de 128. Se descartaron los de InsightFace por su licencia no comercial.
- **PC** (`people/`): `FaceEngine` lee el original reducido a 1600 px (no la miniatura de 512: las caras de grupo quedarían demasiado pequeñas), detecta a 640 px y alinea cada cara a 112 px. `PeopleService` asigna cada rostro al grupo con el centro más parecido (coseno ≥ 0,48), une grupos sin nombre (≥ 0,58) y sugiere desde 0,36. Dos caras de la misma foto nunca son la misma persona. Tablas `person`, `face`, `face_scan`, `face_reject`, `person_distinct` (migración V2), enlazadas por SHA-256 para sobrevivir a «Reconstruir índice».
- **Metadatos**: `Manifest.people` (nombre, posición relativa, confirmado). Se escriben en segundo plano y, si se pierde la BD, al volver a analizar se recuperan los nombres por posición.
- **SQLite**: una transacción que empieza leyendo y luego escribe falla con SQLITE_BUSY sin esperar si otro hilo escribió entre medias; `PeopleService.change` pide el turno de escritura al empezar.
- **Medidas** con LFW (9164 fotos, 1680 personas): pureza de los grupos ≥ 0,99 y un grupo por persona. Los vectores de Java coinciden con los de OpenCV (coseno mediano 0,996). Son retratos de prensa: con niños, perfiles o gafas de sol será peor.
- **Limitaciones**: HEIC y otros formatos que Java no lee no se analizan; de los vídeos solo se mira el fotograma de la miniatura; caras de menos de 40 px (a 1600) se ignoran.
- Probado en Linux con el servidor real, un archivo de 270 fotos y el panel en Chromium. Sin probar en Windows con el archivo real ni en el móvil.

## 2026-12-21 — Arreglo: la clave de IA de los reels no se guardaba (PC 0.10.1)
- **Síntoma**: tras pegar la clave, el interruptor «Guion con IA» seguía deshabilitado.
- **Causa**: con un reel en curso, la vista se re-renderizaba entera cada 2 s (`route(true)`) y vaciaba el campo de la clave antes de pulsar Guardar; en la BD no había ningún ajuste `reel.*`. El endpoint funcionaba bien.
- **Arreglo**: el sondeo solo actualiza `#rStatus`; al terminar re-renderiza solo si no hay nada escrito. Interruptor de IA siempre activo (guarda la clave escrita o lleva al campo) e Intro para guardar.
- Comprobado: tras instalar, la clave quedó guardada (106 caracteres) y el panel muestra el guion con IA disponible. Sin probar aún un reel con IA.

## 2026-12-21 — Reels del año en la app de escritorio (PC 0.10.0)
- **Petición**: crear desde la app de Windows un reel vertical de duración predefinida con lo mejor del año (vídeos sobre todo, favoritos, personas, lugares), con fotogramas generados para enlazar, opción por defecto y modificable con una indicación, usando IA con el mínimo de tokens.
- **Diseño**: todo lo posible en local. `reel/ReelPlanner` puntúa con favoritos (+3), vídeo (+2), CLIP «buen momento» frente a «captura/documento/meme» y, si hay indicación, su parecido con ella (también en local con el modelo de texto del buscador). Reparte por meses, máx. 2 por día y sin casi-duplicados (coseno > 0,92); ~55 % vídeo. Orden cronológico con tarjetas de estación.
- `reel/ReelRenderer`: ffmpeg/ffprobe de `org.bytedeco:ffmpeg:7.1-1.5.11:windows-x86_64-gpl` (H.264). Cada fragmento se codifica aparte (fotos: Ken Burns con `zoompan` sobre fondo desenfocado hecho en Java2D; vídeos: trozo al 35 % de su duración con fondo `boxblur` y su sonido; tarjetas dibujadas en Java2D), con fundidos de 0,18 s, y se unen con `concat -c copy`. Todo se normaliza a rango TV / BT.709 (los vídeos del Pixel vienen en rango PC y mezclarlos rompía la vista de algunos decodificadores). Música opcional mezclada al 90 % con el sonido original al 45 %.
- `reel/ReelAi` (opcional): `com.anthropic:anthropic-java:3.24.0`, modelo configurable (por defecto `claude-opus-5-5`, esfuerzo bajo). Envía solo `id|mes|F/V|★|escenas|P` por momento (~30–50 líneas) y pide JSON con título, ids y ≤4 rótulos. Si falla, se usa la selección local.
- `reel/ReelService` + `ReelController` (`/admin/api/reels`), salida en `C:\ExtraLife\Reels`. Panel: sección 🎬 Reels (año, duración, indicación, IA, música, reproductor y «Mostrar en la carpeta").
- **Prueba**: reels de 30 s (por defecto y con «momentos con amigos y viajes») y de 15 s del 2026, montados en ~20 s cada uno; revisados fotograma a fotograma. El guion con IA no se ha probado (no hay clave configurada).

## 2026-12-21 — Buscador por contenido analizado en el PC (0.9.0)
- **Petición**: buscar «luna» en la app y que el PC encuentre las fotos de la luna; el análisis en el PC para no gastar datos móviles.
- **Modelos** (descargados con permiso del usuario, una vez, a `%LOCALAPPDATA%\ExtraLife\models\clip`, ~228 MB):
  - `vision.onnx` ← `Xenova/clip-vit-base-patch32/onnx/vision_model_quantized.onnx` (89 MB): foto → vector 512 (`image_embeds`).
  - `text.onnx` ← `sentence-transformers/clip-ViT-B-32-multilingual-v1/onnx/model_quint8_avx2.onnx` (135 MB): texto en español → `last_hidden_state`.
  - `tokenizer.json` y `dense.safetensors` (capa 768→512 sin sesgo) del mismo repositorio.
- **PC** (`search/`): `WordPieceTokenizer` (BERT multilingüe sin dependencias), `SearchService` (hilo de baja prioridad que analiza la miniatura de 512 px de cada foto o fotograma de vídeo, más recientes primero; vectores en un archivo binario `search/clip-v1.bin` que se carga en memoria, ~50 MB para 25 000 fotos) y `SearchController`. El resultado son las fotos con puntuación ≥ máx(0,18; mejor − 0,05). Dependencia nueva: `com.microsoft.onnxruntime:onnxruntime:1.20.0`.
- **Prueba en el PC**: «perro», «playa» y «comida» devolvieron fotos correctas con ~800 fotos indexadas. Ritmo ~7 fotos/s (incluye generar miniaturas): ~1 h para todo el archivo.
- **App**: `SearchScreen` (campo, sugerencias, progreso), `ApiClient.search`, `MainViewModel.runSearch` (traduce ids del PC a elementos locales por `remoteAssetId`), ruta `view/{id}?search=true` para que el visor recorra los resultados.
- Si faltan los modelos, el PC sigue funcionando y la búsqueda responde 503 con el motivo.
- Instalado PC 0.9.0 y app 0.9.0; no probado aún en el móvil.

## 2026-12-20 — Deslizador por fechas y Ultra HDR (0.8.4)
- **Petición**: deslizador lateral asociado a mes/año como Google Fotos; ¿hay Ultra HDR como en Google Fotos? ¿Se puede conservar al editar para subir a Instagram?
- **Deslizador**: `ui/components/DateScrubber.kt`. La galería calcula el índice de cada cabecera de mes (`TimelineSection`) y el deslizador mapea la posición vertical a un elemento de la cuadrícula (`scrollToItem`). Se muestra al desplazarse, se oculta a los 1,5 s, etiqueta «mes año» bajo el dedo, marcas de año y vibración por mes. Solo captura gestos cuando está visible, para no robar el desplazamiento normal.
- **Ultra HDR**: `media/UltraHdr.kt`. En Android 14+ `ImageDecoder` conserva el mapa de ganancia; si la foto lo tiene, el visor la dibuja con él (máx. 2560 px) y pone la ventana en `COLOR_MODE_HDR` mientras se ve. Botón «HDR» en el visor y ajuste `ultraHdr` (Aspecto). Las copias reducidas suelen conservarlo también, porque se decodifican con `ImageDecoder`.
- **Editor**: al guardar, el mapa de ganancia pasa por el mismo `applyGeometry` (si es de un canal se reextrae con `extractAlpha`) y se adjunta al resultado; `Bitmap.compress(JPEG)` escribe entonces un JPEG Ultra HDR. Instagram en Android acepta Ultra HDR: hay que compartir la versión **original** o la editada, no la reducida.
- Compilado; no instalado (móvil desconectado), sin probar en el dispositivo.

## 2026-12-20 — Vídeo perdido y verificación antes de liberar (0.8.3)
- El original de `PXL_20261220_111429830.mp4` **ya no está en el móvil**: se liberó y no está en la papelera. En el móvil solo queda su copia ligera (1,7 MB, creada a las 12:29 a partir del original local), que se ha guardado en `C:\ExtraLife\Recuperado\PXL_20261220_111429830 (versión reducida).mp4`.
- Cronología en el PC: archivado a las 12:15:56 y desaparecido antes de las 13:00 (primer FileNotFound).
  - Ningún registro de borrado en el servidor; el manifiesto sigue en su sitio.
  - No está en la Papelera de reciclaje ni hay detecciones de Defender.
  - Causa sin determinar (borrado externo, a mano o desde otra sesión, es lo más probable).
- Defensa nueva:
  - `POST /api/v1/assets/check`: el servidor comprueba que el archivo existe y que su tamaño coincide;
  - `MainViewModel.verifyOnPc` antes de cada tanda de «Liberar espacio»: los que falten se vuelven a poner en cola y no se borran; si el PC no responde, no se libera nada;
  - junto con la corrección de `initUpload` (ya no da por guardado un archivo que falta), un archivo perdido en el PC se recupera desde el móvil mientras el original siga allí.

## 2026-12-20 — Reproducción de vídeos, icono nuevo y vídeos en el panel (0.8.1–0.8.2 · PC 0.8.0)
### 0.8.1: la subida se atascaba con los vídeos
- Causa: `markVerified` creaba el vídeo reducido dentro de la subida, y algunos vídeos de WhatsApp (GIF animados de 70–200 KB) dejaban la recodificación atascada minutos (huecos de 196 s y 408 s entre archivos). Con 3 subidas en paralelo se bloqueaban las 3.
- Arreglo: el vídeo se marca VERIFIED en cuanto el PC lo confirma, y `PreviewWorker` crea el reducido aparte:
  - con límite de tiempo (3 veces la duración, mínimo 120 s); si no da tiempo, `previewPath = ""` y queda el fotograma;
  - los vídeos ya ligeros se copian sin recodificar.

### 0.8.2 / PC 0.8.0
- **Vídeos en la nube que no se reproducían**: sin vídeo reducido, el visor intentaba restaurar el original entero. Ahora:
  - con reducido se reproduce el reducido;
  - con original local, el original;
  - si no, **streaming del original desde el PC** (`media3-datasource-okhttp` con el cliente de huella fijada y el token).
  - Además se lanzan solos los reducidos que falten al abrir la app.
- Reproductor con margen para las barras: ya no se solapa con las opciones.
- **Icono** plano (Android adaptativo y monocromo, `icon.svg` del panel, bandeja y `.ico`).
- Panel del PC:
  - miniaturas de vídeo capturadas con `<video>` + `<canvas>` (2 a la vez) y guardadas con `POST /admin/api/library/{id}/thumbnail` en `thumbs/<sha>_v.jpg`;
  - si el navegador no puede reproducir un vídeo, se ofrece abrirlo con Windows.
  - Verificado en el navegador: miniaturas visibles y vídeo reproduciéndose.
- ⚠️ **Archivo que falta**: `DCIM/Camera/PXL_20261220_111429830.mp4` (67 MB, archivado a las 11:15:56).
  - Su manifiesto está, pero el archivo no: ni en el disco ni en la Papelera de reciclaje. Es el único de los 25 019.
  - Ningún código del servidor borra archivos fuera de «Eliminar» de la biblioteca, que también se lleva el manifiesto. Causa sin determinar.
  - Arreglo preventivo: `initUpload` ya no responde ALREADY_STORED si el archivo no existe; olvida el registro y lo recibe de nuevo.
  - Pendiente: comprobar si el original sigue en el móvil o en su papelera, y volver a enviarlo.

## 2026-12-20 — Copia ligera en vídeo y opciones de vídeo en el visor (0.8.0)
### Petición
Copia ligera de los vídeos como vídeo de calidad reducida, recuperable en su versión original. Que los vídeos se puedan reproducir en la app y tengan las mismas opciones (adaptadas) que las fotos.

### Hecho
- `media/VideoTools`: Media3 Transformer (`media3-transformer`/`media3-effect` 1.6.1), con códec por hardware.
  - Exporta H.264/AAC con lado corto reducido (`Presentation` calculado a partir de la resolución girada), bitrate según la resolución (360p 0,7 Mbps, 480p 1,2, 720p 2,5), recorte (`ClippingConfiguration`), giro (`ScaleAndRotateTransformation`) y sin sonido.
  - `info()` da la resolución girada y la duración (`MediaMetadataRetriever`).
- `ArchiveEngine.markVerified`: para vídeos crea `previews/<sha>.mp4` (ajuste `videoPreviewShortSide`, 480 por defecto; 0 = solo fotograma). Si falla, queda el fotograma.
- `PreviewWorker` («Crear vídeos reducidos de los ya liberados»): por cada vídeo FREED o REMOTE_ONLY sin vídeo reducido, descarga verificada del PC → reducir → borrar la descarga. Para si falta espacio y reintenta si se corta la conexión.
- `GalleryMirror`:
  - los vídeos con versión reducida se publican como MP4 en la colección de vídeo;
  - la consulta se hace sobre `MediaStore.Files` (fotos y vídeos);
  - si cambia el tipo de copia (fotograma → MP4), se sustituye.
- Visor:
  - `reducedFile()` es el JPEG para las fotos y el MP4 para los vídeos; el selector Original/Reducida vale también para vídeos;
  - ▶ reproduce la versión elegida, o la reducida si no hay original en el móvil;
  - compartir usa la versión visible (FileProvider con `previews/` y `thumbs/`);
  - la info muestra la duración y el vídeo reducido.
- `VideoEditorScreen`: vista previa con ExoPlayer (bucle dentro del recorte, giro en vivo, silencio), `RangeSlider`, giro de 90° y resolución. `EditIo.saveVideo` guarda «_editado.mp4» junto al original con su `DATE_TAKEN`.
- Copias ligeras de fotos decodificadas con `ImageDecoder` al tamaño configurado: `loadThumbnail` devolvía unos 286 × 510.
- Base de datos v3 (`previewPath`), migración 2→3 y esquema `3.json`.

### Verificado / pendiente
- Compila y pasa las pruebas. Instalada en el Pixel: abre sin errores y la migración de la base de datos v2→v3 funciona. La migración grande ya había terminado (17,3 GB liberados).
- **Sin probar en el móvil**, porque el usuario lo estaba usando:
  - la creación del vídeo reducido;
  - el reproductor del reducido;
  - el editor de vídeo;
  - la copia en vídeo en Google Fotos.

## 2026-12-20 — Migración lenta y memoria del PC (0.7.6–0.7.7)
### Petición
La migración va mucho más lenta que antes y la memoria del PC está disparada. Prioridad: que vaya lo más rápido posible.

### Diagnóstico
- **Memoria del PC**: no era ExtraLife (350 MB), sino los procesos de compilación que dejaron mis builds: el demonio de Gradle (3,7 GB) y el de Kotlin (2,3 GB). Quedaban 0,4 GB libres. Se pararon y ahora hay 6,2 GB libres; las compilaciones siguientes se hacen con `--no-daemon`.
- **Lentitud**: unos 2 s fijos por archivo, fuera cual fuera su tamaño (0,3 archivos/s, 27 MB/min). En el móvil, ExtraLife usaba un 177 % de CPU, casi todo en los 4 hilos de Room (`arch_disk_io`): 11,5 min de CPU en 12,5 min.
  - Causa: cada cambio de estado de un archivo reejecutaba consultas en vivo de las 25 000 filas (galería y copias de la galería del sistema).
  - Desde la 0.7.3, el `@Transaction` de esas consultas (BEGIN IMMEDIATE) además **bloqueaba las escrituras** de la subida.

### Hecho
- 0.7.6:
  - sin `@Transaction` en los Flow;
  - `observeMirrorKeys` filtra a los estados con copia (`FREED`, `REMOTE_ONLY`, `RESTORING` o con `galleryCopyId`);
  - la galería, las carpetas y los contadores usan `InvalidationTracker.createFlow` + `conflate` + pausa (1,5, 3 y 2 s), con lectura puntual en transacción (`list`, `folderCounts`, `stateCounts`) y `WhileSubscribed(5 s)`, así que no se releen con la app en segundo plano.
  - Resultado: 1,9 archivos/s, 261 MB/min.
- 0.7.7:
  - `ArchiveEngine.runQueue` con un productor (respeta la prioridad) y **3 subidores en paralelo** por canal;
  - contadores atómicos; el progreso suma lo enviado de los archivos en curso;
  - el primer motivo de parada (espacio, pausa, red) detiene a todos.
  - Resultado: **4,05 archivos/s, 416 MB/min**, con 3 subidas activas y sin errores.
  - Ahora el límite es la CPU del móvil (hash y copia ligera); el servidor del PC usa un 7 % de un núcleo.

## 2026-12-20 — Subir una foto concreta durante la migración (0.7.5)
### Petición
Con una subida grande en curso, subir una foto concreta: que pase la primera de la cola si la migración está en marcha, o que se suba sola si está en pausa. Sirve para probar las miniaturas en Google Fotos.

### Hecho
- `ArchiveEngine`:
  - lista de prioridad en memoria (`prioritize`) que el bucle consulta antes de cada archivo, así que un elemento añadido mientras se sube se intercala justo después del archivo en curso;
  - `runQueue(onlyIds)` sube solo los elementos indicados.
- `WorkScheduler.uploadOnly`: trabajo de WorkManager urgente con la lista de ids. `TransferRunner` no le aplica la pausa y no hace restauraciones.
- `MainViewModel.backupOne` (botón «Copia en el PC» del visor): si la migración está en pausa, usa la subida suelta; si no, prioriza la foto y lanza la cola si hacía falta.
- Comprobado en el Pixel: tras instalar la 0.7.4 y abrir la app, las copias de `Pictures/ExtraLife/` se regeneraron a las 11:02 con EXIF estándar (orientación SHORT 1, sin `ImageWidth/ImageLength/LightSource`).

## 2026-12-20 — Copias ligeras en negro en Google Fotos (0.7.4)
### Petición
En Google Fotos las copias ligeras salen como un elemento negro, sin miniatura.

### Diagnóstico
- Las 959 copias de `Pictures/ExtraLife/` son JPEG válidos. Analizadas en el PC: ninguna ilegible; solo 3 son oscuras de verdad.
- MediaStore las tiene bien: `is_pending=0`, ancho y alto, tamaño y fecha.
- Abierta una en el visor de Google Fotos (`ACTION_VIEW`), se ve bien. El fallo está solo en la **miniatura de la cuadrícula**, que se genera a partir de los metadatos.
- El EXIF de las copias trae lo que añade Android al comprimir: `Orientation = 0` (valor no válido) y `ImageWidth`, `ImageLength` y `LightSource` como LONG. Es la causa más probable.

### Hecho
- `GalleryMirror.insert` recodifica la copia ligera (JPEG 90) y deja un EXIF estándar: orientación 1, sin esas etiquetas, con las fechas de captura y su zona horaria.
- Formato de copia versionado (`FORMAT = 2`): al arrancar, las copias propias del formato anterior se borran y se regeneran una sola vez (`clearGalleryCopies`). Las que borró el usuario siguen sin recrearse.

### Pendiente
Comprobar la cuadrícula de Google Fotos después de abrir ExtraLife. No se pudo mirar porque el usuario estaba usando el móvil. Si siguiera en negro, revisar si Google Fotos tiene problemas con los archivos que crea otra app.

## 2026-12-20 — Prueba en el Pixel y error de cursor (0.7.3)
- **Probada la pausa en el Pixel** durante la migración por cable (10 435 pendientes):
  - el botón ⏸ de la píldora detiene la subida: el PC se queda en 13 750 archivos;
  - aparece la notificación «Transferencia en pausa» con «Reanudar»;
  - la píldora pasa a «En pausa · N pendientes» con ▶.
- **Error encontrado** en la prueba: aviso «Couldn't read row 1130, col 0 from CursorWindow» (en el registro: ventana de 1129 filas y 27 columnas).
  - Causa: consultas Room de muchas filas (`all`, `byState`, `observe`…) leídas en varias ventanas de cursor mientras la migración escribe en la tabla.
  - Arreglo: `@Transaction` en esas consultas, para que la lectura sea consistente.
- La migración quedó **en pausa** tras la prueba: se reanuda con «Reanudar».

## 2026-12-20 — Pausar la migración y papelera o borrado al liberar (0.7.2)
### Petición
Un botón para pausar la subida durante una migración grande. Al liberar espacio, poder elegir entre enviar las fotos a la papelera o borrarlas directamente.

### Hecho
- **Pausa** (`AppSettings.transfersPaused`, persistente):
  - `Transfers.pause` cancela el trabajo del sistema y el de WorkManager, pero conserva la cola en Room.
  - `TransferRunner` comprueba la pausa entre archivos.
  - `Transfers.start`, `UploadWorker` y la reanudación al abrir la app la respetan.
  - `Transfers.resume` quita la pausa y vuelve a lanzar la transferencia.
  - Controles: botón ⏸/▶ en `TransferPill`, acción «Pausar» en la notificación de progreso, notificación «Transferencia en pausa» con «Reanudar» (`PauseTransferReceiver`) e interruptor en Ajustes → Transferencias.
- **Liberar espacio**: selector segmentado Papelera / Eliminar definitivamente en la propia pantalla. Ya existía en Ajustes; es el mismo ajuste `deleteMode`.
- Compilada la 0.7.1 de otro chat junto con esto: ✅ `assembleRelease testDebugUnitTest`.

## 2026-12-20 — Puesta al día tras cambios hechos en otros chats
### Petición
Leer la bitácora y el changelog, actualizar la información y la estructura con lo hecho en otros chats (0.6.0 y 0.7.0).

### Hecho
- Comprobado que la rama `feature/galeria-y-segundo-plano` tiene la 0.6.0 (espacio de las copias y copias ligeras en la galería del teléfono) y la 0.7.0 (biblioteca de fotos en el panel), encima de la 0.5.1.
- **Compilación pendiente resuelta**. Esas versiones se escribieron sin acceso a Gradle ni al SDK:
  - PC: `gradlew build` ✅ (compila y pasa las pruebas).
  - Android: `assembleRelease testDebugUnitTest` ✅. El primer intento falló en KSP mientras Room generaba el esquema nuevo `app/schemas/…/2.json`; al repetirlo, bien. Ese esquema se añade al repositorio.
- Documentación al día:
  - `ARQUITECTURA.md`: diagrama con el cable USB, `GalleryMirror` y el panel en ventana propia; **mapa del código** por paquetes (Android y PC); modelo Room v2 (`RESTORING`, `gallery_copy_id`); restauración a la carpeta exacta; orden de rutas USB → LAN → Tailscale → Funnel.
  - `README.md` y `PLAN.md`: versiones, estado de las pruebas e hitos nuevos.
- Versiones actuales: **app Android 0.7.1** (`versionCode` 7; incluye liberar por tandas, hecho en paralelo en otro chat), **PC 0.7.0**.

### Pendiente
- Instalar la 0.7.1 en el Pixel (tiene la 0.5.1) y la 0.7.0 en el PC, y probar las copias ligeras en Google Fotos y la biblioteca con las fotos reales. La migración por cable sigue en marcha (más de 12 000 archivos); al reinstalar se reanuda sola.
- La carpeta `Claude outputs/` (captura de otro chat) no se sube al repositorio.

## 2026-12-20 — Liberar espacio por tandas (app 0.7.1)
- **Cierre al liberar espacio** (informe del Pixel 8 Pro, 0.5.1): `MediaStore.createTrashRequest` lanzaba «URI list restricted to 2000 per request» con más de 2000 originales verificados.
- Ahora se libera **por tandas de 1000**, con una confirmación del sistema por tanda. Al aceptar una, se abre la siguiente; si se cancela, se para y lo ya liberado se queda liberado. La pantalla avisa de cuántas tandas habrá y muestra el progreso.
- Si Android rechaza la solicitud por otro motivo, se muestra un aviso en lugar de cerrar la app.

## 2026-12-20 — Biblioteca de fotos en el panel del PC (0.7.0)
### Petición
Interactuar con las fotos desde la app de PC: ordenarlas por criterios, borrarlas, abrirlas, abrirlas en la carpeta, editarlas y otras opciones para administrarlo todo desde la app.

### Decisiones
| Decisión | Motivo |
|---|---|
| Editar siempre sobre una copia (`%USERPROFILE%\Pictures\ExtraLife ediciones`) | Cambiar el original rompería su SHA-256: la verificación lo daría por dañado y el móvil no podría restaurarlo |
| Eliminar = Papelera de reciclaje (foto + manifiesto) | Se puede deshacer; tras restaurar desde la Papelera, «Reconstruir índice» lo devuelve |
| Paginación por desplazamiento (offset) con orden configurable | El orden por id de la API móvil no sirve para ordenar por fecha, nombre o tamaño |
| Miniaturas con orientación aplicada y nombre de caché `<sha>_o<giro>.jpg` | Las antiguas, sin girar, se regeneran solas |

### Verificado / pendiente
- Interfaz revisada en navegador con datos simulados (cuadrícula, selección, visor, editor, menú).
- Compilación y pruebas: en GitHub Actions tras el push.
- Aviso: eliminar en el PC algo ya liberado del móvil deja al móvil sin poder recuperar ese original (el diálogo lo advierte).

## 2026-12-20 — Espacio de las copias y copias ligeras en la galería del sistema (0.6.0)
### Petición
1. Un indicador de cuánto espacio ocupan las copias de seguridad en la app de Windows.
2. Que la galería normal del teléfono muestre las miniaturas (copias ligeras) que están en el móvil.

### Hecho
- PC: `StorageUsageService` recorre el directorio raíz (separando fotos, vídeos, manifiestos `.extralife/` y temporales), la caché `thumbs` del directorio de datos y el destino de la copia secundaria, con el espacio de cada disco. Resultado en caché, calculado en segundo plano. Tarjeta nueva en Inicio y línea en «Integridad y copia».
- Android: `GalleryMirror` publica en MediaStore (`Pictures/ExtraLife/<álbum>/<nombre>.jpg`, vídeos como `<nombre>_video.jpg`) la copia ligera de los elementos FREED, REMOTE_ONLY y RESTORING, con DATE_TAKEN y EXIF DateTimeOriginal/OffsetTime. Guarda el `_ID` en `media_item.galleryCopyId` (-1 = la borró el usuario, no recrear). Se sincroniza sola (Flow de Room + ajuste, con debounce de 3 s). Solo borra copias propias (OWNER_PACKAGE_NAME). `MediaScanner` ignora `Pictures/ExtraLife/`.

### Verificado / pendiente
- Panel: sintaxis JS comprobada y renderizado revisado en navegador con datos simulados.
- ⚠️ **Sin compilar**: esta sesión no tenía acceso a Maven/Gradle ni al SDK de Android. Falta `pc\gradlew.bat build` y `android\gradlew.bat assembleDebug`, e instalar en el Pixel para probar: liberar una foto → aparece en Google Fotos en su fecha; restaurarla → la copia desaparece.
- Si Google Fotos tiene activada la copia de seguridad, subirá también las copias ligeras (se avisa en el ajuste).

## 2026-12-20 — El original descargado vuelve a su carpeta (0.5.1)
### Petición
Al descargar la versión original de una foto, no aparece en otras galerías del teléfono. Al recuperarla debe ir al directorio donde estaba.

### Causa
- «Descargar original» del visor guardaba el archivo en `cacheDir/originals` (privado de la app): solo lo veía ExtraLife.
- La restauración sí usaba MediaStore, pero Android 11+ solo deja crear imágenes en DCIM/ y Pictures/ (y vídeos también en Movies/). Las rutas como `Android/media/com.whatsapp/…` o `Download/` acababan en `Pictures/<álbum>`.

### Hecho
- `downloadOriginal` ahora llama a `Restorer.restore`: descarga verificada por SHA-256, inserción en la galería y actualización del índice (estado VERIFIED, URI nueva). El visor usa esa URI para ver, reproducir y compartir.
- Permiso opcional `MANAGE_EXTERNAL_STORAGE`. Con él, `writeToOriginalFolder` copia el archivo a su ruta exacta, sin pisar otro distinto con el mismo nombre, fija `lastModified` y lo indexa con `MediaScannerConnection`. Si falla, se usa MediaStore.
- En el visor, si la carpeta lo necesita, un diálogo ofrece permitir el acceso o guardar en la carpeta alternativa. En Ajustes → «Liberar y restaurar» se ve el estado y hay un botón para concederlo.
- Se quitó el botón duplicado «Restaurar» del visor: «Descargar original» ya restaura.
- Al instalar la 0.5.1 por adb, la migración grande que estaba en marcha por cable (23 152 pendientes) se reanudó sola: 83 archivos en 30 s.

### Pendiente de comprobar
Con la migración en curso no se tocó la interfaz del móvil: falta probar en el móvil la descarga de un original liberado y el diálogo del permiso.

## 2026-12-20 — Cable USB, Ajustes desplegables y .exe de Windows (0.5.0)
### Petición
Sin Wi-Fi en el móvil, la copia de la galería gastaría la tarifa de datos: opción para elegir entre cable y Tailscale. Un .exe funcional de la app de Windows, con muchas opciones navegables. Revisar las opciones de la app Android que no estaban implementadas y organizar los apartados en desplegables.

### Hecho
- Al ir a instalar, el móvil ya tenía la **0.4.2** (hecha en otra sesión desde el móvil). Se partió de ahí y se subió a **0.5.0** (`versionCode` 4).
- **Cable USB**:
  - PC: `UsbBridgeService` localiza `adb.exe` y cada 4 s ejecuta `adb reverse tcp:8443 tcp:8443` para cada móvil autorizado. Registra la conexión en la actividad.
  - Android: ruta sintética `usb` (`https://127.0.0.1:<puerto>`, con huella fijada) en `ApiClient`. Es el modo `ConnectionMode.USB`, y en Automática va primero.
  - En modo USB el trabajo de transferencia del sistema no exige Internet ni red no medida: `NetworkRequest` sin capacidades, o WorkManager con `NOT_REQUIRED` si no hay ninguna red. El automático hace lo mismo.
  - **Verificado**: el PC detecta el Pixel 8 Pro («bridged»). La app 0.5.0 contactó con el PC a las 02:02 con Tailscale desconectado en el móvil y sin Wi-Fi, así que fue por el cable.
- **Gnirehtet**: no es compatible a la vez con Tailscale (ambos son VPN y Android solo permite una), y no hace falta para el cable.
- **Ajustes Android** en apartados desplegables con resumen. Auditoría de opciones:
  - el alcance «Fechas» del automático no tenía selector de fechas (`rangeFrom`/`rangeTo` nunca se fijaban): añadido;
  - «Acerca de» decía 0.1.0: ahora lee la versión real;
  - el resto (reglas, frecuencia, cargando, franja, subir automáticamente, copia ligera, borrado, ancho de banda, conexión) estaba conectado de verdad.
- **PC**:
  - `ExtraLife-Setup-0.5.0.exe` con IExpress (`build-installer.ps1` + `installer/setup.ps1`) y `ExtraLife.ico` generado por `tools/MakeIcon.java`;
  - ventana propia con Edge `--app`; una segunda ejecución solo abre la ventana;
  - panel con página Cable USB, iconos en la navegación y Ajustes en grupos desplegables;
  - `install-windows.ps1` espera a que se cierre la versión anterior antes de borrar.
- **Taildrop** falló («502 Bad Gateway») porque Tailscale del móvil no respondía, así que se instaló por cable.

### Pendiente de comprobar en el móvil
El móvil estaba bloqueado, así que no se pudo revisar la pantalla de Ajustes nueva ni lanzar una migración real por cable desde la app.

## 2026-12-19 — Cierres, copia de una foto al PC y «Atrás» en la selección (0.4.1–0.4.2)
### Petición
La app falla y se cierra a menudo. Opción dentro de la foto para hacer la copia en el PC. Al tocar «Atrás» con fotos seleccionadas, quitar la selección en lugar de cerrar la app.

### Hecho
- **Registro de fallos** (`CrashLog`): si la app se cierra por un error, la traza (versión, móvil, Android) se guarda y al volver a abrirla aparece un diálogo para **compartirla**. La build release ya no ofusca nombres y conserva los números de línea, así que la traza se puede leer.
- Las tareas en segundo plano (ámbito de la app y del ViewModel) ya **no cierran la app** si fallan: el error se registra y se muestra como aviso. `launchBusy` también captura errores de memoria.
- Visor más robusto cuando la lista cambia mientras está abierto (escaneo al volver a la app, foto editada nueva): sin índices fuera de rango ni `uri!!` en el reproductor. Miniaturas remotas: un fallo de red ya no corta el bucle.
- **Visor → «Copia en el PC»** para fotos y vídeos solo locales (o con fallo): comprueba el permiso de ubicación y el espacio del PC, encola ese elemento y lo sube en segundo plano. Sin PC vinculado, abre la vinculación.
- **Galería**: «Atrás» con selección activa quita la selección.
- `versionCode` 2, `versionName` 0.4.1. CI publica el APK en la release `apk-latest` (enlace fijo).

- **Causa del cierre encontrada** con el informe del Pixel 8 Pro (Android 17): al deseleccionar una foto, la esquina de la celda se anima con un muelle con rebote de 18 dp a `cellCorner`. En Nítido es 0 dp, así que el rebote pasaba por debajo de 0 y `RoundedCornerShape` lanzaba «Corner size in Px can't be negative». Ahora el radio se limita a ≥ 0 (0.4.2).

## 2026-12-19 — Diseños a elegir, datos móviles, visor y editor (0.4.0)
### Petición
Interfaz más clara, parecida a la app Fotos de iPhone, sin el morado y naranja en letras y botones. Varios diseños de naturaleza distinta para elegir. Opción de datos móviles. Cámara como primera carpeta, luego Todas y después el resto de álbumes. En el visor: conmutar entre original y reducida, tamaño de ambas en la info, reproductor de vídeo propio y editor de fotos profesional.

### Hecho
- **Cinco diseños** (Ajustes → Apariencia, con miniatura real de cada uno):
  - **Nítido** (predeterminado, estilo iPhone): blanco o negro según el sistema, azul del sistema, cuadrícula sin márgenes (2 dp), barra de pestañas clásica y cabeceras de grupo en mayúsculas grises.
  - **Papel**: crema, serifa, tinta azul y fotos con marco blanco.
  - **Grafito**: OLED, monocromo, barra flotante.
  - **Terminal**: fósforo verde, monoespaciada y esquinas rectas.
  - **Aurora**: el diseño anterior, con degradados y luces.
  - Además: modo Sistema / Claro / Oscuro para Nítido y Aurora.
  - Implementación: `LookSpec` (CompositionLocal) que leen los componentes (botón, barra, tarjetas, cuadrícula, baúl).
- **Datos móviles** (Ajustes → Datos móviles):
  - Para lo que inicias tú: activado por defecto. Si se desactiva, el trabajo exige una red no medida.
  - Para el automático: equivale a «Solo con Wi-Fi» invertido.
- **Carpetas**: Cámara (`DCIM/Camera/`) → Todas → el resto. La galería abre en Cámara; si no existe, en Todas. El estado se muestra en una sola línea discreta.
- **Visor**:
  - Selector «Original / Reducida». Si el original solo está en el PC, se descarga verificado al pedirlo.
  - En la info: el original (tamaño, resolución, si está en el PC) y la copia reducida (tamaño, resolución y % del original).
  - **Reproductor de vídeo integrado** (Media3/ExoPlayer, Apache 2.0). Los vídeos liberados se descargan del PC antes de reproducirse.
- **Editor** (`edit/`):
  - Ajustes de luz y color: exposición, brillo, contraste, luces, sombras, saturación, intensidad, calidez, tinte, nitidez (máscara de enfoque), viñeta y mate, más un **Auto** basado en el histograma.
  - **10 filtros** con miniatura real.
  - **Recorte** libre o 1:1, 4:3, 3:2, 16:9, 9:16 u original, con marco arrastrable y cuadrícula de tercios. Giro de 90°, volteo y enderezado de ±45° con zoom automático para no dejar esquinas vacías.
  - Mantener pulsado para **comparar**.
  - La vista previa (≈1600 px) y la exportación comparten el mismo procesado.
  - **Guardado como copia** «<nombre>_editada.jpg» a resolución completa, junto al original (o en Imágenes/<álbum>). JPEG 95, con la misma fecha de captura y copiando el EXIF (fecha, cámara, objetivo, exposición, GPS). **El original nunca se modifica.** Procesado por bandas de 256 filas y `largeHeap` para fotos de 50 MP.
- **Instalación sin cable**: el APK se envía al móvil por **Taildrop**, dentro de la red Tailscale y cifrado, sin servidores de terceros ni cambios en el cortafuegos.

### Verificado / pendiente
- Compilan debug y release (R8) y pasan las pruebas unitarias. CI en verde tras el push.
- ❌ Sin probar en el móvil: el usuario está fuera de casa. Pendiente revisar los cinco diseños, el editor (sobre todo la memoria al guardar fotos de 50 MP) y el reproductor.

## 2026-12-19 — Primera migración real (Pixel 8 Pro → PC por Tailscale)
- Servidor instalado con `install-windows.ps1` en `%LOCALAPPDATA%\Programs\ExtraLife`, raíz `C:\ExtraLife\Archivo`.
- **Red**: el móvil estaba con 5G (Wi-Fi apagada) y la Wi-Fi del PC está como red **pública** en Windows, así que el cortafuegos bloquea ExtraLife en la LAN. Solución elegida: **Tailscale en el móvil** (100.99.225.113:8443 alcanzable).
- **Espacio**: C: tiene 466 GB con ~6–8 GB libres. El margen del 5 % (≈25 GB) bloqueaba todo; se ajustó `space.marginPercent = 0`, manteniendo la reserva mínima de 2 GB. Para la galería completa (25 518 elementos) hará falta más espacio o cambiar la raíz.
- Vinculación por QR correcta (vía Tailscale).
- Prueba: 3 elementos (5,3 MB) seleccionados a mano → vista previa con el espacio del PC → «Archivar» → app enviada al escritorio de inmediato → **las 3 llegaron en unos 14 s en segundo plano**. El SHA-256 coincide en el PC, el manifiesto y el original del móvil (byte a byte, con EXIF/GPS). La ruta de carpetas es la del móvil y se conservó la fecha de modificación. Notificación «Listo para liberar espacio» y tarjeta en la galería correctas.
- **Fallo encontrado y corregido**: el trabajo de transferencia iniciado por el usuario nunca arrancaba con Tailscale activo. El `NetworkRequest` por defecto exige `NOT_VPN` (y `NOT_BANDWIDTH_CONSTRAINED`), y la red del móvil con Tailscale es una VPN. Ahora se aceptan VPN, un trabajo con otra condición de red se reemplaza, y al abrir la app se reanudan las colas pendientes.
- Vinculación: se guarda con `commit()` (síncrono) y se registra cualquier error al leerla. Hubo una pérdida aparente de la vinculación durante las pruebas con toques simulados; tras reiniciar la app la vinculación carga bien y no se ha vuelto a reproducir.
- `install-windows.ps1` guardado con BOM UTF-8 (acentos correctos en PowerShell 5.1).
- **Liberar espacio** (hecho por el usuario, con la confirmación de Android): las 3 fotos fueron a la papelera; la galería las sigue mostrando como copia ligera con la marca del PC; «5,3 MB liberados».
- **Restaurar a la galería** de `PXL_20261218_193304214.jpg` con la app en segundo plano: volvió en ~8 s a `DCIM/Camera/` con el mismo nombre, el **mismo SHA-256** (`e128535e…`) y la fecha de modificación original (18 dic 20:33:13). No se duplica en la galería y vuelve al estado «verificada» (se puede liberar de nuevo). Notificación «Restauración completada».
- Pulido: plurales correctos («1 archivo», «1 foto») en tarjeta y notificaciones. El aviso «Galería: N elementos» ya solo aparece si hay elementos nuevos o si el escaneo lo pide el usuario.
- Pendiente: una migración grande (necesita espacio en el PC) y la recuperación tras desastre (reinstalar y adoptar el dispositivo).

## 2026-12-19 — Prueba en el Pixel 8 Pro (release)
- Instalada `app-release.apk` (R8). Arranca sin errores; galería con 25 518 elementos; visor y deslizar entre fotos correctos.
- **Fluidez medida** (`dumpsys gfxinfo`, 8 desplazamientos rápidos de la galería): 970 fotogramas, **0,72 % con tirones**, p50 5 ms, p90 11 ms, p95 12 ms.
- Corregido tras verlo en pantalla:
  - Cabeceras de mes en negro sobre el fondo oscuro → color de texto por defecto `onBackground` en el tema.
  - Vídeos sin miniatura → `ImageLoader` global de Coil con `VideoFrameDecoder` y cachés de memoria y disco.
  - Color secundario marrón en Ajustes (deslizador y chips) → violeta/ciruela de la marca.
  - «Archivar» sin PC: ahora con el baúl animado y el botón con degradado.
- Sin probar aún: vinculación real con el PC y una migración completa en segundo plano.

## 2026-12-19 — Rediseño visual e icono del baúl (rama `feature/galeria-y-segundo-plano`)

### Icono
- **Baúl artístico abierto**: madera anaranjada, herrajes y cerradura dorados, dos fotos que asoman, rayos de luz y destellos, sobre un degradado violeta medianoche → magenta con un halo cálido.
- Fuente en `docs/assets/icon.svg`. Icono adaptativo de Android en vectores (`ic_launcher_background` / `_foreground`) más una versión **monocroma** para los iconos temáticos de Android 13+.
- El mismo icono en el panel del PC (favicon y marca) y una versión simplificada para la bandeja del sistema.

### Lenguaje visual
- **Tema de marca** (`ui/theme/Theme.kt`): violeta, magenta y oro, sacados del icono. El modo oscuro es un «medianoche» muy profundo para lucir las fotos. Esquinas más redondeadas (18–34 dp), tipografía con más peso en los títulos y curvas de movimiento *emphasized* de Material 3.
- **Efectos** (`ui/components/Fx.kt`):
  - `ChestHero`: el baúl flota, el halo late y los destellos orbitan.
  - `AuroraBackground`: manchas de luz que derivan lentamente.
  - `GradientButton`: botón con degradado y escala al pulsar.
  - `FloatingNavBar`: barra flotante en píldora; la etiqueta del elegido se despliega con un muelle.
  - `TransferPill`: anillo giratorio mientras hay transferencias.
  - `GlowCard`: tarjeta con borde de degradado.
- **Transiciones**:
  - Entre pestañas: fundido con leve escala. Pantallas de detalle: suben desde abajo.
  - **Elemento compartido galería → visor**: la miniatura vuela y se expande a pantalla completa, y vuelve al cerrar.
  - **Galería**: cabecera grande que se pliega al desplazarte, aurora detrás, celdas redondeadas con escala al pulsar, selección con muelle (la celda se contrae y aparece el check), `animateItem` al reordenar y tarjetas contextuales que se despliegan.
  - **Visor**: deslizar hacia abajo para cerrar (la foto se encoge y el fondo se aclara), doble toque con zoom animado y controles que entran y salen deslizando.
  - **Bienvenida, sugerencia y vinculación**: aparición escalonada (baúl → texto → botón).
  - **Archivar**: contador animado del espacio liberado con texto en degradado.

### Rendimiento (objetivo: 60 fps o más; el Pixel 8 Pro va a 120 Hz)
- Las animaciones continuas solo tocan la capa gráfica o el dibujo (`graphicsLayer`, `drawBehind`, `Canvas`), sin recomponer.
- Claves estables y `contentType` en la cuadrícula; Coil pide miniaturas al tamaño de la celda.
- **Build release con R8 y reducción de recursos**: 4,2 MB frente a 63,6 MB de la debug. Además `profileinstaller` para los perfiles de arranque de Compose.
- ⚠️ La build **debug** de Compose es mucho más lenta por diseño. Para juzgar la fluidez hay que instalar `app-release.apk`.

### Verificado / pendiente
- Compilan `assembleDebug` y `assembleRelease`, y pasan las pruebas. El servidor compila y pasa sus pruebas.
- ❌ Sin probar en el dispositivo (el Pixel no está conectado). Pendiente revisar en pantalla las transiciones y la build release con R8.

## 2026-12-19 — App como galería normal y transferencias en segundo plano (rama `feature/galeria-y-segundo-plano`)

### Petición
1. Al abrir, la app debe ser una galería normal, no una configuración de copias.
2. Tras dar acceso a las fotos, sugerir conectar «la nube» (el PC): ahora, más tarde o no.
3. Las migraciones no deben cortarse: trabajo fiable en segundo plano.

### Cambios
- **Arranque**: la única pantalla previa pide el acceso a fotos y vídeos (y notificaciones). La galería es la pantalla inicial aunque no haya PC vinculado; antes se abría la pantalla de vincular.
- **Sugerencia del PC**: una hoja inferior con «Conectar ahora», «Más tarde» (no vuelve a aparecer en 3 días) y «No, gracias» (no vuelve a aparecer; se puede conectar desde Ajustes o con el botón discreto de la galería). Las decisiones se guardan en DataStore (`pcPromptNever`, `pcPromptLaterUntil`).
- **Permisos bajo demanda**: «Ubicación de fotos» y notificaciones se piden al conectar el PC, no al abrir la app. Archivar muestra un aviso si falta el permiso.
- **Visor a pantalla completa**: deslizar entre fotos, pellizcar o doble toque para ampliar, tocar para ocultar los controles, compartir, info, descargar original y restaurar. Los vídeos se abren con el reproductor del sistema.
- **La galería muestra siempre fotos y vídeos**. El ajuste «Incluir vídeos» solo afecta a lo que se archiva.
- **Transferencias en segundo plano**:
  - Android 14+ (el Pixel 8 Pro): las migraciones que inicia el usuario son **trabajos de transferencia iniciados por el usuario** (`JobInfo.setUserInitiated`, permiso `RUN_USER_INITIATED_JOBS`). Es el mecanismo oficial de Android para transferencias largas. No tiene el límite de 6 h de `dataSync` ni lo detiene el ahorro de batería. Lleva notificación visible con progreso y botón «Detener», se reprograma solo si se pierde la red y persiste tras un reinicio (`setPersisted`).
  - Automático y Android 11–13: WorkManager con servicio en primer plano `dataSync`, como antes.
  - `TransferRunner` común: mantiene la CPU (`PARTIAL_WAKE_LOCK`) y la Wi-Fi (`WifiLock`) despiertas durante la transferencia.
  - **La restauración también va en segundo plano**: nuevo estado `RESTORING` en una cola persistente. Antes se hacía en el `ViewModel` y se cortaba al cerrar la app.
  - Opción para pedir «sin restricciones de batería» (Ajustes → Funcionamiento en segundo plano, y aviso en Archivar).
- Todo es reanudable: subida desde los bytes confirmados por el PC y descarga con `Range` desde el `.part`.

### Verificado / pendiente
- Compila y pasan las pruebas unitarias.
- ❌ **No probado en el dispositivo**: el Pixel se desconectó del USB y el emulador local no arranca (WHPX falla en este Windows). Hay que probarlo en el móvil.

## 2026-12-19 — Fase 1 (MVP) y base de las fases 2–5

### Entorno detectado en el PC
- JDK 23, JBR 21 (Android Studio), Android SDK 34/36/37, Git, Node, Python 3.12.
- **Tailscale** instalado y conectado: `desktop-pdjkf95` (100.99.225.113, `desktop-pdjkf95.fable-denebola.ts.net`), además de los nodos Linux `horaculo` y `hub`.
- No hay Docker, Maven ni Gradle instalados: se usan los *wrappers* de Gradle.
- ⚠️ El disco **C: solo tenía ~12–14 GB libres**. ExtraLife bloquea los archivados que no caben (mínimo libre de 2 GB y margen del 5 %), pero conviene liberar espacio o cambiar el directorio raíz a un disco mayor.
- Las conversaciones anteriores del chat de Claude no son accesibles desde aquí, así que el entorno se dedujo inspeccionando el PC.

### Decisiones
| Decisión | Motivo |
|---|---|
| Gradle (no Maven) en los dos proyectos | Una sola herramienta y un único *wrapper*; Android lo exige |
| SQLite + JdbcTemplate (sin JPA) | No hay dialecto oficial de SQLite en Hibernate; las consultas son sencillas |
| Panel web local en lugar de JavaFX | Más ligero, igual de nativo con el estilo Fluent, sin módulos JavaFX en jpackage |
| Dos conectores: HTTPS 8443 (móvil) y HTTP 127.0.0.1:8080 (panel) | El panel nunca queda expuesto en la red ni por Funnel; el navegador no muestra avisos de certificado |
| Certificado autofirmado + *pinning* por QR | Sin CA ni dominio; protege frente a MITM incluso en redes ajenas |
| Manifiesto en `<carpeta>/.extralife/<archivo>.json` (oculta) | «Junto a la foto» sin ensuciar las carpetas en el Explorador |
| `minSdk 30` (Android 11) | Solicitudes de borrado y papelera de MediaStore, y `RELATIVE_PATH` |
| `ACCESS_MEDIA_LOCATION` obligatorio para archivar | Sin él Android elimina el GPS al leer y el original no sería idéntico |
| zxing-android-embedded para el QR | Sin Google Play Services; código abierto |
| Keystore de depuración en el repositorio | Las actualizaciones del APK se instalan encima, compiladas desde cualquier PC |

### Verificado
- Servidor: 9 pruebas (saneado de nombres de Windows; flujo completo de vincular → preflight → trozos → reanudar → 409 por offset → verificar → descargar → reconstruir índice; hash incorrecto → 422; sin espacio → bloqueo y 507).
- Android: compila (`assembleDebug`) y pasan 6 pruebas de reglas (umbral en días, semanas y meses; exclusiones; selección manual; rango de fechas; franja que cruza la medianoche).
- E2E contra `ExtraLife.exe` empaquetado: la huella TLS coincide con el QR, la subida por trozos se verifica y se escribe la foto con su manifiesto y su fecha de modificación original. Miniatura, `Range` y descarga íntegra verificadas.
- El panel se ha revisado en el navegador. Tailscale se detecta con sus direcciones LAN, Tailscale y MagicDNS.

### Pendiente / no verificado
- **La app no se ha probado aún en el Pixel 8 Pro real** ni en un emulador: solo está compilada y con pruebas unitarias. Lo primero es probar la fase 1 siguiendo `docs/INSTALACION.md §3`.
- Tailscale Funnel: el botón ejecuta `tailscale funnel --bg https+insecure://localhost:8443`. Activarlo requiere permitirlo antes en el panel de administración de tu tailnet. No se ha activado durante el desarrollo.
- Traducción inglesa parcial (lo que falta se muestra en español).

### Limitaciones reales conocidas
1. **DATE_ADDED** no se puede restaurar en Android: siempre queda la fecha de restauración. **DATE_MODIFIED** se intenta fijar; si Android lo impide, queda la fecha de restauración. Ambos valores originales siguen en el manifiesto, y la línea temporal usa DATE_TAKEN/EXIF, que sí son idénticos.
2. Las carpetas de otras apps (`Android/media/com.whatsapp/...`) no admiten escritura de terceros en Android 11+. Se restauran en `Pictures/<álbum>` y se avisa.
3. Las miniaturas que genera el PC solo cubren JPEG, PNG, GIF y BMP; HEIC y vídeo no tienen. Las miniaturas que crea el móvil al archivar sí cubren todo. Las del PC no aplican la orientación EXIF.
4. Android 15 limita los servicios `dataSync` a unas 6 h al día. Para archivar una galería enorme de una vez, déjala en primer plano o repártela en varios días.
5. Con acceso parcial a fotos (Android 14+), ExtraLife solo ve las fotos elegidas.
6. El instalador MSI necesita WiX. Por defecto se genera *app-image* más `install-windows.ps1`.
