# Gimbal

Ein Terminal, das zur IDE wird: Shells, Git, Datei-Explorer und Code-Editor in einem Fenster. Läuft ohne Installation, auch offline vom USB-Stick. Java 21 + JavaFX.

![Befehle als Blöcke im Terminal](docs/bilder/bloecke.png)

## Was es kann

- **Spaces**: mehrere Projekte in einem Fenster, Tabs ordnen sich von selbst nach Projekt
- **Projektgruppen**: Frontend und Backend aus getrennten Repositorys als ein Projekt, mit gemeinsamem Explorer, Suche über alle und **Run all**
- **Command Blocks**: jeder Befehl mit Ergebnis, Dauer und Aktionen, in deiner normalen Shell, ohne Konto und ohne Netz
- **Terminal** für PowerShell, Git Bash, cmd und WSL, mit Git-Stand direkt im Prompt
- **Fehler finden**: anklickbare Stellen aus Compiler-Ausgaben und Stacktraces
- **Editor** mit Fehlererkennung, Vorschlägen, Umbenennen und Korrekturen für Java, Python, TypeScript, JavaScript, CSS und mehr
- **Suchen und Ersetzen im ganzen Projekt**, **geteilte Ansicht** und **Starten, Bauen, Testen** für Maven, Gradle, npm, Cargo, Go, .NET, Python und Make
- **Debugger** für Java, Python, JavaScript, TypeScript, Go, C, C++, Rust und C#: Haltepunkte, Schritte, Variablen, Halt bei Ausnahmen
- **Einzelne Tests** per Klick neben dem Test starten (JUnit, pytest, unittest, Go, Vitest, Jest, node:test)
- **Companion**: ein Roboter auf dem Desktop, der bei Builds schraubt, bei Fehlern erschrickt und bei Musik Kopfhörer aufsetzt
- **Eigene Tastenkürzel** für jeden Befehl
- **Git**: stagen, committen, verwerfen, Stash, pushen, Branches, Diffs, Rebase und Cherry-Pick, Merge-Konflikte direkt im Editor auflösen
- **Ansehen**: Markdown, PDF, Bilder (auch SVG), Video; erzeugte Berichte laden von selbst neu
- **Bearbeiten**: Bilder, Videos und Ton schneiden, mit Looks und Farbreglern verschönern, beschriften und in andere Formate umwandeln
- **RAW-Fotos entwickeln**: CR2, NEF, ARW, DNG, RW2, ORF und RAF (auch X-Trans), mit Belichtung und Weißabgleich aus den Messwerten des Sensors
- **Bild-KI ohne Internet**: Motiv oder Hintergrund auswählen und mit allen Reglern ändern, Personen entfernen, freistellen, vergrößern und Verpixeltes neu zeichnen. Was sich ändert, zeigt Gimbal vorher rot. Alles läuft auf dem eigenen Rechner
- **Startseite** mit deinen Projekten und Widgets, die du selbst anordnest
- **Nichts passiert heimlich**: Die Leiste unten zeigt leise, was Gimbal von sich aus tut, etwa eine Datei neu laden oder einen Sprachserver neu starten

Alles Weitere steht in der **[Dokumentation](docs/README.md)**: [Erste Schritte](docs/erste-schritte.md) · [Sprachen](docs/sprachen.md) · [Tastenkürzel](docs/einstellungen.md) · [Offline und Firmennetz](docs/offline-und-firmennetz.md)

## Aus den Quellen

Voraussetzungen: JDK 21, Maven, Git. Für das fertige Paket zusätzlich Node mit npm.

```powershell
mvn compile exec:java        # starten
mvn test                     # testen
.\scripts\build-app.ps1      # baut dist\Gimbal, komplett eigenständig
```

In der IDE `dev.gimbal.Launcher` starten, nicht `GimbalApp`. Mehr unter [Bauen und testen](docs/entwickeln.md) und [Erweitern](docs/erweitern.md).

Das Paket ist für Windows. Gimbal ist auch für Linux und Mac gedacht; ein Build-Skript für Linux liegt bei, ist dort aber noch nicht erprobt.

## Lizenzen

Gimbal liefert Software anderer mit, darunter OpenJDK, JavaFX, den Eclipse JDT Language Server, Node, Pyright, TypeScript, PDFBox, JediTerm, jsvg, die Debug-Adapter debugpy, js-debug, netcoredbg und die PowerShell Editor Services, die Bildmodelle Real-ESRGAN, LaMa, BiRefNet und YuNet, Kameraprofile aus LibRaw (CDDL 1.0) sowie die Schrift Cascadia Mono. Jede steht unter ihrer eigenen freien Lizenz. Wetterdaten: [Open-Meteo](https://open-meteo.com), CC BY 4.0, frei für nicht kommerzielle Nutzung.
