# Ideen: Was Gimbal noch besser machen würde

Stand 17.12.2026. Entstanden beim Durchlesen des Codes in zehn Fehlerrunden. Das hier sind **keine Fehler**, sondern Lücken und Möglichkeiten. Was repariert wurde, steht im Protokoll von [UMBAU.md](UMBAU.md).

Aufwand: **klein** = ein Schritt, **mittel** = mehrere Schritte, **groß** = eigenes Vorhaben.

## Schon umgesetzt

Aus der ersten Fassung erledigt: Änderungen verwerfen, Commit ergänzen und Stash im Git-Panel, Ungespeichertes übersteht einen Absturz, Ersetzen im ganzen Projekt, nur ein Gimbal je Profil. Dazu der Vim-Modus, der Debugger für Java und alle Ideen für Terminal und Editor.

## Meine Empfehlungen

In dieser Reihenfolge mache ich weiter:

| # | Idee | Aufwand | Warum zuerst |
|---|---|---|---|
| 1 | **Projekten vertrauen**, auch für Git | mittel | Die letzte bekannte Sicherheitslücke, siehe unten |
| 2 | **Einzelne Tests aus dem Editor starten** | mittel | Heute laufen immer alle. Ein Play-Symbol neben dem Test spart am meisten Zeit im Alltag |

## Terminal

| Idee | Aufwand | Was es bringt |
|---|---|---|
| Git-Infos im Prompt von WSL | mittel | Blöcke gibt es dort jetzt, die Angaben hinter dem Pfad noch nicht |
| Blöcke auch für zsh und fish | klein | In WSL und Linux meldet sich bisher nur Bash |

## Editor

| Idee | Aufwand | Was es bringt |
|---|---|---|
| Debugger für Python und JavaScript | groß | Bisher nur Java. Jede Sprache braucht dafür ein eigenes Hilfsprogramm |
| Haltepunkte mit Bedingung | mittel | Nur anhalten, wenn etwa `i == 100` |
| Vim: Blockauswahl mit `Ctrl+V` | mittel | Der Editor kann bisher nur einen zusammenhängenden Bereich markieren |

## Git und Sicherheit

| Idee | Aufwand | Was es bringt |
|---|---|---|
| **Projekten vertrauen**, auch für Git | mittel | Schon `git status` kann in einem bösartigen Repository ein Programm starten. Der Abruf ist seit heute abgesichert, die Statusabfrage nicht. Eine Frage beim ersten Öffnen würde beides lösen |
| Merge-Konflikte lösen | groß | Gimbal zeigt sie an, auflösen muss man sie von Hand |
| Hinweis, wenn Git fehlt | klein | Heute sieht ein Rechner ohne Git aus wie ein Ordner ohne Repository |

## Dateien und Betrachter

| Idee | Aufwand | Was es bringt |
|---|---|---|
| Handyfotos richtig herum | klein | Die Drehung, die im Foto gespeichert ist, wird nicht beachtet |
| PDF und Bilder neu laden, wenn sie sich ändern | klein | Praktisch bei erzeugten Berichten |
| Passwortfeld bei geschützten PDFs verdecken | klein | Das Passwort steht beim Tippen offen da |
| SVG als Bild zeigen | mittel | Heute öffnet sich nur der Text |

## Geschwindigkeit

| Idee | Aufwand | Was es bringt |
|---|---|---|
| Schneller starten | mittel | Auf deinem Rechner sind es rund 3 Sekunden bis zum Fenster. Java kann Vorarbeit in einer Datei ablegen (AppCDS) |
| Netzlaufwerke im Hintergrund prüfen | mittel | Beim Öffnen und Wiederherstellen von Tabs sieht Gimbal direkt auf der Platte nach. Ist ein Netzlaufwerk weg, friert das Fenster kurz ein |
| Java-Unterstützung im Hintergrund starten | klein | Beim ersten Öffnen einer Java-Datei stockt es kurz, weil Zertifikate und JDKs gesucht werden |
| Einstellungen gesammelt speichern | klein | Ein Schieberegler schreibt die Datei bei jedem Schritt |
| Abgestürzte Sprachserver selbst neu starten | klein | Heute muss man auf **Restart** klicken |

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

- **Tabs in der Windows-Titelleiste:** spart eine Zeile, ist aber ein großer Eingriff, und JavaFX 21 unterstützt es nicht.
- **Konto, Cloud oder Synchronisierung:** widerspricht dem, was Gimbal ausmacht.
- **Ein eigener Erweiterungs-Marktplatz:** Die Erweiterungs-Schnittstelle reicht vorerst.
