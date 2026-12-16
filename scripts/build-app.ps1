# Baut eine eigenstaendige Windows-App nach dist\Nox\Nox.exe (Java ist enthalten).
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot)

mvn -q -B clean package
if ($LASTEXITCODE -ne 0) { throw 'Maven-Build fehlgeschlagen' }

if (Test-Path dist\Nox) { Remove-Item -Recurse -Force dist\Nox }
$jar = (Get-ChildItem target\app\nox-*.jar | Select-Object -First 1).Name
$jpackage = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\jpackage.exe' } else { 'jpackage' }
& $jpackage --type app-image --name Nox --app-version 1.0.0 --vendor Nox `
    --input target\app --main-jar $jar --main-class dev.nox.Launcher `
    --icon scripts\nox.ico --dest dist `
    --java-options '-Xmx1g'
if ($LASTEXITCODE -ne 0) { throw 'jpackage fehlgeschlagen' }
Write-Host 'Fertig: dist\Nox\Nox.exe'
