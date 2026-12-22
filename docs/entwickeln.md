# Bauen und testen

## Voraussetzungen

JDK 21 (`JAVA_HOME` gesetzt), Maven, Git. Für das fertige Paket zusätzlich Node mit npm.

## Befehle

| Was | Befehl |
|---|---|
| Aus den Quellen starten | `mvn compile exec:java` |
| Tests | `mvn test` |
| Sprachserver holen | `.\scripts\fetch-bundle.ps1` |
| Fertiges Paket nach `dist\Gimbal` | `.\scripts\build-app.ps1` |
| Automatischer Rundgang mit Bildern | `scripts/ui-tour.sh` in Git Bash |

In der IDE `dev.gimbal.Launcher` starten, nicht `GimbalApp`.

Läuft daneben schon ein Gimbal, braucht der Start aus den Quellen ein eigenes Profil: `mvn compile exec:java "-Dgimbal.home=C:\gimbal-dev"`. Sonst kommt nur das offene Fenster nach vorn.

Das Paket baut immer für das System, auf dem das Skript läuft. `scripts/build-app.sh` ist für Linux vorbereitet, dort aber noch nicht erprobt.

## Tests

| Ebene | Beispiele |
|---|---|
| Logik | Git-Status, Zeichensätze, Textänderungen, Fehlerstellen in der Ausgabe |
| Farben | `LanguageColorsTest`: ein Beispiel für jede eingebaute Sprache |
| Startseite, Markdown | `GridTest`, `MarkdownTest`: Plätze der Widgets, Spaltenbreiten |
| Sprachserver | `LanguageServerTest`: startet jeden Server, prüft Fehler und Vorschlag |
| Oberfläche je Sprache | `LanguageUiTest`: öffnen, Unterringelung, Vorschlag übernehmen |
| Oberfläche allgemein | `AppTest`: Einstellungen, Widgets, Markdown, PDF, Bilder, Video, Diff, Terminal, Ausführen |
| Arbeitsfläche | `WorkbenchTest`: Projektsuche, eigene Kürzel, geteilte Ansicht, Projekte bauen und testen |
| Projekte und Suche | `ProjectDetectorTest`, `ProjectSearchTest`, `CommandRegistryTest` |
| Medien | `ImageOpsTest`, `ImageEditTest`, `AudioEditTest` ohne Oberfläche; `ImageEditorTest`, `AudioEditorTest` in der echten App |
| Aufbau | `ArchitectureTest`: untere Schichten kennen die oberen nicht |

Die Tests starten echte Shells und öffnen kurz Fenster. Tests für Sprachserver laufen nur, wenn der Server da ist, sonst gelten sie als übersprungen. Die mitgelieferten holt `fetch-bundle.ps1`.

Die Abdeckung steht nach `mvn test` in `target/site/jacoco/index.html`. Ist VS Code mit der Java-Erweiterung offen, übersetzt es in denselben Ordner `target` und kommt Maven in die Quere („Unresolved compilation problem“); dann mit `mvn -Dbuild.dir=build test` in einen eigenen Ordner bauen.

## Aufbau

| Paket | Aufgabe |
|---|---|
| `core` | Einstellungen, Befehle, Hintergrundarbeit, Netz. Kennt kein anderes Paket |
| `ext` | Erweiterungs-API und `AppContext` mit allen Diensten |
| `terminal` | Shells, Pseudokonsole, Zeichnen, Fehlerstellen |
| `git` | Status, Prompt, Panel, Diff |
| `debug` | Debugger: Java über JDI (`DebugSession`), alle anderen über das Debug Adapter Protocol (`DapClient`, `DapSession`, `DapLaunch`); beide hinter `Backend` |
| `lsp` | Sprachserver starten und ansprechen |
| `editor` | Editor, Farben, Vorschläge, Markdown, Problemliste |
| `files`, `viewer` | Explorer; Bild, Video, PDF |
| `media` | Bilder, Videos und Ton bearbeiten. Rechnen (`ImageEdit`, `VideoEdit`, `AudioEdit`, `CutList`) ist von der Oberfläche getrennt (`ImageEditor`, `VideoEditor`, `AudioEditor`). Nur `Ffmpeg` startet FFmpeg; die Aufrufe baut `VideoPlan`. Farben (`Grade`) rechnet `Develop` in Bilder ein, für Videos wird daraus eine Tabelle (`Lut`). Beide müssen gleich aussehen, das prüft `VideoEditTest` |
| `ai` | Eigene Recheneinheit für ONNX-Modelle: `OnnxFile` liest sie, `Network` rechnet sie, auf der Grafikkarte über `OpenCl`, sonst auf dem Prozessor. `Vision` ist der einzige Zugang von außen und startet dafür einen eigenen Prozess (`Worker`). Modelle sind reine Daten, es läuft kein fremdes Programm. Was die Bildbearbeitung daraus macht, steht in `media/Retouch` |
| `raw` | Rohdaten von Kameras: `Tiff` liest den Aufbau, `Canon`, `Nikon`, `Sony` und `Dng` die Messwerte, `Mosaic` und `Developer` machen ein Bild daraus. Kennt kein anderes Paket, Zugang ist `RawPhoto`. Die Farbmatrizen in `cameras.txt` stammen aus LibRaw (CDDL). Liegen echte Fotos in `.cache/raw-samples`, vergleicht `RawPhotoTest` sie mit dem Bild der Kamera; freie gibt es auf raw.pixls.us |
| `companion` | Roboter auf dem Desktop: Fenster in Swing, eigener 3D-Renderer, Musikerkennung. Quelltext der Figur: `scripts/companion` |
| `search` | Suche im ganzen Projekt und ihr Panel |
| `run` | Projekte erkennen, Aufgaben starten, bauen, testen |
| `home`, `weather` | Dashboard, Widgets, Wetter |
| `theme`, `settings`, `ui` | Themes, Einstellungsseiten, Hauptfenster |

Zwei Regeln:

- Die Oberfläche nur auf dem JavaFX-Thread anfassen, alles Langsame über `Async.run(...)`.
- Jede Aktion mit Tastenkürzel ist ein `AppCommand`. Kürzel nie im Code abfragen, sonst lassen sie sich nicht ändern. Gilt eins nur im Editor oder Terminal, bekommt der Befehl `Scope.EDITOR` bzw. `Scope.TERMINAL`, beim Bearbeiten von Medien `Scope.MEDIA`.
- Farben nur als `-gimbal-*` aus dem Theme, nie fest im Code.

## Sprachserver aktualisieren

- **Java**: Version, Adresse und Prüfsumme in `JavaServer.java`. Ab 1.62.0 verlangt der Server Java 25, deshalb steht dort 1.61.0.
- **Node-Server**: Versionen in `scripts/servers/package.json`, danach dort `npm install` und `npm audit`. TypeScript bleibt bei 5.x, Version 7 passt nicht zu diesem Server.
- **Node**: Version und Prüfsummen in `scripts/servers/node.json`.
- **FFmpeg**: Version, Adressen und Prüfsummen in `scripts/servers/ffmpeg.json`. Nur die LGPL-Fassung nehmen, und nur Monatsstände: Tagesstände werden bald gelöscht.
- **KI-Modelle**: Adressen und Prüfsummen in `scripts/servers/ai.json`, Lizenztexte in `ai-licenses`. Nur Modelle nehmen, die kommerziell weitergegeben werden dürfen. Ein neues Modell kann Rechenschritte brauchen, die `Network` noch nicht kennt; dann nennt die Fehlermeldung den fehlenden.

Danach `fetch-bundle.ps1` und `mvn test`. Ohne Modelle werden `VisionTest` und `ImageAiTest` übersprungen.

### Echte RAW-Fotos für die Tests

`CameraSamplesTest` vergleicht entwickelte Fotos mit dem Bild, das die Kamera hineingeschrieben hat. Die Beispiele stammen von raw.pixls.us (frei, CC0) und liegen in `.cache/raw-samples`; fehlen sie, wird der Test übersprungen. Laden, in Git Bash:

```bash
mkdir -p .cache/raw-samples && cd .cache/raw-samples
for p in "Panasonic/DMC-GH4/P1010607.RW2 gh4.rw2" "Panasonic/DC-G9/P1000475.RW2 g9.rw2" "Olympus/E-M10/P3180165.ORF em10.orf" \
         "Olympus/E-M5/P2082705.ORF em5.orf" "Fujifilm/X-E1/DSCF6490.RAF xe1.raf" "Fujifilm/X-A1/DSCF2482.RAF xa1.raf" \
         "Fujifilm/X-T2/20170114_173532_TFW04723.RAF xt2.raf" "Canon/EOS%20M50/Canon_EOS_M50_RAW_ISO_100_nocrop_nodual.CR3 m50.cr3"; do
  set -- $p; curl -sL -o "$2" "https://raw.pixls.us/data/$1"
done
```

Kotlin und Groovy für `JvmLanguagesTest` liegen in `.cache/tools/kotlin` und `.cache/tools/groovy-dist` (von github.com/JetBrains/kotlin und archive.apache.org/dist/groovy). CMake für `buildsACMakeProject` und `DapSessionTest#cmakeProject` liegt als portables Zip in `.cache/tools/cmake-3.31.6-windows-x86_64` (github.com/Kitware/CMake); `scripts/test-alle-sprachen.sh` nimmt es in den PATH. Die PowerShell Editor Services für `DapSessionTest#powerShell` holt `scripts/fetch-bundle.ps1` nach `.cache/bundle/debug/pses`.
