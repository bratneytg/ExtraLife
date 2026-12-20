# Plan por fases

Leyenda: ✅ implementado · 🟡 parcial · ⏳ pendiente

> Estado (2026-12-20, versión móvil 0.8.0 · PC 0.7.0): las dos partes compilan y pasan sus pruebas.
> Probado en el Pixel 8 Pro: vinculación, archivado, liberar, restaurar y conexión por cable USB (migración completa en curso).
> Pendiente de probar en el móvil: copias ligeras en la galería del sistema (0.6.0) y descarga del original a su carpeta (0.5.1).
> Pendiente de probar con datos reales: biblioteca de fotos del panel (0.7.0).

## Fase 1 — MVP en red local
- ✅ Servidor de PC: API `/api/v1`, SQLite + Flyway, TLS autofirmado con *pinning*, emparejamiento por QR, token por dispositivo
- ✅ Subidas por trozos, reanudables, idempotentes y verificadas con SHA-256
- ✅ Estructura de carpetas por dispositivo que replica el móvil, con saneado de nombres para Windows y manifiestos JSON
- ✅ Comprobación de espacio obligatoria (preflight + en cada subida)
- ✅ Panel web local (estilo Windows 11, modo claro y oscuro) e icono en la bandeja
- ✅ App Android: permisos modernos (Android 14 parcial, `ACCESS_MEDIA_LOCATION`), escaneo de MediaStore, reglas (umbral, modos, exclusiones), vista previa, subida, miniaturas, liberar espacio con papelera o borrado del sistema

## Fase 2 — Acceso remoto
- ✅ Varios *endpoints* (LAN, Tailscale, MagicDNS, Funnel) con selección automática
- ✅ Activar y desactivar Tailscale Funnel desde el panel del PC
- ✅ Conexión por **cable USB** (`adb reverse`), sin Wi-Fi ni datos móviles
- ✅ Datos móviles configurables (manual y automático)
- 🟡 Ruta usada visible en la app (usb, lan, tailscale…); ⏳ latencia y directa/DERP

## Fase 3 — Automatización
- ✅ WorkManager periódico (horas, diario, semanal), condiciones (Wi-Fi, cargando) y franjas horarias
- ✅ Notificaciones de estado y de «listo para liberar espacio»
- ✅ Límite de ancho de banda
- ✅ Pausar y reanudar transferencias sin perder la cola
- ✅ Arranque con Windows

## Fase 4 — Restauración y recuperación tras desastre
- ✅ Descargar el original (con `Range` y verificación de hash)
- ✅ Restaurar a la galería (carpeta, nombre, `DATE_TAKEN` y favorita); carpeta exacta también para WhatsApp/Descargas con «Acceso a todos los archivos»
- ✅ Reconstruir el índice desde los manifiestos (PC)
- ✅ Adoptar un dispositivo anterior tras reinstalar y restaurar todo, por carpetas o por rango de fechas, sin duplicados

## Fase 5 — Extras
- ✅ Contador de espacio liberado
- ✅ Línea temporal agrupada por mes con filtro por carpeta
- ✅ Verificación periódica de integridad (PC)
- ✅ Copia secundaria a disco externo o carpeta
- ✅ Exportación de registros (zip)
- ✅ Varios móviles
- ✅ Instalador `.exe` de un solo archivo (IExpress) y ventana propia del panel
- ✅ Biblioteca de fotos en el panel del PC: buscar, filtrar, ordenar, abrir, editar copia, exportar, eliminar
- ✅ Espacio que ocupan las copias (panel del PC)
- ✅ Copias ligeras visibles en la galería del sistema (Android)
- ✅ Cinco diseños de interfaz, reproductor de vídeo y editor de fotos (Android)
- ✅ Copia ligera en vídeo reducido y editor de vídeo (Android)
- ⏳ Instalador MSI (opcional, necesita WiX Toolset)
- ⏳ Búsqueda por texto y reconocimiento de caras (fuera de alcance)
