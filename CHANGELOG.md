# Changelog

## 0.11.0 (App Android) — 2027-01-01
- **Eliminar** fotos y vídeos desde el visor y desde la selección múltiple: pregunta si moverlos a la papelera o borrarlos definitivamente. La copia del PC nunca se borra
- Lo que solo está en el PC se puede quitar del móvil (su copia ligera) si el PC confirma que conserva el original
- **Compartir** varias fotos y vídeos a la vez desde la selección múltiple
- Visor: los botones tienen el mismo aspecto pero responden en toda su columna, y tocar entre ellos ya no esconde los controles
- Eliminar un archivo que estaba en cola para subir ya no detiene el resto de la cola

## 0.10.0 (App Android) · 0.11.0 (PC) — 2026-12-27
- **Fotos por personas**: el PC detecta los rostros, los agrupa por persona y tú les pones nombre una vez. Todo se analiza en el PC (YuNet + SFace, ONNX Runtime); no se envía nada a internet. Está desactivado hasta que pulsas «Activar» (descarga única de 39 MB, verificada con SHA-256)
- PC, sección **Personas**: grupos con nombre y sin nombre, unir, ocultar, sugerencias («¿También es…?»), fotos de dos personas juntas, «No es esta persona», quién sale en cada foto con recuadro y corrección en el visor, elegir portada, pausar y borrar todos los datos. Filtro por persona en Archivo
- App: pantalla **Personas** (botón en la galería) con las fotos de cada una, poner o cambiar el nombre, y fila de personas en el buscador
- **Buscador**: acepta nombres, solos o con contenido («Bratney», «Bratney y Ana», «Bratney en la playa»)
- Los nombres se guardan también en el manifiesto de cada foto (`people`), así que se recuperan si se pierde la base de datos. Los originales no se modifican
- Panel: cambiar un filtro mientras se cargaba la página anterior ya no deja la cuadrícula parada

## 0.10.1 (PC) — 2026-12-21
- Reels: mientras se monta un reel el panel solo actualiza el progreso; antes recargaba la página cada 2 s y borraba la clave de IA que estuvieras escribiendo, así que nunca se guardaba. El interruptor «Guion con IA» ya no está bloqueado: si la clave está escrita la guarda, y si no, lleva al campo. Intro en la clave también guarda

## 0.10.0 (PC) — 2026-12-21
- **Reels del año** (panel → Reels): vídeo vertical 1080×1920 de 15, 30, 60 o 90 s con lo mejor del año, montado en el PC con ffmpeg (empaquetado). Prioriza fragmentos de vídeo, favoritos, personas y variedad de días y escenas (CLIP local); descarta capturas y documentos; tarjetas de título, estación y cierre generadas en el PC; fotos con zoom suave sobre fondo desenfocado; música opcional
- Indicación opcional («momentos con amigos y viajes») que orienta la selección en local
- **Guion con IA opcional** (Claude, clave guardada solo en el PC): recibe una línea corta por momento (mes, foto/vídeo, favorito, 2 escenas), nunca imágenes; devuelve título, selección y hasta 4 rótulos. Muestra los tokens gastados

## 0.9.0 (App Android) · 0.9.0 (PC) — 2026-12-21
- **Buscador por contenido**: escribe «luna», «playa», «perro»… y el PC devuelve las fotos donde aparece. El análisis se hace en el PC con CLIP (modelo de visión + modelo de texto multilingüe, ONNX Runtime, sin conexión); el móvil solo envía el texto y muestra las copias ligeras que ya tiene
- PC: indexado en segundo plano (miniatura de 512 px → vector de 512), vectores en `%LOCALAPPDATA%\ExtraLife\search`, modelos en `%LOCALAPPDATA%\ExtraLife\models\clip`. Endpoints `GET /api/v1/search`, `GET /admin/api/search`, `GET /admin/api/search/status`
- App: botón de búsqueda en la galería, sugerencias, progreso del análisis y visor que pasa entre resultados

## 0.8.4 (App Android) — 2026-12-20
- **Deslizador por fechas** en el borde derecho de la galería, como el de Google Fotos: aparece al desplazarse, al arrastrarlo muestra el mes y año, marca los años en la pista y vibra al cambiar de mes
- **Ultra HDR** (Android 14+): las fotos HDR del Pixel se ven en el visor con su mapa de ganancia y la pantalla en modo HDR (luces y cielos más brillantes). Botón «HDR» en el visor y ajuste en Aspecto
- El editor **conserva el Ultra HDR** al guardar (el mapa de ganancia sigue el giro y el recorte), así la foto editada se ve igual de bien al subirla a Instagram

## 0.8.3 (App Android) · PC 0.8.0 — 2026-12-20
- **Seguro antes de liberar espacio**: el móvil pide al PC (`POST /api/v1/assets/check`) que confirme que cada archivo sigue en su disco con el tamaño correcto. Los que falten no se borran del móvil y vuelven a subirse; sin conexión con el PC no se libera nada

## 0.8.2 (App Android) · 0.8.0 (PC) — 2026-12-20
### App Android
- Los vídeos que solo están en el PC se reproducen **directamente desde el PC** (streaming por la misma conexión cifrada) si aún no tienen vídeo reducido; con vídeo reducido se reproduce ese, sin conexión
- Los vídeos reducidos que faltan se crean solos al abrir la app
- El reproductor ya no se solapa con la barra superior ni con la de opciones
- **Icono nuevo**, más sencillo y plano: baúl de cuatro bloques de color con el cierre en el centro, sobre fondo blanco
### PC
- **Miniaturas de vídeo** en la biblioteca: el panel captura un fotograma con el navegador la primera vez y lo guarda en el PC
- Si un vídeo no se puede reproducir en el panel, se ofrece abrirlo con la aplicación de Windows
- Un archivo que faltaba en el disco ya no se da por «ya guardado»: si el móvil lo vuelve a enviar, se recibe de nuevo
- Mismo icono nuevo en el panel, la bandeja y el `.exe`

## 0.8.1 — 2026-12-20 (App Android)
- La subida ya no espera a crear el vídeo reducido (se atascaba minutos con algunos vídeos de WhatsApp): se crea aparte (`PreviewWorker`), con límite de tiempo por vídeo; los vídeos ya pequeños se copian sin recodificar. Los originales nunca se tocan

## 0.8.0 — 2026-12-20 (App Android)
- **Copia ligera en vídeo**: al archivar un vídeo se guarda en el móvil una versión reducida (MP4 H.264/AAC por hardware; 480p por defecto, o 360p o 720p, o solo fotograma). El original sigue en el PC y se recupera con «Descargar original»
- Los vídeos ya liberados pueden tener también su versión reducida: Ajustes → Copia ligera → «Crear vídeos reducidos de los ya liberados». Se descarga cada original verificado del PC, se reduce y se borra la descarga
- En Google Fotos y la galería del sistema, los vídeos liberados aparecen como **vídeo** (`Pictures/ExtraLife/<álbum>/<nombre>.mp4`), no como fotograma
- Visor de vídeos con las mismas opciones que las fotos:
  - reproducir la versión reducida sin conexión;
  - conmutar Original / Reducida (si cambias mientras se reproduce, sigue con la versión elegida);
  - información: duración, tamaño y resolución del vídeo reducido y % del original;
  - compartir la versión que se está viendo;
  - copia en el PC y descargar el original
- **Editor de vídeo**: recortar inicio y final, girar 90°, quitar el sonido y bajar la resolución (1080p, 720p, 480p). Guarda una copia «_editado.mp4» junto al original
- Copias ligeras de fotos con el tamaño configurado de verdad (1024 px por defecto), decodificadas desde el original. Antes se usaba la miniatura del sistema (~512 px)
- Base de datos v3 (columna `previewPath`)

## 0.7.7 — 2026-12-20 (App Android)
- **Migración 13× más rápida** (0,3 → 4 archivos/s; 27 → 416 MB/min por cable):
  - las consultas en vivo ya no bloquean las escrituras de la subida;
  - la galería, los contadores y las carpetas se releen como mucho cada 1,5–3 s, y solo con la app en pantalla;
  - la consulta de copias para la galería del sistema lee solo los elementos que pueden necesitarla;
  - 3 subidas a la vez.
- El límite de ancho de banda se aplica por subida (con 3 a la vez, el total puede ser hasta el triple)

## 0.7.5 — 2026-12-20 (App Android)
- «Copia en el PC» de una foto durante una migración grande: si la migración está en marcha, esa foto **pasa la primera** de la cola; si está **en pausa**, se sube sola, sin reanudar el resto

## 0.7.4 — 2026-12-20 (App Android)
- Copias ligeras en la galería del teléfono: se recodifican con EXIF estándar (orientación 1, sin las etiquetas LONG que añade Android) para que Google Fotos no muestre su miniatura en negro. Las copias ya publicadas se regeneran una vez al abrir la app

## 0.7.3 — 2026-12-20 (App Android)
- Arreglado el aviso «Couldn't read row … from CursorWindow» durante migraciones grandes: las lecturas de listas largas del índice se hacen en una transacción

## 0.7.2 — 2026-12-20 (App Android)
- **Pausar y reanudar** las transferencias sin perder la cola: botón en la píldora «Transfiriendo», acción «Pausar» en la notificación de progreso, aviso con «Reanudar» mientras está en pausa e interruptor en Ajustes → Transferencias. El archivo a medias sigue desde el último trozo confirmado
- **Liberar espacio**: elegir en la misma pantalla entre «Mover a la papelera» y «Eliminar definitivamente»

## 0.7.1 — 2026-12-20 (App Android)
- Liberar espacio por tandas de 1000 (Android limita a 2000 URI por solicitud y la app se cerraba con selecciones grandes); una confirmación del sistema por tanda, con progreso, y aviso en lugar de cierre si Android rechaza la solicitud

## 0.7.0 — 2026-12-20 (PC)
- **Archivo** pasa a ser una biblioteca completa: búsqueda por nombre o carpeta; filtros por dispositivo, carpeta, tipo (fotos o vídeos) y favoritas; orden por fecha de captura, fecha de archivado, nombre, tamaño, carpeta o tipo (ascendente o descendente), con cabeceras por mes o carpeta; tamaño de miniatura ajustable y carga continua al desplazarse.
- Selección múltiple (casilla, Ctrl+clic, Mayús+clic para rangos, Ctrl+A, seleccionar todo lo filtrado) y acciones en bloque: favorita, exportar y eliminar.
- Menú contextual y visor a pantalla completa con datos (fecha, carpeta del móvil, dispositivo, tamaño, dimensiones, verificación, SHA-256, ruta) y teclas (← → F E Supr Esc). Doble clic abre con la aplicación de Windows.
- **Abrir** con la aplicación predeterminada, **mostrar en la carpeta**, **copiar la ruta**.
- **Editar** en el panel (girar, voltear, recortes centrados, brillo, contraste, saturación y calidez) o **con otra aplicación**; siempre sobre una copia en `Imágenes\ExtraLife ediciones`, sin tocar el original archivado.
- **Exportar** copias de los originales (con sus fechas) a una carpeta.
- **Eliminar** a la Papelera de reciclaje de Windows junto con su manifiesto (se deshace restaurando desde la Papelera y «Reconstruir índice»).
- Miniaturas del PC con la orientación EXIF aplicada (también las que recibe el móvil al recuperar).
- API del panel: `/admin/api/library` (listado con filtros y orden, detalles, miniatura, abrir, mostrar, editar, favoritas, exportar, eliminar).

## 0.6.0 — 2026-12-20
### PC
- **Espacio de las copias de seguridad** en Inicio: cuánto ocupan en disco el archivo principal (fotos, vídeos, manifiestos), la caché de miniaturas y la copia secundaria, con barra por tipo sobre el disco y botón «Recalcular». Se calcula en segundo plano (cada 15 min, al abrir el panel si tiene más de 10 min y al terminar una copia secundaria). En «Integridad y copia» se ve lo que ocupa la copia secundaria y el espacio de su disco, con aviso si está en el mismo disco que el archivo.
- API: `GET /admin/api/storage` y `POST /admin/api/storage/refresh`; `/admin/api/status` incluye `storage`.
### App Android
- **Copias ligeras en la galería del teléfono**: las fotos liberadas (y las que solo están en el PC) aparecen en Google Fotos y la galería del sistema, en `Pictures/ExtraLife/<álbum>/`, con su fecha de captura en el EXIF. Al restaurar el original la copia se quita sola; si el usuario la borra desde otra galería no se vuelve a crear. Ajuste en Copia ligera → «Mostrar en la galería del teléfono» (activado por defecto).
- ExtraLife ignora esa carpeta al escanear, para no archivar sus propias copias.
- Base de datos v2 (columna `galleryCopyId`, con migración).

## 0.5.1 — 2026-12-20
- «Descargar original» (visor) ya no lo deja en la caché privada de la app: lo devuelve a la galería en su carpeta original, con su nombre y fechas, y aparece en todas las galerías del móvil
- Con «Acceso a todos los archivos» (opcional, Ajustes → Liberar y restaurar) cada foto vuelve a su carpeta exacta, también WhatsApp o Descargas, conservando la fecha de modificación; sin él, esas carpetas van a Pictures/<álbum> y se avisa
- La restauración masiva (Recuperar) usa la misma lógica

## 0.5.0 — 2026-12-20
### App Android
- Conexión por **cable USB**: nuevo modo «Cable USB» (y «Automática» prueba el cable primero). Va por `adb reverse` sin usar Wi-Fi ni datos, con la misma huella fijada. La transferencia no exige red en ese modo, y la vinculación también puede hacerse por cable.
- **Ajustes** reorganizados en apartados desplegables (uno abierto a la vez), cada uno con un resumen de su estado: Conexión, Datos móviles, Apariencia, Reglas, Archivado automático, Copia ligera, Liberar espacio, Transferencias y Sistema
- Revisión de opciones: el alcance «Fechas» del archivado automático no tenía forma de elegir las fechas (ahora hay selector); la versión en «Acerca de» estaba fija en 0.1.0; las rutas se muestran con nombre legible
### PC
- **Instalador `.exe`** de un solo archivo (IExpress): accesos directos, desinstalación desde Configuración y conserva los datos al actualizar
- El panel se abre en **ventana propia** (modo aplicación de Edge o Chrome) con icono del baúl; una segunda ejecución solo muestra la ventana
- **Cable USB**: detecta móviles por adb y abre el túnel solo; página nueva en el panel y tarjeta en Inicio
- Panel: iconos en la navegación (también en ventana estrecha), Ajustes en grupos desplegables, interruptor para pausar la recepción y sin caché de versiones viejas
- Menú de la bandeja con Archivo y Cable USB

## 0.4.0 — 2026-12-19
- Cinco diseños a elegir: Nítido (estilo iPhone, predeterminado), Papel, Grafito, Terminal y Aurora; modo claro/oscuro
- Datos móviles configurables (manual y automático)
- Galería: Cámara primero, luego Todas y los demás álbumes
- Visor: conmutar original/reducida, tamaños de ambas versiones en la info, reproductor de vídeo integrado
- Editor de fotos: ajustes de luz y color, Auto, filtros, recorte con proporciones, giro, volteo y enderezado; guarda una copia con EXIF

## 0.3.0 — 2026-12-19
- Icono nuevo: baúl artístico abierto con fotos, luz y destellos (adaptativo, monocromo, panel del PC y bandeja)
- Rediseño visual: tema de marca violeta/magenta/oro, modo oscuro «medianoche», formas más redondeadas
- Transiciones: elemento compartido galería → visor, fundidos con escala entre pestañas, detalle desde abajo
- Efectos: baúl animado, fondo aurora, barra de navegación flotante, píldora de transferencia, tarjetas con brillo, contador animado
- Visor: deslizar hacia abajo para cerrar, zoom animado, controles animados
- Build release optimizada (R8, reducción de recursos, perfiles de arranque): 4,2 MB

## 0.2.0 — 2026-12-19
### App Android
- Se abre como una galería normal (fotos y vídeos), con visor a pantalla completa (deslizar, zoom, compartir, info)
- Sugerencia de conectar el PC tras dar acceso a las fotos: ahora, más tarde o no
- Permisos de ubicación de fotos y notificaciones solo al conectar el PC
- Transferencias en segundo plano robustas: trabajos de transferencia iniciados por el usuario (Android 14+), wake/Wi-Fi locks, reanudación automática, botón «Detener», persistencia tras reinicio
- La restauración también funciona en segundo plano (cola persistente)
- Opción «sin restricciones de batería»

## 0.1.0 — 2026-12-19
### Servidor de PC
- API `/api/v1` con OpenAPI: ping, emparejamiento, info, preflight, subidas por trozos (inicio/reanudación, trozos con hash, completar con SHA-256), índice, carpetas, consulta por hash, descarga con Range, manifiesto, miniatura y recuperación (dispositivos, adoptar)
- SQLite + Flyway; TLS autofirmado con pinning; token por dispositivo; panel solo en 127.0.0.1
- Archivo por dispositivo que replica las carpetas del móvil; saneado de nombres de Windows, colisiones y duplicados; manifiestos JSON; fechas del archivo
- Comprobación de espacio obligatoria (preflight, inicio y cada trozo)
- Reconstrucción del índice desde manifiestos; verificación de integridad periódica; copia secundaria incremental
- Tailscale (detección) y Funnel (activar/desactivar); arranque con Windows; bandeja; exportación de registros
- Panel web estilo Windows 11 con modo claro/oscuro y textos preparados para varios idiomas
- Empaquetado con jpackage + script de instalación por usuario

### App Android
- Permisos modernos: galería completa/parcial (Android 14), ubicación de fotos, notificaciones, cámara para el QR
- Escaneo de MediaStore con índice Room; línea temporal por meses y filtro por carpeta; selección múltiple
- Reglas: umbral en días/semanas/meses (por defecto 1 mes), galería completa / selección / rango de fechas, exclusiones (carpetas, favoritas, vídeos)
- Vista previa con espacio del PC; subida reanudable con hash por trozo; límite de ancho de banda
- Copia ligera configurable; liberar espacio con papelera o borrado del sistema solo tras la verificación
- Descargar original (verificado) y restaurar a la galería (carpeta, nombre, fecha de captura)
- WorkManager: escaneo periódico, Wi-Fi/cargando, franja horaria, «Escanear ahora», notificaciones
- Conexión automática LAN → Tailscale → Funnel, más una URL adicional
- Recuperación tras desastre: adoptar el dispositivo anterior y restaurar todo, por carpetas o por fechas, sin duplicados
