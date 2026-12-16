# Editor

![Editor mit Fehler und Problemliste](bilder/editor.png)

Dateien öffnest du per Doppelklick im Explorer, mit `Ctrl+P` oder per `Ctrl+Klick` im Terminal.

## Schreiben

| Aktion | Kürzel |
|---|---|
| Speichern | `Ctrl+S` |
| Suchen / Ersetzen | `Ctrl+F` / `Ctrl+H` |
| Gehe zu Zeile | `Ctrl+G` |
| Zeile verdoppeln | `Ctrl+D` |
| Zeilen verschieben | `Alt+↑` / `Alt+↓` |
| Kommentar an/aus | `Ctrl+#` oder `Ctrl+/` |
| Ein-/Ausrücken | `Tab` / `Shift+Tab` |

Zeichensatz und Zeilenenden einer Datei bleiben beim Speichern erhalten. Wurde die Datei inzwischen von einem anderen Programm geändert, fragt Gimbal vor dem Überschreiben.

## Code verstehen

Diese Funktionen kommen vom Sprachserver. Welche Sprache was kann, steht unter [Sprachen](sprachen.md).

| Aktion | Kürzel |
|---|---|
| Vorschläge | beim Tippen oder `Ctrl+Space` |
| Korrekturen und Umbauten | `Alt+Enter` oder `Ctrl+.` |
| Umbenennen, in allen Dateien | `F2` |
| Zur Definition | `F12` oder `Ctrl+Klick` |
| Verwendungen suchen | `Shift+F12` |
| Zu Symbol springen | `Ctrl+Shift+S` |
| Formatieren | `Shift+Alt+F` |
| Imports ordnen | `Shift+Alt+O` |
| Erklärung | Maus auf das Wort halten |

Umbenennen ändert offene Dateien im Editor, sie müssen noch gespeichert werden. Geschlossene Dateien ändert es direkt.

## Fehler finden

- Fehler sind rot unterringelt, Warnungen gelb. Die Zeile bekommt am Rand einen Strich.
- `F8` springt zum nächsten Problem, `Shift+F8` zum vorigen.
- `Ctrl+Shift+M` öffnet die Liste **Problems** mit Datei und Zeile.

## Ausführen

`F5` speichert die Datei und startet sie im Terminal. Das geht für Java, JavaScript, Python, Go, Bash, PowerShell und Batch. Bricht das Programm ab, öffnet sich **Last run** mit den Fehlerstellen.

`F5` startet genau diese eine Datei. Ganze Projekte startest du im Terminal, z. B. mit `mvn compile exec:java`.

## Was es nicht gibt

Einen Debugger mit Haltepunkten hat Gimbal nicht.
