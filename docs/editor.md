# Editor

![Editor mit Fehler und Problemliste](bilder/editor.png)

Dateien öffnest du per Doppelklick im Explorer, mit `Strg+P` oder per `Strg+Klick` im Terminal.

## Schreiben

| Aktion | Kürzel |
|---|---|
| Speichern | `Strg+S` |
| Suchen / Ersetzen | `Strg+F` / `Strg+H` |
| Gehe zu Zeile | `Strg+G` |
| Zeile verdoppeln | `Strg+D` |
| Zeilen verschieben | `Alt+↑` / `Alt+↓` |
| Kommentar an/aus | `Strg+#` oder `Strg+/` |
| Ein-/Ausrücken | `Tab` / `Umschalt+Tab` |

Zeichensatz und Zeilenenden einer Datei bleiben beim Speichern erhalten. Wurde die Datei inzwischen von einem anderen Programm geändert, fragt Nox vor dem Überschreiben.

## Code verstehen

Diese Funktionen kommen vom Sprachserver. Welche Sprache was kann, steht unter [Sprachen](sprachen.md).

| Aktion | Kürzel |
|---|---|
| Vorschläge | beim Tippen oder `Strg+Leertaste` |
| Korrekturen und Umbauten | `Alt+Enter` oder `Strg+.` |
| Umbenennen, in allen Dateien | `F2` |
| Zur Definition | `F12` oder `Strg+Klick` |
| Verwendungen suchen | `Umschalt+F12` |
| Zu Symbol springen | `Strg+Umschalt+S` |
| Formatieren | `Umschalt+Alt+F` |
| Imports ordnen | `Umschalt+Alt+O` |
| Erklärung | Maus auf das Wort halten |

Umbenennen ändert offene Dateien im Editor, sie müssen noch gespeichert werden. Geschlossene Dateien ändert es direkt.

## Fehler finden

- Fehler sind rot unterringelt, Warnungen gelb. Die Zeile bekommt am Rand einen Strich.
- `F8` springt zum nächsten Problem, `Umschalt+F8` zum vorigen.
- `Strg+Umschalt+M` öffnet die Liste **Probleme** mit Datei und Zeile.

## Ausführen

`F5` speichert die Datei und startet sie im Terminal. Das geht für Java, JavaScript, Python, Go, Bash, PowerShell und Batch. Bricht das Programm ab, öffnet sich **Letzter Lauf** mit den Fehlerstellen.

`F5` startet genau diese eine Datei. Ganze Projekte startest du im Terminal, z. B. mit `mvn compile exec:java`.

## Was es nicht gibt

Einen Debugger mit Haltepunkten hat Nox nicht.
