# Ideen: Was Gimbal noch besser machen würde

Stand 18.12.2026. Entstanden beim Durchlesen des Codes in zehn Fehlerrunden. Das hier sind **keine Fehler**, sondern Lücken und Möglichkeiten. Was repariert wurde, steht im Protokoll von [UMBAU.md](UMBAU.md).

Aufwand: **klein** = ein Schritt, **mittel** = mehrere Schritte, **groß** = eigenes Vorhaben.

## Schon umgesetzt

Aus der ersten Fassung erledigt: Änderungen verwerfen, Commit ergänzen und Stash im Git-Panel, Ungespeichertes übersteht einen Absturz, Ersetzen im ganzen Projekt, nur ein Gimbal je Profil. Dazu der Vim-Modus, der Debugger für Java und alle Ideen für Terminal und Editor.

Am 20.12.2026 (abends) erledigt: alle Ideen zu **Dateien und Betrachtern** (Handyfotos richtig herum, PDF und Bilder laden neu, verdecktes PDF-Passwort, SVG als Bild) und zur **Geschwindigkeit** (AppCDS, Netzlaufwerke im Hintergrund, Sprachserver im Hintergrund vorbereiten, Einstellungen gesammelt speichern, abgestürzte Sprachserver starten neu). Dazu zeigt die Leiste unten, was Gimbal von sich aus tut.

Am 18.12.2026 erledigt: **Projekten vertrauen, auch für Git**, **einzelne Tests aus dem Editor starten** und der **Debugger für Python, JavaScript, TypeScript und Go**.

## Meine Empfehlungen

In dieser Reihenfolge mache ich weiter:

| # | Idee | Aufwand | Warum zuerst |
|---|---|---|---|
| 1 | ~~Blöcke in echtem WSL prüfen~~ | erledigt | Am 20.12.2026 mit Ubuntu 26.04 geprüft, der Schalen-Test läuft dort mit |
| 2 | **Einzelne Tests debuggen** | mittel | Der Knopf neben dem Test startet ihn; unter dem Debugger geht das bisher nur von Hand (Java: anhängen) |
| 3 | ~~**Debugger für Rust, C, C++ und C#**~~ | – | Am 20.12. eingebaut, C echt geprüft. Noch offen: C# einmal echt laufen lassen, Rust prüfen. Kotlin und Groovy laufen auf der JVM und können den Java-Debugger mitbenutzen, PowerShell über PowerShellEditorServices |

## Terminal

| Idee | Aufwand | Was es bringt |
|---|---|---|
| Git-Infos im Prompt von WSL | mittel | Blöcke gibt es dort jetzt, die Angaben hinter dem Pfad noch nicht |
| Blöcke auch für zsh und fish | klein | In WSL und Linux meldet sich bisher nur Bash |

## Editor

| Idee | Aufwand | Was es bringt |
|---|---|---|
| Haltepunkte mit Bedingung | mittel | Nur anhalten, wenn etwa `i == 100` |
| Vim: Blockauswahl mit `Ctrl+V` | mittel | Der Editor kann bisher nur einen zusammenhängenden Bereich markieren |

## Git und Sicherheit

| Idee | Aufwand | Was es bringt |
|---|---|---|
| Merge-Konflikte lösen | groß | Gimbal zeigt sie an, auflösen muss man sie von Hand |
| Hinweis, wenn Git fehlt | klein | Heute sieht ein Rechner ohne Git aus wie ein Ordner ohne Repository |

## Weitergeben

| Idee | Aufwand | Was es bringt |
|---|---|---|
| Tests automatisch auf GitHub | klein | Es gibt noch keine. Jeder Push würde geprüft |
| Offline-Test vom USB-Stick | klein | Steht seit dem Umbau aus, und das ist ein Kernversprechen |
| Auf echtem Linux ausprobieren | mittel | Das Skript gibt es, gelaufen ist es noch nie |
| Kleineres Paket | mittel | 351 MB, weil ein vollständiges Java und alle Sprachserver dabei sind. Eine kleine Ausgabe ohne sie wäre möglich |
| Signieren | mittel, kostet Geld | Dann warnt Windows beim ersten Start nicht mehr |

## Aufräumen im Code

| Idee | Aufwand | Was es bringt |
|---|---|---|
| `MainWindow` aufteilen | mittel | Fast 1300 Zeilen: Tabs, Teilung, Projekte und Befehle in einer Klasse |
| Tests für Go, Rust, C++ und C# einmal ausführen | klein | Sie werden hier übersprungen, weil die Werkzeuge fehlen (rund 2 GB) |

## Was ich lassen würde

- **Konto, Cloud oder Synchronisierung:** widerspricht dem, was Gimbal ausmacht.
- **Ein eigener Erweiterungs-Marktplatz:** Die Erweiterungs-Schnittstelle reicht vorerst.
