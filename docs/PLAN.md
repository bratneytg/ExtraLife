# Plan por fases

Leyenda: ✅ implementado · 🟡 parcial · ⏳ pendiente

> Estado de las pruebas (2026-12-19): el servidor de PC está probado con pruebas automáticas y E2E contra el ejecutable.
> La app Android compila y pasa sus pruebas unitarias, pero **aún no se ha probado en el Pixel 8 Pro**: es el siguiente paso.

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
- ⏳ Indicador de latencia y de la ruta usada (directa o DERP)

## Fase 3 — Automatización
- ✅ WorkManager periódico (horas, diario, semanal), condiciones (Wi-Fi, cargando) y franjas horarias
- ✅ Notificaciones de estado y de «listo para liberar espacio»
- ✅ Límite de ancho de banda
- ✅ Arranque con Windows

## Fase 4 — Restauración y recuperación tras desastre
- ✅ Descargar el original (con `Range` y verificación de hash)
- ✅ Restaurar a la galería (carpeta, nombre, `DATE_TAKEN` y favorita)
- ✅ Reconstruir el índice desde los manifiestos (PC)
- ✅ Adoptar un dispositivo anterior tras reinstalar y restaurar todo, por carpetas o por rango de fechas, sin duplicados

## Fase 5 — Extras
- ✅ Contador de espacio liberado
- ✅ Línea temporal agrupada por mes con filtro por carpeta
- ✅ Verificación periódica de integridad (PC)
- ✅ Copia secundaria a disco externo o carpeta
- ✅ Exportación de registros (zip)
- ✅ Varios móviles
- ⏳ Instalador MSI (necesita WiX Toolset; hoy se genera *app-image* + script de instalación)
- ⏳ Búsqueda por texto y reconocimiento de caras (fuera de alcance)
