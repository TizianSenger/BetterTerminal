# Holt die Sprachserver nach .cache\bundle. Danach laufen auch deren Tests mit "mvn test".
# Braucht beim ersten Mal Internet sowie Node mit npm.
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
Set-Location (Split-Path $PSScriptRoot)
function Assert-Ok($what) { if ($LASTEXITCODE -ne 0) { throw "$what fehlgeschlagen" } }

# Alles entsteht daneben und tauscht erst ganz am Ende den Platz: Ein gleichzeitig laufendes Gimbal findet so nie einen halben Ordner
$final = '.cache\bundle'
$bundle = '.cache\bundle-neu'
if (Test-Path $bundle) { Remove-Item -Recurse -Force $bundle }
# Version, Adresse und Pruefsumme stehen nur in JavaServer.java
$source = Get-Content -Raw src\main\java\dev\gimbal\lsp\JavaServer.java
$version = [regex]::Match($source, 'VERSION = "([^"]+)"').Groups[1].Value
$file = [regex]::Match($source, 'jdt-language-server-[^"]+\.tar\.gz').Value
$sha = [regex]::Match($source, 'SHA256 = "([0-9a-f]{64})"').Groups[1].Value
New-Item -ItemType Directory -Force $bundle | Out-Null
$archive = ".cache\$file"
if (-not (Test-Path $archive)) {
    Write-Host "Lade Java-Sprachserver $version ..."
    Invoke-WebRequest -UseBasicParsing "https://download.eclipse.org/jdtls/milestones/$version/$file" -OutFile "$archive.part"
    Move-Item "$archive.part" $archive
}
if ((Get-FileHash $archive -Algorithm SHA256).Hash -ne $sha) { throw "Pruefsumme von $archive stimmt nicht. Datei loeschen und erneut bauen." }
New-Item -ItemType Directory -Force "$bundle\jdtls-$version" | Out-Null
& "$env:SystemRoot\System32\tar.exe" -xzf $archive -C "$bundle\jdtls-$version"
Assert-Ok 'Entpacken'

# Node und die Sprachserver fuer Python, TypeScript, HTML, CSS, JSON, YAML und Bash
$node = Get-Content -Raw scripts\servers\node.json | ConvertFrom-Json
$nodeExe = ".cache\node-$($node.version).exe"
if (-not (Test-Path $nodeExe)) {
    Write-Host "Lade Node $($node.version) ..."
    Invoke-WebRequest -UseBasicParsing "https://nodejs.org/dist/$($node.version)/win-x64/node.exe" -OutFile "$nodeExe.part"
    Move-Item "$nodeExe.part" $nodeExe
}
if ((Get-FileHash $nodeExe -Algorithm SHA256).Hash -ne $node.windows) { throw "Pruefsumme von $nodeExe stimmt nicht. Datei loeschen und erneut bauen." }
New-Item -ItemType Directory -Force $bundle\node | Out-Null
Copy-Item $nodeExe $bundle\node\node.exe
Push-Location scripts\servers
& npm ci --ignore-scripts --no-audit --no-fund --silent
Pop-Location
Assert-Ok 'npm ci'
& node scripts\servers\pack.js $bundle\servers
Assert-Ok 'Sprachserver packen'
Write-Host "Sprachserver sind bereit"

# Debug-Adapter fuer Python (debugpy), JavaScript/TypeScript (js-debug), C# (netcoredbg) und PowerShell (PSES); Versionen und Pruefsummen in scripts/servers/debug.json
$debug = Get-Content -Raw scripts\servers\debug.json | ConvertFrom-Json
New-Item -ItemType Directory -Force "$bundle\debug" | Out-Null
foreach ($a in $debug.PSObject.Properties) {
    $item = $a.Value
    $archive = ".cache\$($item.file)"
    if (-not (Test-Path $archive)) {
        Write-Host "Lade $($a.Name) $($item.version) ..."
        Invoke-WebRequest -UseBasicParsing $item.url -OutFile "$archive.part"
        Move-Item "$archive.part" $archive
    }
    if ((Get-FileHash $archive -Algorithm SHA256).Hash -ne $item.sha256) { throw "Pruefsumme von $archive stimmt nicht. Datei loeschen und erneut bauen." }
}
# Das Wheel ist ein Zip; gebraucht wird nur der Ordner debugpy
$wheel = ".cache\debug-wheel"
if (Test-Path $wheel) { Remove-Item -Recurse -Force $wheel }
New-Item -ItemType Directory -Force $wheel | Out-Null
# Nicht mit Expand-Archive: Das nimmt in Windows PowerShell nur Dateien mit der Endung .zip
& "$env:SystemRoot\System32\tar.exe" -xf ".cache\$($debug.debugpy.file)" -C $wheel
Assert-Ok 'debugpy entpacken'
Move-Item "$wheel\debugpy" "$bundle\debug\debugpy"
Remove-Item -Recurse -Force $wheel
& "$env:SystemRoot\System32\tar.exe" -xzf ".cache\$($debug.'js-debug'.file)" -C "$bundle\debug"
Assert-Ok 'js-debug entpacken'
# Das Zip enthaelt schon den Ordner netcoredbg
Expand-Archive -Path ".cache\$($debug.netcoredbg.file)" -DestinationPath "$bundle\debug" -Force
# Von den PowerShell Editor Services nur die beiden Module, die das Debuggen braucht; PSScriptAnalyzer allein waeren fast 300 MB
$pses = ".cache\pses-unpack"
if (Test-Path $pses) { Remove-Item -Recurse -Force $pses }
Expand-Archive -Path ".cache\$($debug.pses.file)" -DestinationPath $pses -Force
New-Item -ItemType Directory -Force "$bundle\debug\pses" | Out-Null
foreach ($part in 'PowerShellEditorServices', 'PSReadLine', 'LICENSE') { Move-Item "$pses\$part" "$bundle\debug\pses\$part" }
Remove-Item -Recurse -Force $pses
Write-Host "Debug-Adapter sind bereit"

# FFmpeg zum Bearbeiten von Videos und Ton (LGPL-Fassung); Version und Pruefsummen in scripts/servers/ffmpeg.json
$ffmpeg = (Get-Content -Raw scripts\servers\ffmpeg.json | ConvertFrom-Json).windows
$archive = ".cache\$($ffmpeg.file)"
if (-not (Test-Path $archive)) {
    Write-Host 'Lade FFmpeg ...'
    Invoke-WebRequest -UseBasicParsing $ffmpeg.url -OutFile "$archive.part"
    Move-Item "$archive.part" $archive
}
if ((Get-FileHash $archive -Algorithm SHA256).Hash -ne $ffmpeg.sha256) { throw "Pruefsumme von $archive stimmt nicht. Datei loeschen und erneut bauen." }
$unpacked = '.cache\ffmpeg-neu'
if (Test-Path $unpacked) { Remove-Item -Recurse -Force $unpacked }
Expand-Archive -Path $archive -DestinationPath $unpacked
New-Item -ItemType Directory -Force "$bundle\ffmpeg" | Out-Null
# Ohne ffplay, Header und Doku; die Lizenz muss mit
Copy-Item "$unpacked\*\bin\ffmpeg.exe", "$unpacked\*\bin\*.dll", "$unpacked\*\LICENSE.txt" "$bundle\ffmpeg"
Remove-Item -Recurse -Force $unpacked
Write-Host "FFmpeg ist bereit"

# Modelle fuer die Bildbearbeitung, rund 340 MB; Quellen, Lizenzen und Pruefsummen in scripts/servers/ai.json
New-Item -ItemType Directory -Force "$bundle\ai" | Out-Null
foreach ($m in (Get-Content -Raw scripts\servers\ai.json | ConvertFrom-Json).models) {
    $archive = ".cache\ai-$($m.file)"
    if (-not (Test-Path $archive)) {
        Write-Host "Lade $($m.name) ..."
        Invoke-WebRequest -UseBasicParsing $m.url -OutFile "$archive.part"
        Move-Item "$archive.part" $archive
    }
    if ((Get-FileHash $archive -Algorithm SHA256).Hash -ne $m.sha256) { throw "Pruefsumme von $archive stimmt nicht. Datei loeschen und erneut bauen." }
    Copy-Item $archive "$bundle\ai\$($m.file)"
}
Copy-Item scripts\servers\ai-licenses\* "$bundle\ai"
Write-Host "KI-Modelle sind bereit"

if (Test-Path $final) { Remove-Item -Recurse -Force $final }
Move-Item $bundle $final
Write-Host "Fertig: alles liegt in $final"
