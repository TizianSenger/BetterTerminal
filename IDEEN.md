# Ideen: Was Gimbal noch besser machen würde

Stand 17.12.2026. Entstanden beim Durchlesen des Codes in zehn Fehlerrunden. Das hier sind **keine Fehler**, sondern Lücken und Möglichkeiten. Was repariert wurde, steht im Protokoll von [UMBAU.md](UMBAU.md).

Aufwand: **klein** = ein Schritt, **mittel** = mehrere Schritte, **groß** = eigenes Vorhaben.

## Meine fünf Empfehlungen

In dieser Reihenfolge würde ich weitermachen:

| # | Idee | Aufwand | Warum zuerst |
|---|---|---|---|
| 1 | **Änderungen verwerfen** im Git-Panel, dazu letzten Commit ergänzen und Stash | klein | Dafür muss man heute noch ins Terminal, obwohl der Rest im Panel geht |
| 2 | **Ungespeichertes übersteht einen Absturz** | mittel | Offene Tabs kommen nach dem Neustart wieder, ungespeicherter Text nicht. Das ist der einzige Fall, in dem echte Arbeit verloren geht |
| 3 | **Ersetzen im ganzen Projekt** | mittel | Die Suche ist da, es fehlt nur der zweite Schritt. Gehört zu jeder IDE |
| 4 | **Nur ein Gimbal gleichzeitig** | klein | Startet man es zweimal, überschreiben sich beide gegenseitig Einstellungen und gemerkte Tabs |
| 5 | **Einzelne Tests aus dem Editor starten** | mittel | Heute laufen immer alle. Ein Play-Symbol neben dem Test spart am meisten Zeit im Alltag |

## Terminal

| Idee | Aufwand | Was es bringt |
|---|---|---|
| Blöcke in WSL | mittel | Rand, Ergebnis und Dauer gibt es bisher nur in PowerShell, Git Bash und cmd |
| Tab offen lassen, wenn die Shell mit Fehler endet | klein | Heute schließt er sich, und die letzte Ausgabe ist weg |
| Mehrzeilige Befehle ganz wiederholen | mittel | „Run again“ kennt nur die erste Zeile |
| Beim Markieren am Rand weiterscrollen | klein | Heute scrollt es nur, solange sich die Maus bewegt |
| Eingabe für Chinesisch, Japanisch, Koreanisch | mittel | Deren Eingabefenster erscheint im Terminal nicht |

## Editor

| Idee | Aufwand | Was es bringt |
|---|---|---|
| Debugger mit Haltepunkten | groß | Der größte Abstand zu VS Code und IntelliJ. Für Java gäbe es fertige Bausteine |
| Code-Abschnitte einklappen | mittel | Übersicht in langen Dateien |
| Kommentare auch in HTML, CSS und XML | klein | Das Kürzel kennt nur Zeilenkommentare und tut dort nichts |
| Auswahl verdoppeln statt nur einer Zeile | klein | `Ctrl+D` nimmt immer nur die aktuelle Zeile |
| Unterschiede nebeneinander zeigen | mittel | Heute steht alles untereinander, wie im Terminal |
| Java-Klasse umbenennen, wenn man die Datei umbenennt | mittel | Der Explorer ändert nur den Dateinamen, die Verweise nicht |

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
