# Terminal

## Shells

Nox findet PowerShell 7, Windows PowerShell, Git Bash, die Eingabeaufforderung und installierte WSL-Distributionen von selbst. Welche beim `+` aufgeht, legst du unter **Einstellungen → Terminal** fest.

| | PowerShell | Git Bash | cmd | WSL |
|---|---|---|---|---|
| Explorer folgt dem `cd` | ja | ja | ja | nein |
| [Git-Infos im Prompt](git.md) | ja | ja | nein | nein |
| Erkennt fehlgeschlagene Befehle | ja | ja | nein | nein |

## Ordner wechseln

- `cd` im Terminal nimmt den Explorer mit.
- Ein Doppelklick auf einen Ordner im Explorer wechselt im Terminal. Läuft dort gerade ein Programm, bleibt es unberührt.
- `Strg+Umschalt+O` springt zu häufig benutzten Ordnern. Du kannst auch einen Pfad eintippen, Nox ergänzt ihn.

## Kopieren, einfügen, suchen

| Aktion | Kürzel |
|---|---|
| Kopieren | `Strg+C` mit markiertem Text, sonst bricht es den Befehl ab |
| Einfügen | `Strg+V` |
| Suchen | `Strg+Umschalt+F` |
| Wort / Zeile markieren | Doppelklick / Dreifachklick |
| Blättern | Mausrad oder `Umschalt+Bild auf/ab` |

Vor dem Einfügen mehrerer Zeilen fragt Nox nach, wenn die Shell sie sofort ausführen würde. Dateien lassen sich ins Terminal ziehen, ihr Pfad wird eingefügt.

## Links und Dateien öffnen

`Strg+Klick` öffnet:

- Webadressen im Browser,
- Pfade im Editor, auch mit Zeile wie `src/App.java:12`,
- Stellen aus Fehlermeldungen wie `at demo.App.main(App.java:55)`. Nox sucht die Datei im Projekt.

## Fehlerstellen sammeln

Schlägt ein Befehl fehl, liest Nox die Fehlerstellen aus der Ausgabe. `Strg+Umschalt+M` zeigt sie unter **Letzter Lauf**, ein Klick springt in die Datei.

![Letzter Lauf](bilder/letzter-lauf.png)

Erkannt werden die Ausgaben von Java, Maven, Python, Node, TypeScript, gcc und clang, Go, Rust, C#, PowerShell und Bash.

## Lange Befehle

Dauert ein Befehl länger als zehn Sekunden und du bist in einem anderen Tab, meldet sich Nox, wenn er fertig ist. Die Zeit ist einstellbar.
