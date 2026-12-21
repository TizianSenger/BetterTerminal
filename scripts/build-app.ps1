# Baut eine eigenstaendige Windows-App nach dist\Gimbal. Alles liegt bei: vollstaendiges Java, Java-Sprachserver, Schrift.
# Der Ordner laeuft ohne Installation und ohne Netz, z. B. von einem USB-Stick.
# Nur der Build selbst braucht Internet, und das nur beim ersten Mal (Ablage in .cache).
param([switch]$SkipTests)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
Set-Location (Split-Path $PSScriptRoot)

function Assert-Ok($what) { if ($LASTEXITCODE -ne 0) { throw "$what fehlgeschlagen" } }

if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\jmods")) { throw 'JAVA_HOME muss auf ein vollstaendiges JDK 21 zeigen' }
if (Get-Process Gimbal -ErrorAction SilentlyContinue | Where-Object { $_.Path -like "$PWD\dist\*" }) { throw 'Bitte Gimbal erst beenden, sonst laesst sich dist nicht ersetzen' }

& $PSScriptRoot\fetch-bundle.ps1

# jlink schreibt manche Dateien schreibgeschuetzt; daran scheiterte sonst das Aufraeumen beim naechsten Mal
if (Test-Path build\runtime) { Remove-Item -Recurse -Force build\runtime }
$mavenArgs = @('-q', '-B', 'clean', 'package', '-Dbuild.dir=build')
if ($SkipTests) { $mavenArgs += '-DskipTests' }
& mvn @mavenArgs
Assert-Ok 'Maven-Build'

# Schneller starten (AppCDS): jlink legt das Grundarchiv an, die App beim ersten Start ihr eigenes daneben.
# Ist der Ordner schreibgeschuetzt, startet sie wie bisher, nur ohne diesen Vorteil.
# Vollstaendiges Java, weil der Sprachserver und "java Datei.java" mehr brauchen als die App selbst
& "$env:JAVA_HOME\bin\jlink.exe" --add-modules ALL-MODULE-PATH --no-man-pages --no-header-files --compress zip-6 --generate-cds-archive --output build\runtime
Assert-Ok 'jlink'
# Quelltexte des JDK: fuer Dokumentation und "Zur Definition"
if (Test-Path "$env:JAVA_HOME\lib\src.zip") { Copy-Item "$env:JAVA_HOME\lib\src.zip" build\runtime\lib\ }

if (Test-Path dist\Gimbal) { Remove-Item -Recurse -Force dist\Gimbal }
$jar = (Get-ChildItem build\app\gimbal-*.jar | Select-Object -First 1).Name
& "$env:JAVA_HOME\bin\jpackage.exe" --type app-image --name Gimbal --app-version 1.0.0 --vendor Gimbal `
    --runtime-image build\runtime --input build\app --main-jar $jar --main-class dev.gimbal.Launcher `
    --app-content .cache\bundle --icon scripts\gimbal.ico --dest dist `
    --java-options '-Xmx2g' --java-options '-Dgimbal.bundle=$ROOTDIR\bundle' `
    --java-options '-XX:+AutoCreateSharedArchive' --java-options '-XX:SharedArchiveFile=$ROOTDIR\app\gimbal.jsa' --java-options '-Xlog:cds=off,cds+dynamic=off'
Assert-Ok 'jpackage'
$size = [math]::Round((Get-ChildItem dist\Gimbal -Recurse -File | Measure-Object Length -Sum).Sum / 1MB)
Write-Host "Fertig: dist\Gimbal ($size MB). Zum Weitergeben den ganzen Ordner kopieren."
