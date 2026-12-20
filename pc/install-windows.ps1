# Instala ExtraLife Server para el usuario actual (sin permisos de administrador).
# Uso (desde la carpeta pc, tras .\gradlew.bat jpackage):
#   powershell -ExecutionPolicy Bypass -File .\install-windows.ps1
param(
    [string]$Source = "$PSScriptRoot\build\jpackage\ExtraLife",
    [string]$Target = "$env:LOCALAPPDATA\Programs\ExtraLife"
)
$ErrorActionPreference = "Stop"
if (-not (Test-Path "$Source\ExtraLife.exe")) {
    throw "No se encuentra $Source\ExtraLife.exe. Ejecuta antes: .\gradlew.bat jpackage"
}
$running = Get-Process ExtraLife -ErrorAction SilentlyContinue | Where-Object { $_.Path -like "$Target*" }
if ($running) {
    $running | Stop-Process -Force
    $running | Wait-Process -Timeout 20 -ErrorAction SilentlyContinue
    Start-Sleep -Seconds 1   # Windows tarda un instante en soltar los ficheros
}
if (Test-Path $Target) { Remove-Item -Recurse -Force $Target }
New-Item -ItemType Directory -Force $Target | Out-Null
Copy-Item -Recurse "$Source\*" $Target

$shell = New-Object -ComObject WScript.Shell
$menu = [Environment]::GetFolderPath("Programs")
$lnk = $shell.CreateShortcut("$menu\ExtraLife.lnk")
$lnk.TargetPath = "$Target\ExtraLife.exe"
$lnk.WorkingDirectory = $Target
$lnk.Description = "ExtraLife - archivo de fotos del móvil"
$lnk.Save()

Write-Host "ExtraLife instalado en $Target"
Write-Host "Acceso directo creado en el menú Inicio. El arranque con Windows se activa desde Ajustes en el panel."
Write-Host "La primera vez, Windows preguntará por el cortafuegos: permite el acceso en redes PRIVADAS (puerto 8443)."
Start-Process "$Target\ExtraLife.exe"
