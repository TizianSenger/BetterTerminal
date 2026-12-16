# Einstellungen und Tastenkürzel

`Ctrl+,` öffnet die Einstellungen. Jede Änderung gilt sofort.

## Aussehen

Neun Themes, hell und dunkel. Eigene legst du als JSON-Datei ab, siehe [Erweitern](erweitern.md). Animationen lassen sich abschalten.

## Tastenkürzel

Änderbar unter **Settings → Shortcuts**:

| Kürzel | Aktion |
|---|---|
| `Ctrl+Shift+P` | alle Befehle |
| `Ctrl+P` | Datei suchen |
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
| `Ctrl+Plus` / `Ctrl+Minus` / `Ctrl+0` | Schriftgröße |
| `Ctrl+,` | Einstellungen |

Die Kürzel im [Editor](editor.md) und im [Terminal](terminal.md) sind fest.

## Wo Gimbal etwas ablegt

Alles liegt in `C:\Users\<du>\.gimbal`:

| Datei | Inhalt |
|---|---|
| `settings.json` | Einstellungen, Aufgaben, Anordnung der Startseite |
| `notes.txt` | Notizen |
| `directories.json`, `files.json` | besuchte Ordner und Dateien |
| `themes`, `languages` | eigene Themes und Sprachen |
| `lsp` | Arbeitsdaten und Protokolle der Sprachserver |

Ordner löschen setzt Gimbal zurück. Ein anderer Ort lässt sich mit der Umgebungsvariable `GIMBAL_HOME` festlegen.
