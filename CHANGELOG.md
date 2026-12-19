# Changelog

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
