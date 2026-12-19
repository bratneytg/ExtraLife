# Bitácora de desarrollo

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
