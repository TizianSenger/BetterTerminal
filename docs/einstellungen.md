# Einstellungen und Tastenkürzel

`Strg+Komma` öffnet die Einstellungen. Jede Änderung gilt sofort.

## Aussehen

Neun Themes, hell und dunkel. Eigene legst du als JSON-Datei ab, siehe [Erweitern](erweitern.md). Animationen lassen sich abschalten.

## Tastenkürzel

Änderbar unter **Einstellungen → Tastenkürzel**:

| Kürzel | Aktion |
|---|---|
| `Strg+Umschalt+P` | alle Befehle |
| `Strg+P` | Datei suchen |
| `Strg+Umschalt+O` | zu Ordner springen |
| `Strg+Umschalt+T` / `W` | Terminal öffnen / Tab schließen |
| `Strg+Tab` / `Strg+Umschalt+Tab` | nächster / voriger Tab |
| `Strg+Umschalt+E` | Explorer |
| `Strg+Umschalt+G` | Git-Panel |
| `Strg+Umschalt+B` | Branch wechseln |
| `Strg+Umschalt+M` | Probleme und letzter Lauf |
| `Strg+Umschalt+S` | zu Symbol springen |
| `Strg+Umschalt+H` | Startseite |
| `F5` | Datei ausführen |
| `Strg+Plus` / `Strg+Minus` / `Strg+0` | Schriftgröße |
| `Strg+Komma` | Einstellungen |

Die Kürzel im [Editor](editor.md) und im [Terminal](terminal.md) sind fest.

## Wo Nox etwas ablegt

Alles liegt in `C:\Users\<du>\.nox`:

| Datei | Inhalt |
|---|---|
| `settings.json` | Einstellungen, Aufgaben, Anordnung der Startseite |
| `notes.txt` | Notizen |
| `directories.json`, `files.json` | besuchte Ordner und Dateien |
| `themes`, `languages` | eigene Themes und Sprachen |
| `lsp` | Arbeitsdaten und Protokolle der Sprachserver |

Ordner löschen setzt Nox zurück. Ein anderer Ort lässt sich mit der Umgebungsvariable `NOX_HOME` festlegen.
