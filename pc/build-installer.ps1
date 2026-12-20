# Genera build\installer\ExtraLife-Setup-<versión>.exe: un único .exe que instala ExtraLife para el usuario
# actual (sin administrador). Usa IExpress, que viene con Windows: no hace falta WiX ni Inno Setup.
# Uso (desde la carpeta pc):  .\gradlew.bat jpackage ; powershell -ExecutionPolicy Bypass -File .\build-installer.ps1
$ErrorActionPreference = "Stop"
$app = "$PSScriptRoot\build\jpackage\ExtraLife"
if (-not (Test-Path "$app\ExtraLife.exe")) { throw "Falta $app\ExtraLife.exe. Ejecuta antes: .\gradlew.bat jpackage" }
$version = (Select-String -Path "$PSScriptRoot\build.gradle.kts" -Pattern '^version = "(.+)"').Matches[0].Groups[1].Value

$out = "$PSScriptRoot\build\installer"
$stage = "$out\stage"
if (Test-Path $out) { Remove-Item -Recurse -Force $out }
New-Item -ItemType Directory -Force $stage | Out-Null

Add-Type -AssemblyName System.IO.Compression.FileSystem
[System.IO.Compression.ZipFile]::CreateFromDirectory($app, "$stage\ExtraLife.zip", [System.IO.Compression.CompressionLevel]::Optimal, $false)
Copy-Item "$PSScriptRoot\installer\setup.ps1" "$stage\setup.ps1"
[System.IO.File]::WriteAllText("$stage\version.txt", $version)

$exe = "$out\ExtraLife-Setup-$version.exe"
$sed = @"
[Version]
Class=IEXPRESS
SEDVersion=3
[Options]
PackagePurpose=InstallApp
ShowInstallProgramWindow=1
HideExtractAnimation=0
UseLongFileName=1
InsideCompressed=0
CAB_FixedSize=0
CAB_ResvCodeSigning=0
RebootMode=N
InstallPrompt=
DisplayLicense=
FinishMessage=
TargetName=$exe
FriendlyName=ExtraLife $version
AppLaunched=powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File setup.ps1
PostInstallCmd=<None>
AdminQuietInstCmd=
UserQuietInstCmd=
SourceFiles=SourceFiles
[Strings]
FILE0="ExtraLife.zip"
FILE1="setup.ps1"
FILE2="version.txt"
[SourceFiles]
SourceFiles0=$stage\
[SourceFiles0]
%FILE0%=
%FILE1%=
%FILE2%=
"@
$sedPath = "$out\extralife.sed"
[System.IO.File]::WriteAllText($sedPath, $sed, [System.Text.Encoding]::ASCII)
$p = Start-Process "$env:WINDIR\System32\iexpress.exe" -ArgumentList "/N", "/Q", $sedPath -Wait -PassThru
if (-not (Test-Path $exe)) { throw "IExpress no generó el instalador (código $($p.ExitCode))" }
Write-Host "Instalador listo: $exe ($([math]::Round((Get-Item $exe).Length / 1MB, 1)) MB)"
