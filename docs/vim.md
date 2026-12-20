# Vim-Modus

Ab Werk aus. Ein- und ausschalten mit `Alt+Shift+V`, mit einem Klick auf **VIM** unten rechts oder unter **Settings → Editor → Vim mode**. Das Kürzel lässt sich unter **Settings → Shortcuts** ändern.

Unten rechts steht immer der Stand: **VIM off**, sonst der Modus, zum Beispiel **VIM · NORMAL** oder **VIM · INSERT**. Angefangene Befehle und laufende Makroaufnahmen erscheinen daneben.

## Was geht

| Bereich | Tasten |
|---|---|
| Bewegen | `h j k l`, `w b e ge` und groß, `0 ^ $ g_`, `f F t T ; ,`, `gg G 12G`, `{ }`, `%`, `H M L`, `Ctrl+D/U/F/B` |
| Ändern | `d c y > <`, `gu gU g~`, `gc` (Kommentar), dazu jede Bewegung; `x X s S D C Y r R J ~ p P`, `Ctrl+A/X` zählt hoch und runter |
| Textobjekte | `iw aw`, `i" a"`, `i( a(`, `i{`, `i[`, `i<`, `it at`, `ip ap` |
| Einfügen | `i I a A o O gi`, auch mit Zahl |
| Auswahl | `v V`, `o`, `gv`; Blockauswahl mit `Ctrl+V` oder `Ctrl+Q`: `d y c r ~ u U`, `I` und `A` schreiben in alle Zeilen, `# Vim-Modus

Ab Werk aus. Ein- und ausschalten mit `Alt+Shift+V`, mit einem Klick auf **VIM** unten rechts oder unter **Settings → Editor → Vim mode**. Das Kürzel lässt sich unter **Settings → Shortcuts** ändern.

Unten rechts steht immer der Stand: **VIM off**, sonst der Modus, zum Beispiel **VIM · NORMAL** oder **VIM · INSERT**. Angefangene Befehle und laufende Makroaufnahmen erscheinen daneben.

## Was geht

| Bereich | Tasten |
|---|---|
| Bewegen | `h j k l`, `w b e ge` und groß, `0 ^ $ g_`, `f F t T ; ,`, `gg G 12G`, `{ }`, `%`, `H M L`, `Ctrl+D/U/F/B` |
| Ändern | `d c y > <`, `gu gU g~`, `gc` (Kommentar), dazu jede Bewegung; `x X s S D C Y r R J ~ p P`, `Ctrl+A/X` zählt hoch und runter |
| Textobjekte | `iw aw`, `i" a"`, `i( a(`, `i{`, `i[`, `i<`, `it at`, `ip ap` |
| Einfügen | `i I a A o O gi`, auch mit Zahl |
 bis zum Zeilenende, `O` tauscht die Seite, `p` fügt einen kopierten Block spaltenweise ein |
| Suchen | `/ ? n N * #`; Großbuchstaben im Muster beachten die Schreibweise |
| Einklappen | `za` Abschnitt, `zM` alles zu, `zR` alles auf |
| Wiederholen | `.`, `u`, `Ctrl+R`, Makros mit `qa … q`, `@a`, `@@` |
| Merken | Register `"a`, Marken `ma 'a`, Sprünge `Ctrl+O` und `Ctrl+I` |
| Code | `gd` Definition, `gr` Verwendungen, `]d [d` nächstes und voriges Problem |
| Fenster | `gt gT` Tabs, `Ctrl+W w` andere Hälfte, `Ctrl+W v` teilen |
| Befehle | `:w :q :q! :wq :e Datei :12 :%s/alt/neu/g :2,5d :noh` |

Im Explorer und in Listen gehen `j k h l g G`.

## Was anders ist als in Vim

- Was du mit `y` kopierst, liegt auch in der Zwischenablage von Windows. Gelöschtes nicht, es kommt nur mit `p` zurück. Kopierst du danach etwas in einem anderen Programm, fügt `p` das ein.
- `Ctrl+S`, `Ctrl+P` und `Ctrl+C` bleiben wie gewohnt. Im Normalmodus gehen `Ctrl+A/B/D/E/F/I/O/Q/R/U/V/W/X/Y` an Vim, `Ctrl+V` also an die Blockauswahl; eingefügt wird dort mit `p`. Ohne Vim-Modus fügt `Ctrl+V` wie immer ein.
- Nicht dabei: Rückfragen bei `:s` (`c`), eine eigene `vimrc`. In der Blockauswahl zählen Zeichen, nicht Bildschirmspalten; ein Tab ist also eine Spalte breit.
- `=` formatiert die ganze Datei mit dem Sprachserver.

Im Terminal gilt der Modus nicht. Dort entscheidet die Shell, und das echte `vim` läuft wie immer.
