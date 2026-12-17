# Editor

![Editor mit Fehler und Problemliste](bilder/editor.png)

Dateien öffnest du per Doppelklick im Explorer, mit `Ctrl+P` oder per `Ctrl+Klick` im Terminal.

Alle Kürzel auf dieser Seite sind die Voreinstellung. Unter **Settings → Shortcuts** legst du eigene fest, etwa für Umbenennen oder die Projektsuche.

## Schreiben

| Aktion | Kürzel |
|---|---|
| Speichern | `Ctrl+S` |
| Suchen / Ersetzen | `Ctrl+F` / `Ctrl+H` |
| Gehe zu Zeile | `Ctrl+G` |
| Zeile oder Auswahl verdoppeln | `Ctrl+D` |
| Abschnitt ein-/ausklappen | Pfeil neben der Zeilennummer oder `Ctrl+Shift+-` |
| Zeilen verschieben | `Alt+↑` / `Alt+↓` |
| Kommentar an/aus | `Ctrl+#` (deutsche Tastatur), sonst `Ctrl+/` |
| Ein-/Ausrücken | `Tab` / `Shift+Tab` |

In HTML, XML, CSS und Markdown setzt das Kürzel für Kommentare `<!-- -->` oder `/* */` um die Zeile oder Auswahl. Alles auf einmal klappst du mit den Befehlen **Editor: fold all** und **unfold all** ein und aus.

Wer Vim gewohnt ist, schaltet mit `Alt+Shift+V` den [Vim-Modus](vim.md) ein.

Zeichensatz und Zeilenenden einer Datei bleiben beim Speichern erhalten. Wurde die Datei inzwischen von einem anderen Programm geändert, fragt Gimbal vor dem Überschreiben.

## Code verstehen

Diese Funktionen kommen vom Sprachserver. Welche Sprache was kann, steht unter [Sprachen](sprachen.md).

| Aktion | Kürzel |
|---|---|
| Vorschläge | beim Tippen oder `Ctrl+Space` |
| Korrekturen und Umbauten | `Alt+Enter` |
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

## Markdown

![Markdown mit Vorschau](bilder/markdown.png)

Rechts oben schaltest du zwischen **Source**, **Split** und **Preview** um. In **Split** scrollt die Vorschau mit dem Quelltext mit.

- Tabellen teilen den Platz nach Inhalt auf, ohne Wörter zu zerreißen. Reicht die Breite nicht, lassen sie sich waagerecht schieben.
- Hinweise wie auf GitHub: `> [!NOTE]`, `[!TIP]`, `[!IMPORTANT]`, `[!WARNING]` und `[!CAUTION]`.
- Fährst du mit der Maus über Code, erscheint ein Knopf zum Kopieren.
- Bilder aus dem Netz lädt Gimbal nicht, statt ihrer steht dort ein Link. HTML wird nicht ausgeführt.

## Im ganzen Projekt suchen

![Projektsuche mit Treffern](bilder/suche.png)

`Ctrl+Shift+F` öffnet links die Suche. Ist im Editor Text markiert, sucht Gimbal gleich danach.

- Gesucht wird beim Tippen, im Git-Repository oder sonst im aktuellen Ordner.
- In Repositories zählen die Dateien, die Git kennt. Was in `.gitignore` steht, bleibt draußen. Sonst überspringt Gimbal Ordner wie `node_modules`, `target` und `build`.
- **Aa** beachtet Groß- und Kleinschreibung, **ab** sucht nur ganze Wörter, **.\*** erlaubt reguläre Ausdrücke.
- **Files to include** und **Files to exclude** nehmen Muster wie `*.java`, `src/` oder `src/**/*.ts`, mehrere mit Komma getrennt.
- Ein Klick auf einen Treffer öffnet die Datei und markiert die Stelle. Ein Klick auf den Dateinamen klappt die Treffer ein.
- Binärdateien und Dateien über 4 MB werden übersprungen. Nach 5000 Treffern hört die Suche auf.

Im Terminal sucht `Ctrl+Shift+F` in der Ausgabe. Dort hat das Terminal Vorrang.

### Ersetzen

`Ctrl+Shift+R` oder das Pfeil-Symbol über dem Suchfeld blendet **Replace with** ein. Die Liste zeigt dann an jeder Stelle den alten Text durchgestrichen und den neuen dahinter.

- **Replace all** ersetzt nach einer Rückfrage alles. Fährst du über eine Datei oder Zeile, erscheint ein Knopf nur für sie.
- Dateien, die im Editor offen sind, ändern sich dort und bleiben ungespeichert. Alle anderen ändert Gimbal direkt auf der Platte.
- **Undo** nimmt das letzte Ersetzen zurück, solange Gimbal läuft und die Dateien sich nicht wieder geändert haben.
- Hat sich eine Datei seit der Suche geändert, lässt Gimbal sie aus und sagt es.
- Bei regulären Ausdrücken stehen `$1` oder `${name}` für Gruppen, `$0` für den ganzen Treffer, `\n` für einen Umbruch und `$$` für ein Dollarzeichen.

Im Terminal wiederholt `Ctrl+Shift+R` den letzten Befehl.

## Wenn Gimbal abstürzt

Ungespeicherter Text ist nach dem nächsten Start wieder da, auch wenn die Datei inzwischen fehlt. Gimbal sichert ihn jede Sekunde in `C:\Users\<du>\.gimbal\drafts` und löscht ihn, sobald du speicherst oder verwirfst. `Ctrl+Z` führt zum Stand auf der Platte. Hat sich die Datei seitdem geändert, fragt Gimbal vor dem Überschreiben. Texte über 5 Millionen Zeichen sind ausgenommen.

## Nebeneinander arbeiten

`Alt+Shift+D` teilt die Ansicht. Rechts erscheint der zuletzt benutzte andere Tab, sonst ein neues Terminal. So hast du zum Beispiel Code und Terminal oder zwei Dateien nebeneinander.

| Aktion | Kürzel |
|---|---|
| Teilen / wieder zusammenlegen | `Alt+Shift+D` |
| In die andere Hälfte wechseln | `F6` oder Klick |
| Tab in die andere Hälfte schieben | `Alt+Shift+M` oder Rechtsklick auf den Tab |
| Tab in eine Hälfte legen | Tab aus der Leiste nach unten auf die linke oder rechte Hälfte ziehen |

Beim Ziehen zeigt eine farbige Fläche, wo der Tab landet. Ist die Ansicht noch nicht geteilt, teilt sie sich dabei. Schließt du den Tab einer Hälfte, wird die Ansicht wieder eins.

Beide Hälften teilen sich die Tab-Leiste. Der Tab mit dem Fokus ist wie gewohnt hervorgehoben, der in der anderen Hälfte hat oben eine graue Linie. Ein Klick auf einen Tab zeigt ihn in der Hälfte, in der du gerade arbeitest. Die Trennlinie lässt sich ziehen.

## Ausführen

`F5` speichert die Datei und startet sie im Terminal. Das geht für Java, JavaScript, Python, Go, Bash, PowerShell und Batch. Bricht das Programm ab, öffnet sich **Last run** mit den Fehlerstellen.

Ganze Projekte startest, baust und testest du mit den Knöpfen oben rechts, siehe [Starten, bauen, testen](ausfuehren.md).

## Was es nicht gibt

Einen Debugger mit Haltepunkten hat Gimbal nicht.
