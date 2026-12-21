# Einstellungen und Tastenkürzel

`Ctrl+,` öffnet die Einstellungen. Jede Änderung gilt sofort.

## Aussehen

Zehn Themes, hell und dunkel. Eigene legst du als JSON-Datei ab, siehe [Erweitern](erweitern.md). Animationen lassen sich abschalten. **Tabs in the title bar** stellt die Tabs unter Windows ganz nach oben; aus, zeichnet Windows seine gewohnte Titelleiste. **Bottom bar** blendet die Leiste unten aus, siehe [Die Oberfläche](erste-schritte.md#die-oberfläche).

## Terminal und Editor

![Einstellungen des Terminals mit Vorschau](bilder/einstellungen-terminal.png)

Beide Seiten zeigen eine Vorschau, die sich mit jeder Änderung anpasst. Im Beispiel des Editors kannst du tippen und so Einrückung und Klammern ausprobieren.

## Tastenkürzel

![Tastenkürzel nach Bereichen](bilder/kuerzel.png)

Jeder Befehl hat ein Kürzel, das du unter **Settings → Shortcuts** ändern kannst: auf das Kürzel klicken und die neue Kombination drücken. `Backspace` entfernt es, der Pfeil daneben stellt die Voreinstellung wieder her. Das Feld oben filtert die Liste, etwa nach `rename` oder `F2`.

Die Liste ist nach Themen geordnet: **Find and open**, **Tabs and layout**, **Editing**, **Code**, **Run and test**, **Git**, **Terminal** und **Font size**. Die Knöpfe oben springen zum jeweiligen Abschnitt.

Steht unter einem Befehl **Only in the editor** oder **Only in the terminal**, gilt sein Kürzel nur dort, etwa `F2` für Umbenennen. Dort geht es den allgemeinen Kürzeln vor. Deshalb kann `Ctrl+Shift+F` im Terminal die Ausgabe durchsuchen und überall sonst das Projekt. Belegst du ein Kürzel doppelt, warnt Gimbal.

Die wichtigsten Voreinstellungen:

| Kürzel | Aktion |
|---|---|
| `Ctrl+Shift+P` | alle Befehle |
| `Ctrl+P` | Datei suchen |
| `Ctrl+Shift+F` / `Ctrl+Shift+R` | im Projekt suchen / ersetzen |
| `Shift+F10` / `Ctrl+F9` / `Ctrl+Shift+F10` | Projekt starten / bauen / testen |
| `Shift+F9` / `F9` | Programm debuggen / Haltepunkt |
| `Alt+Shift+D` | Ansicht teilen |
| `F6` | andere Hälfte |
| `Ctrl+Shift+O` | zu Ordner springen |
| `Ctrl+Shift+T` / `W` | Terminal öffnen / Tab schließen |
| `Ctrl+Tab` / `Ctrl+Shift+Tab` | nächster / voriger Tab |
| `Ctrl+Shift+E` | Explorer |
| `Ctrl+Shift+G` | Git-Panel |
| `Ctrl+Shift+B` | Branch wechseln |
| `Ctrl+Shift+M` | Probleme und letzter Lauf |
| `Ctrl+Shift+S` | zu Symbol springen |
| `Ctrl+Shift+H` | Startseite |
| `F5` | Datei ausführen |
| `Ctrl+Plus` / `Ctrl+Minus` / `Ctrl+0` | Schriftgröße, auch mit `Ctrl+Mausrad` |
| `Ctrl+,` | Einstellungen |

Die Kürzel für den [Editor](editor.md), etwa Umbenennen und Formatieren, stehen dort. Was zum Starten und Testen gehört, steht unter [Starten, bauen, testen](ausfuehren.md).

## Zurücksetzen

**Reset to defaults** unten links stellt nach einer Rückfrage alles zurück, was sich auf diesen Seiten wählen lässt, auch die Tastenkürzel. Aufgaben, Startseite, Projektfarben, vertraute Projekte und der Wetterort bleiben. Der alte Stand liegt danach als `settings.json.before-reset` daneben.

## Wo Gimbal etwas ablegt

Alles liegt in `C:\Users\<du>\.gimbal`:

| Datei | Inhalt |
|---|---|
| `settings.json` | Einstellungen, Aufgaben, Anordnung der Startseite |
| `notes.txt` | Notizen |
| `tabs.json` | offene Tabs für den nächsten Start |
| `directories.json`, `files.json` | besuchte Ordner und Dateien |
| `themes`, `languages` | eigene Themes und Sprachen |
| `lsp` | Arbeitsdaten und Protokolle der Sprachserver |
| `logs` | Protokoll von Gimbal selbst und deine letzten [Bedienschritte](probleme-loesen.md) |

Ordner löschen setzt Gimbal zurück. Ein anderer Ort lässt sich mit der Umgebungsvariable `GIMBAL_HOME` festlegen.
