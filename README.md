# ExtraLife

Archiva las fotos (y vídeos) de tu móvil Android en tu PC con Windows, **sin ninguna nube**.
El móvil se queda con una copia ligera para navegar rápido y recupera el original cuando quieras.
Además, el archivo del PC se describe a sí mismo y basta para recuperarlo todo si pierdes el móvil.

| | |
|---|---|
| 📱 **App Android** (`android/`) | Kotlin · Jetpack Compose · Room · WorkManager · galería con 5 diseños, visor con reproductor de vídeo, editor de fotos |
| 💻 **Servidor de PC** (`pc/`) | Java 21 · Spring Boot 3 · SQLite + Flyway · panel en ventana propia (biblioteca de fotos, espacio, cable USB) · bandeja · instalador `.exe` |
| 🔒 **Conexión** | HTTPS con certificado fijado por QR · token por dispositivo · **cable USB** (sin red) · Tailscale (funciona con DS-Lite) · Funnel opcional |

Documentación:
- [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md): diagrama, modelo de datos, API, carpetas y manifiestos, sincronización, seguridad y conectividad
- [docs/INSTALACION.md](docs/INSTALACION.md): compilar, instalar y probar cada parte
- [docs/PLAN.md](docs/PLAN.md): fases y estado
- [docs/BITACORA.md](docs/BITACORA.md): registro de lo hecho, decisiones y limitaciones conocidas
- [CHANGELOG.md](CHANGELOG.md): cambios por versión

## Inicio rápido

```powershell
# PC: compilar, probar, empaquetar y crear el instalador (necesita un JDK 21 o superior)
cd pc
.\gradlew.bat build jpackage
powershell -ExecutionPolicy Bypass -File .\build-installer.ps1   # → build\installer\ExtraLife-Setup-<versión>.exe

# Android: compilar el APK (necesita el SDK de Android; JDK 17 o superior)
cd ..\android
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Después, en el PC abre **Vincular móvil → Generar código QR** y escanéalo desde la app.

## Garantías principales

- El original se guarda **byte a byte**, con el EXIF intacto (fecha, cámara, GPS, orientación). El PC verifica el SHA-256 antes de confirmarlo.
- En el móvil solo se borra lo que el PC ha verificado, con la **confirmación de Android** (papelera o borrado).
- Antes de archivar se **comprueba siempre el espacio** del PC. Si no cabe la selección más un margen de seguridad, no se permite empezar. Al restaurar se comprueba el espacio del móvil.
- Carpetas idénticas a las del teléfono, separadas por dispositivo, con un manifiesto JSON junto a cada foto.
