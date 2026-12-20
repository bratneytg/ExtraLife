# Compilar, instalar y probar

## Requisitos (ya presentes en tu PC)
- JDK 21 o superior: tienes **JDK 23** (`C:\Program Files\Java\jdk-23`) y **JBR 21** de Android Studio (`%USERPROFILE%\.jdks\jbr-21.0.11`).
- **Android SDK** (`%LOCALAPPDATA%\Android\Sdk`) con la plataforma 36. Ya lo tienes, junto con Android Studio.
- No hace falta instalar Gradle ni Maven: cada proyecto incluye `gradlew.bat`.
- **Tailscale** ya instalado y conectado en el PC (`desktop-pdjkf95`).

## 1. Servidor de PC

### Instalador de un solo archivo (recomendado)

```powershell
cd pc
$env:JAVA_HOME = "C:\Program Files\Java\jdk-23"
.\gradlew.bat build jpackage
powershell -ExecutionPolicy Bypass -File .\build-installer.ps1
```

Genera `pc\build\installer\ExtraLife-Setup-<versión>.exe` (unos 106 MB, incluye Java). Se crea con **IExpress**, que viene con Windows, así que no hace falta WiX ni Inno Setup. Al ejecutarlo:
- instala para tu usuario, sin pedir administrador, en `%LOCALAPPDATA%\Programs\ExtraLife`;
- crea accesos directos en el escritorio y en el menú Inicio, y lo registra en **Configuración → Aplicaciones**, desde donde se desinstala;
- al actualizar, cierra la versión anterior; los datos, la vinculación y las fotos **se conservan**.

`ExtraLife.exe` abre el panel en **su propia ventana**, sin pestañas ni barra de direcciones (modo aplicación de Edge, o de Chrome si no hay Edge). Si ya está en marcha, volver a abrirlo solo muestra la ventana.

### Instalación manual (desarrollo)

```powershell
cd pc
$env:JAVA_HOME = "C:\Program Files\Java\jdk-23"
.\gradlew.bat build          # compila y ejecuta las pruebas
.\gradlew.bat jpackage       # genera build\jpackage\ExtraLife\ExtraLife.exe (incluye Java)
powershell -ExecutionPolicy Bypass -File .\install-windows.ps1
```

- Se instala en `%LOCALAPPDATA%\Programs\ExtraLife` y crea un acceso directo en el menú Inicio.
- Al arrancar aparece el icono en la bandeja y se abre el panel en `http://127.0.0.1:8080`.
- **Cortafuegos**: la primera vez, Windows pregunta si permite el acceso. Marca **Redes privadas**. Es el puerto 8443 que usa el móvil.
- **Datos de la aplicación**: `%LOCALAPPDATA%\ExtraLife` (base de datos, certificado y registros). Las fotos van al directorio raíz, por defecto `C:\ExtraLife\Archivo`, que se cambia en Ajustes.
- Sin instalar: `java -jar build\libs\extralife-server.jar`.
- **MSI**: instala [WiX Toolset 3](https://wixtoolset.org/) (gratuito) y ejecuta `.\gradlew.bat jpackage -PinstallerType=msi`.

Prueba rápida:

```powershell
curl.exe -k https://127.0.0.1:8443/api/v1/ping
```

La documentación de la API está en `http://127.0.0.1:8080/swagger-ui.html`.

## 1 bis. Conexión por cable USB (sin Wi-Fi ni datos)

1. En el móvil: activa las **Opciones para desarrolladores** y, dentro, la **Depuración USB**.
2. En el PC hace falta `adb.exe` (Android SDK Platform-Tools). ExtraLife lo busca en el SDK de Android (`%LOCALAPPDATA%\Android\Sdk\platform-tools`), en `ANDROID_HOME`, en `C:\platform-tools`, junto a la aplicación y en el `PATH`. También se puede indicar la ruta en el panel → **Cable USB**.
3. Conecta el cable y acepta en el móvil «¿Permitir depuración USB?».
4. ExtraLife del PC ejecuta cada 4 s `adb reverse tcp:8443 tcp:8443` para cada móvil autorizado. El panel → **Cable USB** muestra el estado.
5. En la app del móvil: Ajustes → Conexión con el PC → **Cable USB** (o **Automática**, que prueba el cable primero).

El tráfico va por `https://127.0.0.1:8443` en el móvil, con la misma huella de certificado fijada, así que sigue cifrado. No usa ninguna red: ni consume datos móviles ni necesita Wi-Fi. Con «Cable USB», si se desconecta el cable la transferencia espera y se reanuda sola al volver a conectarlo. Gnirehtet no hace falta, y no puede estar activo a la vez que Tailscale (Android solo admite una VPN).

## 2. App Android (Pixel 8 Pro)

```powershell
cd android
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\jbr-21.0.11"
.\gradlew.bat assembleDebug testDebugUnitTest
```

Para instalarla (usa la **release**: es la fluida, a 60/120 fps; la debug es lenta por diseño):
1. En el móvil activa **Opciones de desarrollador → Depuración USB** (o depuración inalámbrica).
2. Compila con `.\gradlew.bat assembleRelease` y ejecuta `adb install -r app\build\outputs\apk\release\app-release.apk`.
3. También puedes copiar el APK al móvil e instalarlo a mano, permitiendo «instalar apps desconocidas».

El APK va firmado con `app/debug.keystore`, incluido en el repositorio. Así las actualizaciones se instalan encima sin perder la vinculación, compiles donde compiles.

## 3. Probar la fase 1 (red local)

1. En el PC: **Vincular móvil → Generar código QR**.
2. En el móvil: abre ExtraLife y concede los permisos de **galería** (todas las fotos) y **ubicación de fotos**. Después pulsa **Escanear código QR**.
3. La pestaña **Recuperar** se abre sola. La primera vez no hay nada que recuperar: ve a **Galería**.
4. Pestaña **Archivar → Toda la galería → Vista previa**. Verás N fotos, X MB y el espacio libre del PC. Si no cabe, el botón queda desactivado.
5. Pulsa **Archivar**. La notificación muestra el progreso y en el PC aparecen las fotos en `C:\ExtraLife\Archivo\<móvil>\DCIM\Camera`.
6. Cuando termine, pulsa **Liberar espacio**. Android pide confirmación y los originales van a la papelera.
7. Abre una foto liberada → **Descargar original** o **Restaurar a la galería**.

## 4. Acceso remoto (fase 2)

- **Recomendado**: instala **Tailscale** en el móvil con la misma cuenta y genera un QR nuevo. Incluirá `100.99.225.113` y `desktop-pdjkf95.fable-denebola.ts.net`. El móvil usa la red local en casa y Tailscale fuera, de forma automática.
- **Sin app en el móvil**: en el panel, **Acceso remoto → Activar Funnel**. Requisitos, una sola vez, en el panel de administración de Tailscale: activar HTTPS y añadir el atributo `funnel` a tu política. Después genera un QR nuevo. También puedes pegar la URL de Funnel en el móvil, en **Ajustes → Avanzados → URL adicional**.

## 5. Recuperación tras desastre

1. Instala el servidor apuntando su directorio raíz al archivo existente. El índice se reconstruye solo desde los manifiestos. También puedes forzarlo en **Integridad y copia → Reconstruir índice**.
2. Instala la app, vincúlala y, en **Recuperar**, pulsa **Es este móvil** sobre el dispositivo anterior.
3. Elige **Todo**, **Carpetas** o **Fechas** y pulsa **Preparar restauración**. Verás cuántas fotos se restauran, cuántas se omiten por estar ya en el móvil y el espacio necesario.
