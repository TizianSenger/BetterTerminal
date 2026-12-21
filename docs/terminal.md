# Terminal

## Shells

Gimbal findet PowerShell 7, Windows PowerShell, Git Bash, die Eingabeaufforderung und installierte WSL-Distributionen von selbst. Welche beim `+` aufgeht, legst du unter **Settings → Terminal** fest.

| | PowerShell | Git Bash | cmd | WSL |
|---|---|---|---|---|
| Explorer folgt dem `cd` | ja | ja | ja | ja |
| [Git-Infos im Prompt](git.md) | ja | ja | nein | ja |
| Erkennt fehlgeschlagene Befehle | ja | ja | nein | ja |

In WSL gilt das für Bash, zsh und fish. Gimbal ändert dafür nichts an deinen Einstellungen in Linux, sondern gibt der Shell beim Start eigene Skripte mit. In einem Git-Ordner erscheint der Prompt dort rund 0,15 Sekunden später. Mit zsh und fish ist das noch nicht auf einem echten System geprüft.

## Ordner wechseln

- `cd` im Terminal nimmt den Explorer mit.
- Ein Doppelklick auf einen Ordner im Explorer wechselt im Terminal. Läuft dort gerade ein Programm, bleibt es unberührt.
- `Ctrl+Shift+O` springt zu häufig benutzten Ordnern. Du kannst auch einen Pfad eintippen, Gimbal ergänzt ihn.

## Befehle als Blöcke

![Erfolgreiche und fehlgeschlagene Befehle mit Aktionen](bilder/bloecke.png)

Gimbal fasst jeden Befehl mit seiner Ausgabe zu einem Block zusammen. Es bleibt deine normale PowerShell oder Git Bash.

| Rand | Bedeutung |
|---|---|
| Akzentfarbe | läuft gerade, rechts zählt die Zeit |
| gedämpftes Grün | erfolgreich |
| Rot | fehlgeschlagen, rechts steht der Exit-Code |
| Grau | mit `Ctrl+C` abgebrochen, oder Ergebnis unbekannt (cmd meldet keins) |

Fährst du mit der Maus über einen Block, erscheinen rechts seine Aktionen: Fehlerstellen zeigen, noch einmal ausführen, Ausgabe kopieren, Befehl kopieren. Scrollst du durch eine lange Ausgabe, bleibt der Befehl oben stehen. Ein Klick darauf springt an seinen Anfang.

| Aktion | Kürzel |
|---|---|
| Zum vorigen / nächsten Befehl | `Ctrl+↑` / `Ctrl+↓` |
| Auswahl aufheben, zurück zum Prompt | `Esc` |
| Befehl noch einmal ausführen | `Ctrl+Shift+R` |
| Ausgabe des Befehls kopieren | `Ctrl+Shift+Y` |

Ohne ausgewählten Block gelten die letzten beiden für den letzten Befehl. Abschalten kannst du sie unter **Settings → Terminal**.

## Kopieren, einfügen, suchen

| Aktion | Kürzel |
|---|---|
| Kopieren | `Ctrl+C` mit markiertem Text, sonst bricht es den Befehl ab |
| Einfügen | `Ctrl+V` |
| Suchen | `Ctrl+Shift+F` |
| Wort / Zeile markieren | Doppelklick / Dreifachklick |
| Blättern | Mausrad oder `Shift+Bild auf/ab` |

Vor dem Einfügen mehrerer Zeilen fragt Gimbal nach, wenn die Shell sie sofort ausführen würde. Dateien lassen sich ins Terminal ziehen, ihr Pfad wird eingefügt.

## Links und Dateien öffnen

`Ctrl+Klick` öffnet:

- Webadressen im Browser,
- Pfade im Editor, auch mit Zeile wie `src/App.java:12`,
- Stellen aus Fehlermeldungen wie `at demo.App.main(App.java:55)`. Gimbal sucht die Datei im Projekt.

## Fehlerstellen sammeln

Schlägt ein Befehl fehl, liest Gimbal die Fehlerstellen aus der Ausgabe. `Ctrl+Shift+M` zeigt sie unter **Last run**, ein Klick springt in die Datei.

![Letzter Lauf](bilder/letzter-lauf.png)

Erkannt werden die Ausgaben von Java, Maven, Python, Node, TypeScript, gcc und clang, Go, Rust, C#, PowerShell und Bash.

## Lange Befehle

Dauert ein Befehl länger als zehn Sekunden und du bist in einem anderen Tab, meldet sich Gimbal, wenn er fertig ist. Die Zeit ist einstellbar.
