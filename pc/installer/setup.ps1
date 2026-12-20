# Instalador de ExtraLife para Windows (lo ejecuta ExtraLife-Setup.exe; no necesita permisos de administrador).
# Copia la aplicación a %LOCALAPPDATA%\Programs\ExtraLife, crea los accesos directos y la abre.
# Los datos (base de datos, certificado, registros) y las fotos archivadas NO se tocan al actualizar.
$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.IO.Compression.FileSystem

$Target = "$env:LOCALAPPDATA\Programs\ExtraLife"
$Zip = Join-Path $PSScriptRoot "ExtraLife.zip"

try {
    # Cerrar una versión anterior en marcha
    $running = Get-Process ExtraLife -ErrorAction SilentlyContinue | Where-Object { $_.Path -like "$Target*" }
    if ($running) {
        $running | Stop-Process -Force
        $running | Wait-Process -Timeout 20 -ErrorAction SilentlyContinue
        Start-Sleep -Seconds 1
    }
    if (Test-Path $Target) {
        for ($i = 0; $i -lt 5; $i++) {
            try { Remove-Item -Recurse -Force $Target; break } catch { Start-Sleep -Seconds 2 }
        }
    }
    New-Item -ItemType Directory -Force $Target | Out-Null
    [System.IO.Compression.ZipFile]::ExtractToDirectory($Zip, $Target)

    $shell = New-Object -ComObject WScript.Shell
    foreach ($dir in @([Environment]::GetFolderPath("Programs"), [Environment]::GetFolderPath("Desktop"))) {
        $lnk = $shell.CreateShortcut("$dir\ExtraLife.lnk")
        $lnk.TargetPath = "$Target\ExtraLife.exe"
        $lnk.WorkingDirectory = $Target
        $lnk.IconLocation = "$Target\ExtraLife.exe,0"
        $lnk.Description = "ExtraLife - archivo de fotos del móvil en tu PC"
        $lnk.Save()
    }

    # Desinstalador (Configuración → Aplicaciones). Solo quita el programa: tus fotos y datos se conservan.
    $uninstall = "$Target\desinstalar.ps1"
    @"
`$ErrorActionPreference = 'SilentlyContinue'
Get-Process ExtraLife | Where-Object { `$_.Path -like '$Target*' } | Stop-Process -Force
Start-Sleep -Seconds 2
Remove-Item '$([Environment]::GetFolderPath("Programs"))\ExtraLife.lnk','$([Environment]::GetFolderPath("Desktop"))\ExtraLife.lnk'
Remove-ItemProperty 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run' -Name 'ExtraLife'
Remove-Item -Recurse 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\ExtraLife'
Start-Process cmd -ArgumentList '/c timeout 2 & rmdir /s /q "$Target"' -WindowStyle Hidden
"@ | Set-Content -Encoding UTF8 $uninstall
    $key = "HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\ExtraLife"
    New-Item -Force $key | Out-Null
    $version = (Get-Content (Join-Path $PSScriptRoot "version.txt") -ErrorAction SilentlyContinue) -as [string]
    Set-ItemProperty $key DisplayName "ExtraLife"
    Set-ItemProperty $key DisplayVersion ($version.Trim())
    Set-ItemProperty $key Publisher "ExtraLife (código abierto)"
    Set-ItemProperty $key DisplayIcon "$Target\ExtraLife.exe"
    Set-ItemProperty $key InstallLocation $Target
    Set-ItemProperty $key UninstallString "powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File `"$uninstall`""
    Set-ItemProperty $key NoModify 1 -Type DWord
    Set-ItemProperty $key NoRepair 1 -Type DWord

    Start-Process "$Target\ExtraLife.exe"
    [System.Windows.Forms.MessageBox]::Show(
        "ExtraLife $($version.Trim()) está instalado y en marcha.`n`n" +
        "Tienes un acceso directo en el escritorio y en el menú Inicio, y un icono junto al reloj.`n" +
        "Tus fotos archivadas y la vinculación con el móvil se conservan.`n`n" +
        "La primera vez, si Windows pregunta por el cortafuegos, permite el acceso en redes privadas.",
        "ExtraLife", "OK", "Information") | Out-Null
} catch {
    [System.Windows.Forms.MessageBox]::Show("No se pudo instalar ExtraLife:`n`n$($_.Exception.Message)",
        "ExtraLife", "OK", "Error") | Out-Null
    exit 1
}
