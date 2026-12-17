# Starten, bauen, testen

![Build läuft neben dem Editor, der Fehler steht unter Last run](bilder/geteilt.png)

Gimbal erkennt, in welchem Projekt du gerade arbeitest, und bietet dessen Befehle an. Oben rechts neben den Tabs steht dann die Art des Projekts, etwa **Maven**, mit vier Knöpfen: **Run**, **Build**, **Test** und **Stop**.

| Aktion | Kürzel |
|---|---|
| Projekt starten | `Shift+F10` |
| Projekt bauen | `Ctrl+F9` |
| Tests ausführen | `Ctrl+Shift+F10` |
| Aufgabe aus der Liste wählen | `Alt+Shift+F10` oder Klick auf die Projektart |
| Letzte Aufgabe wiederholen | `Ctrl+F5` |
| Laufende Aufgabe stoppen | `Ctrl+F2` |
| Nur die offene Datei starten | `F5` |

Die Kürzel lassen sich unter **Settings → Shortcuts** ändern.

## Was passiert

1. Gimbal speichert alle geänderten Dateien.
2. Der Befehl läuft in einem Terminal im Projektordner. Ist eines frei, nimmt Gimbal das, sonst öffnet es ein neues.
3. Am Ende meldet Gimbal unten rechts, ob es geklappt hat.
4. Stehen Fehler in der Ausgabe, öffnet sich **Last run**. Ein Klick springt in die Datei und Zeile.

Bei [geteilter Ansicht](editor.md#nebeneinander-arbeiten) läuft das Terminal in der anderen Hälfte. Du bleibst im Editor und siehst die Ausgabe daneben.

## Welche Projekte Gimbal kennt

Gimbal sucht vom aktuellen Ordner aus nach oben nach einer Projektdatei. Bei Maven und Gradle zählt das oberste Modul.

| Projekt | Erkannt an | Run | Build | Test |
|---|---|---|---|---|
| Maven | `pom.xml` | `spring-boot:run`, `quarkus:dev`, `javafx:run` oder `exec:java`, je nach Plugin | `compile` | `test` |
| Gradle | `build.gradle`, `settings.gradle` | `bootRun` oder `run` | `assemble` | `test` |
| npm, pnpm, yarn, bun | `package.json` | Skript `dev`, sonst `start` | Skript `build` | Skript `test` |
| Rust | `Cargo.toml` | `cargo run` | `cargo build` | `cargo test` |
| Go | `go.mod` | `go run .`, wenn es ein `package main` gibt | `go build ./...` | `go test ./...` |
| .NET | `.sln`, `.csproj` | `dotnet run` bei genau einem Projekt | `dotnet build` | `dotnet test` |
| Python | `pyproject.toml`, `requirements.txt`, `manage.py` | `main.py`, `app.py` oder `manage.py runserver` | – | `pytest` oder `unittest` |
| Make | `Makefile` | Ziel `run` | `make` | Ziel `test` oder `check` |

Weitere Befehle wie `clean`, `package` oder alle npm-Skripte stehen in der Liste hinter der Projektart.

Liegen `mvnw` oder `gradlew` im Projekt, nimmt Gimbal den Wrapper. In PowerShell ruft es `npm.cmd` statt `npm` auf. So läuft es auch dort, wo die Ausführungsrichtlinie Skripte sperrt.

Fehlt dem Projekt eine Aufgabe, zum Beispiel **Run** bei einer Bibliothek, startet der Play-Knopf die offene Datei. Gibt es auch das nicht, ist er ausgegraut.

## Einzelne Dateien ohne Projekt

Liegt eine Datei in keinem Projekt, etwa ein kurzes Python-Skript, steht oben rechts ihr Name mit einem Play-Knopf. Er tut dasselbe wie `F5`.

Bevor etwas startet, prüft Gimbal, ob das Programm installiert ist. Unter Windows gibt es `python.exe` oft nur als Platzhalter, der auf den Microsoft Store verweist. Dann sagt Gimbal, dass Python fehlt, und wie du es installierst: von [python.org](https://www.python.org) oder mit `winget install Python.Python.3.13`.
