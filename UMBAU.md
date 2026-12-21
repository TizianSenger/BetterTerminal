# UI-Umbau von Gimbal

Arbeitsdokument für den Umbau der Oberfläche. Wird nach jedem Schritt aktualisiert.

Zuletzt aktualisiert am 20.12.2026

---

## 1. Plan und Stand

**Alle Wünsche bis zum 20.12.2026 sind gebaut**, auch die beiden Punkte unter „Danach, nicht dringend“. Was seit dem 18.12. dazukam, steht im [Protokoll](#7-protokoll). Ideen für später stehen in [IDEEN.md](IDEEN.md).

**Prüfstand (20.12.2026, abends):** 527 Tests, kein Fehler, 15 übersprungen, weil hier Werkzeuge fehlen (etwa die Sprachserver für Rust, C/C++ und C#; mit `scripts/test-alle-sprachen.sh` laufen sie mit). Die Debugger für alle Sprachen sind einmal mit den echten Werkzeugen gelaufen. Zeilenabdeckung zuletzt gemessen am 20.12. mittags: 81,6 %. Der Offline-Test vom USB-Stick steht noch aus.

### Auftrag vom 17.12.2026

| # | Dein Wunsch | Stand |
|---|---|---|
| 15 | **Reset to defaults** in den Einstellungen | ✅ Knopf unten links in den Einstellungen, mit Rückfrage. Aufgaben, Startseite, Projektfarben, vertraute Projekte und Wetterort bleiben. Der alte Stand liegt danach als `settings.json.before-reset` daneben |
| 16 | **Schöneres Rechtsklick-Menü** am Companion | ✅ eigenes Menü in den Farben des Themes |
| 17 | **Vorschau bei Terminal und Editor** in den Einstellungen | ✅ im Editor-Beispiel kann man tippen |
| 18 | **Markdown-Vorschau besser**, vor allem die Tabellenspalten | ✅ auf Bildern geprüft (breit, schmal, hell), mit Tests abgesichert |
| 19 | **Wetter nach oben**, **Widgets frei platzieren** und einzeln in der Größe ziehen | ✅ fertig, deine gespeicherte Anordnung wird übernommen |
| 20 | **„Git-Leiste“ ausblenden oder minimieren** | ✅ beides gelöst: Die untere Leiste klappt zu einem Streifen ein, das Git-Panel rechts hat einen Schließen-Knopf |
| 21 | Abschluss | ✅ Tests, Qualitätsprüfung, Doku, Bilder, Paket |
| 9 | **Kacheln aussagekräftiger:** Branch, letzter Lauf fehlgeschlagen | ✅ fertig |
| – | **Repo aufräumen:** `gimbalModel3d` entfernt | ✅ fertig, `a058c8c` |

### Danach, nicht dringend

| # | Schritt | Stand | Aufwand | Warum |
|---|---|---|---|---|
| 11 | **Blöcke in WSL** | ✅ am 20.12.2026 in echtem Ubuntu 26.04 geprüft: Blöcke, Exit-Codes, neue Breite, `clear`, mehrzeilige Befehle | mittel | – |
| 12 | **Tabs in der Windows-Titelleiste** | ✅ am 20.12.2026: Gimbal hängt sich in die Fensterprozedur (wie Windows Terminal), Rand, Schatten, Aero Snap und Snap-Layouts bleiben; abschaltbar unter Appearance → Window | groß | – |

### Erledigt

| # | Schritt | Stand | Commit |
|---|---|---|---|
| 1 | Umbenennung zu Gimbal, englische Oberfläche, Qualitätsprüfung | ✅ fertig | `6c18ffa` |
| 2 | Projektsuche, Starten/Bauen/Testen, geteilte Ansicht, eigene Kürzel | ✅ fertig | `0da1008` |
| 3 | Feedback: Play-Knopf für Dateien, Python-Hinweis, Tabs ziehen, Kürzel-Abschnitte | ✅ fertig | `a4698e4` |
| 4 | UI/UX-Review mit Konkurrenzvergleich (Abschnitt 3 und 4) | ✅ fertig | – |
| 5 | Konzept (Abschnitt 5) | ✅ fertig | – |
| 6a | Fundament: Theme **Gimbal Ink**, **Horizon-Leiste** unten, Run-Steuerung aus der Tab-Leiste | ✅ fertig | `ca25e44` |
| 6b | **Spaces:** Tabs automatisch nach Projekt gruppiert, Space-Leiste links statt Icon-Leiste, Explorer/Suche als Umschalter | ✅ fertig | `0df7af4` |
| 6c | **Command Blocks:** jeder Befehl im Terminal als Block mit Status, Dauer, Aktionen, Springen | ✅ fertig | `04a62d4` |
| 6d | **Startseite** als Übersicht der Spaces statt Wetter-Dashboard | ✅ fertig | `155cb95` |
| 6e | Feinschliff: eindeutige Tab-Namen, leere Zustände, helle Themes, Beschriftungen | ✅ fertig | `155cb95` |
| 7 | Tests, Doku-Bilder, Paket, Commit und Push | ✅ fertig | `155cb95` |
| 10 | Reste aus dem Review: kurzer Prompt, beschriftete Run-Knöpfe, Seitenleisten machen früher Platz | ✅ fertig | `b0c1d7a` |
| 8 | Offene Tabs je Projekt nach dem Neustart wiederherstellen | ✅ fertig | `160538e` |
| 13 | Neues App-Icon nach dem Gimbal-Roboter | ✅ fertig | `160538e` |
| 14 | **Companion:** der Roboter lebt auf dem Desktop und spiegelt die Arbeit | ✅ fertig | `1bb1df7` |

### Vorher und nachher

| Vorher | Nachher |
|---|---|
| ![Startseite vorher](docs/bilder/umbau/vorher-startseite.png) | ![Startseite nachher](docs/bilder/startseite.png) |
| ![Terminal vorher](docs/bilder/umbau/vorher-terminal.png) | ![Terminal nachher](docs/bilder/bloecke.png) |
| ![Editor vorher](docs/bilder/umbau/vorher-editor.png) | ![Editor nachher](docs/bilder/editor.png) |

## 2. Auftrag

Aus deinen Nachrichten vom 16. und 17.12.2026:

- Die Anwendung aus Sicht eines professionellen Human-Interface-Engineers prüfen: was gut ist, was nicht, und was man besser machen sollte.
- Mit großen Konkurrenzprodukten vergleichen: Wie lösen die das, welche Probleme haben sie?
- Die gefundenen Punkte angehen, ohne viele Hin-und-her-Runden.
- Einen grundlegenden Umbau der Oberfläche: „Es muss viel besser und schöner werden.“ Es fehlt der Wow-Faktor.
- Kein VS-Code-Klon. Gimbal braucht ein echtes Alleinstellungsmerkmal.
- Transparenz: ein Plan mit Reihenfolge und Stand, und diese Datei.

Rahmen aus früheren Wünschen, der weiter gilt:

- ruhige, dichte Optik, nichts „Gevibecodetes“, wenig Lila, sparsam mit Karten und Symbolen
- läuft offline und im Firmennetz, kein Konto, keine Cloud
- Oberfläche englisch; Code-Kommentare und diese Doku deutsch

## 3. Review: Was gut ist, was nicht

Grundlage: alle Ansichten aus der automatischen UI-Tour (45 Bilder, dunkles und helles Theme, schmales Fenster) und dein Screenshot mit asdf.py.

### Gut

- **Befehlspalette, Projektsuche, Problemliste:** sauber und schnell, auf Augenhöhe mit VS Code.
- **Git-Stand im Prompt** (`(main) ↑2 1 staged`): direkter als bei allen Konkurrenten, aber unauffällig.
- **Git-Panel:** gut lesbar, klare Abschnitte.
- **Theme-Auswahl mit Vorschau:** man sieht die Wirkung sofort.
- **Fehlerstellen aus der Terminal-Ausgabe** sind anklickbar: stark, aber versteckt.

### Nicht gut

| Problem | Wo | Gewicht | Gelöst |
|---|---|---|---|
| **Kein eigenes Gesicht.** Icon-Leiste links, Explorer, Tabs oben, Panel rechts, graue Flächen, blaue Linie: Aufbau und Optik von VS Code. | überall | hoch | ✅ 6a, 6b |
| **Das Terminal, der Kern, ist das unscheinbarste Element.** Befehle und Ausgaben laufen ineinander, Erfolg oder Fehler sieht man nicht, der lange Prompt bricht um. | Terminal | hoch | ✅ 6c, Prompt in 10 |
| **Run-Leiste sieht aus wie ein weiterer Tab** („Main.java ▷“ direkt neben dem Tab „Main.java“). | Tab-Leiste | hoch | ✅ 6a |
| **Kontext verstreut:** Statuszeile nur im Editor, Branch im Git-Panel, Projekt oben rechts, Ordner im Explorer. | überall | mittel | ✅ 6a |
| **Startseite ist ein Wetter-Dashboard.** Große, leere Karten; die Uhr nimmt ein Viertel ein; Projekte stehen ganz unten. Wirkt wie eine Vorlage. | Home | mittel | ✅ 6d |
| **Gleichnamige Tabs** (zweimal „demo“ oder „src“), im schmalen Fenster „demo-…“. | Tabs | mittel | ✅ 6e |
| **Symbol-Leisten ohne Text** (6 Mini-Icons im Explorer) und **leere Formulare** (Commit-Knopf ohne Repository). | Panels | mittel | ✅ 6e, 10. Die Aktionen an den Blöcken bleiben Symbole mit Text unter der Maus, sonst verdecken sie die Ausgabe. |
| **Helle Themes:** beige auf beige, zu wenig Tiefe. | Paper, Daylight | niedrig | ✅ 6e |
| **Schmales Fenster:** die Seitenleisten bleiben, der Inhalt wird winzig. | Layout | niedrig | ✅ 10 |

## 4. Konkurrenzvergleich

Die erste Fassung hatte ich aus dem Gedächtnis geschrieben. Am 17.12.2026 habe ich die wichtigsten Aussagen nachgeprüft und korrigiert; die Quellen stehen unten. Was dort keine Quelle hat, ist meine Einschätzung.

| Produkt | Was es gut löst | Wo es schwächelt | Was Gimbal daraus macht |
|---|---|---|---|
| **Windows Terminal** | schnell, Tabs und Panes; kann Befehle markieren und ihre Ausgabe auswählen [1] | Markierungen muss man in Einstellungen und Shell-Profil selbst einrichten [1]; kein Explorer, Editor oder Git | Blöcke ohne Einrichtung; Projekte, Git und Editor eingebaut |
| **Warp** | Befehle als **Blöcke**, moderne Eingabe; seit Ende 2024 ohne Anmeldung nutzbar [2], Grundfunktionen auch offline [3] | Beim ersten Start ist Internet nötig; Agent, Drive und Teilen brauchen die Cloud [3] | Blöcke in der echten Shell, vom ersten Start an offline |
| **VS Code** | Erweiterungen, Suche, Statusleiste; das Terminal zeigt Erfolg und Fehler je Befehl und hält den Befehl beim Scrollen oben fest [4] | Das Terminal ist ein Nebenpanel; mehrere Projekte gehen nur über Multi-Root-Workspaces, deren Tabs sich mischen | Terminal im Mittelpunkt, Tabs getrennt nach Projekt |
| **IntelliJ IDEA** | Run-Widget, starke Java-Unterstützung; mehrere Projekte über Workspaces möglich [5] | Workspaces muss man anlegen [5]; schwer, langsamer Start | Run/Build/Test ohne Import, Spaces entstehen von selbst |
| **Zed** | schnell, ruhige Typografie; seit Oktober 2025 stabil für Windows [6] | Terminal ist Nebensache | ruhige Optik als Vorbild, aber Terminal zuerst |
| **Arc** (Browser, als Muster) | Arbeitsbereiche mit eigener Farbe | – | Spaces für Projekte, automatisch zugeordnet |

**Was ich korrigiert habe**

- „Warp will ein Konto“ stimmt seit Ende 2024 nicht mehr.
- „VS Code und IntelliJ können nur ein Projekt pro Fenster“ war falsch.
- Befehlsmarkierungen im Terminal gibt es auch in VS Code und Windows Terminal. Command Blocks allein sind also **kein** Alleinstellungsmerkmal.

**Fazit:** Neu ist nicht ein einzelnes Merkmal, sondern die Verbindung: ein Terminal als Hauptsache, das Projekte **von selbst** erkennt und trennt, Befehle ohne Einrichtung als Blöcke zeigt und Editor, Git sowie Run/Build/Test gleich mitbringt, komplett offline. Am eigenständigsten sind die automatischen Spaces. Dort lohnt sich der weitere Ausbau am meisten.

**Quellen**

1. [Shell-Integration in Windows Terminal](https://learn.microsoft.com/en-us/windows/terminal/tutorials/shell-integration)
2. [Warp: Lifting the login requirement](https://warp.dev/blog/lifting-login-requirement)
3. [Warp offline verwenden](https://docs.warp.dev/support-and-community/troubleshooting-and-support/using-warp-offline/)
4. [Shell-Integration in VS Code](https://code.visualstudio.com/docs/terminal/shell-integration)
5. [Workspaces in IntelliJ IDEA](https://www.jetbrains.com/help/idea/workspaces.html)
6. [Zed für Windows](https://zed.dev/blog/zed-for-windows-is-here)

## 5. Konzept: „Gimbal hält die Orientierung“

Ein Gimbal stabilisiert und hält den Horizont. Daraus folgen drei Merkmale:

1. **Spaces:** Gimbal erkennt Projekte (Git-Repository oder Projektdatei) und ordnet Terminals und Dateien automatisch zu. Links steht eine farbige Kachel pro Projekt, mit dem Branch darunter und Punkten für „Befehl läuft“, „letzter Lauf fehlgeschlagen“ und „Ungespeichertes“. Die Tab-Leiste zeigt nur die Tabs des aktiven Projekts. Mehrere Repositories in einem Fenster, ohne Ordnungsarbeit.
2. **Command Blocks:** Jeder Befehl im Terminal bekommt einen farbigen Rand (läuft / ✓ / ✗) und die Dauer. Dazu Aktionen (wiederholen, Ausgabe kopieren, zu den Fehlern) und Springen mit `Ctrl+↑/↓`. Die Shell bleibt die echte PowerShell oder Bash.
3. **Horizon-Leiste:** unten eine Leiste für das ganze Fenster mit Ort, Branch, Projekt samt Run/Build/Test sowie Zeile und Spalte im Editor. Die Tab-Leiste ist nur noch für Tabs da.

Optisch:

- **Gimbal Ink** als neues Standard-Theme, abgeleitet vom Logo: tiefes Tintenblau, Mint-Grün aus dem `>_`-Prompt als Akzent, Ring-Blau als zweiter Akzent, kein Lila.
- Die Fenster-Chrome ist **dunkler** als der Inhalt, damit Code und Terminal hervortreten.

## 6. Entscheidungen und offene Fragen

- Bisherige Nutzer von „Gimbal Dark“ werden einmalig auf „Gimbal Ink“ umgestellt. Gimbal Dark bleibt wählbar.
- Ein Terminal gehört zu dem Projekt, in dem es geöffnet wurde. Wechselt es per `cd` in ein anderes Projekt, zieht es in dessen Space um. Ist es der aktive Tab, wechselt die Ansicht mit, es verschwindet also nie etwas vor deinen Augen.
- Startseite, Einstellungen und andere Tabs ohne Ordner gelten in allen Spaces.
- Der Temp-Ordner gilt nie als Projekt, genau wie der Benutzerordner.

**Entschieden: der Ordner mit dem 3D-Modell**

- `gimbalModel3d/` ist weg. Die App hatte alles Nötige schon übernommen; der Quelltext der Figur liegt jetzt in `scripts/companion`, 3D-Modell und Vorschau lassen sich daraus neu erzeugen.
- In der Git-Historie bleibt der alte Ordner (rund 48 MB). Ihn auch dort zu entfernen, hieße die Historie umzuschreiben.

## 7. Protokoll

- **17.12.2026:** Review und Konzept fertig.
- **17.12.2026, 6a:** Gimbal Ink ist neuer Standard (Gimbal Dark wird einmalig umgestellt, bleibt aber wählbar). Die Horizon-Leiste unten zeigt Ort, Branch, Projekttyp mit Run/Build/Test sowie Fehler, Zeile/Spalte, Kodierung und Sprache des Editors. Die Statuszeile im Editor entfällt; die Run-Steuerung steht nicht mehr in der Tab-Leiste.
- **17.12.2026, 6b:** Spaces. Links steht eine Kachel je Projekt (Repository oder Ordner mit Projektdatei), der Home-Space sammelt den Rest. Die Tab-Leiste zeigt nur die Tabs des aktiven Projekts. Ein Punkt an der Kachel heißt: dort läuft ein Befehl; ein zweiter: dort liegt Ungespeichertes. `Ctrl+Bild ab/auf` wechselt den Space. Dateien und Suche teilen sich die linke Leiste über einen Umschalter. Ein Klick auf den Branch unten öffnet das Git-Panel. Projektfarben enthalten bewusst kein Rot oder Gelb, weil das Fehler und Warnung bedeutet.
- **17.12.2026, 6c:** Command Blocks für PowerShell, Git Bash und cmd.
  - **Rand:** Mint heißt läuft, gedämpftes Grün heißt erfolgreich, Rot heißt fehlgeschlagen, Grau heißt abgebrochen oder unbekannt (cmd meldet keinen Exit-Code).
  - **Ergebnis rechts:** Dauer ab einer Sekunde, bei Fehlern immer, z. B. `✗ exit 1 · 61 ms`. Kurze erfolgreiche Befehle bleiben ohne Zahl, damit es ruhig bleibt.
  - **Aktionen unter der Maus:** Fehlerstellen zeigen, wiederholen, Ausgabe kopieren, Befehl kopieren.
  - **Lange Ausgaben:** Der Befehl bleibt oben stehen; ein Klick springt zu seinem Anfang.
  - **Tasten:** `Ctrl+↑/↓` von Befehl zu Befehl, `Ctrl+Shift+R` wiederholen, `Ctrl+Shift+Y` Ausgabe kopieren. Abschaltbar unter Settings → Terminal.
- **17.12.2026, 6d:** Neue Startseite. Oben Datum und kompaktes Wetter, darunter die Projekte mit Farbe, Branch, offenen Änderungen und letztem Besuch, daneben die letzten Dateien. Ein Klick wechselt in den Space. Widgets bleiben darunter frei anordenbar. Wer die alte Standard-Anordnung nie geändert hatte, bekommt einmalig die neue; eigene Anordnungen bleiben.
- **17.12.2026, 6e:** Feinschliff.
  - Gleichnamige Tabs zeigen ihren Ordner (`java/demo`) oder eine Nummer (`demo 2`).
  - Ohne Repository zeigt das Git-Panel eine Erklärung und **Create repository** statt ausgegrauter Felder.
  - Der Explorer hat drei Knöpfe statt sechs; der Rest steht mit Text in einem Menü.
  - Paper und Daylight: Der Inhalt ist heller als der Rahmen, damit nicht mehr Beige auf Beige liegt.
- **17.12.2026, Nachtrag:** Diese Datei überarbeitet. Konkurrenzvergleich nachgeprüft und korrigiert, Vorher/Nachher-Bilder ergänzt, offene Entscheidungen eingetragen.
- **17.12.2026, 10:** Korrektur: Zwei Punkte aus dem Review hatte ich zu früh abgehakt, sie waren nur teilweise gelöst. Jetzt fertig:
  - Lange Pfade werden im Prompt vorn gekürzt, damit er mit den Git-Infos in eine Zeile passt (PowerShell und Git Bash).
  - Run, Build und Test sind beschriftet, solange die Leiste breit genug ist.
  - Die Seitenleisten weichen, sobald dem Inhalt weniger als 600 statt 420 Pixel bleiben. Dabei behoben: Eine Leiste konnte offen bleiben, wenn das Fenster während ihrer Animation schmal wurde.
- **17.12.2026, 8:** Dateien und Terminals sind nach dem Neustart wieder offen, jeweils in ihrem Space. Shells und Sprachserver starten erst, wenn man den Tab ansieht, damit der Start schnell bleibt. Die Liste wird laufend gespeichert und übersteht auch einen Absturz.
- **17.12.2026, 13:** Neues Icon: der Kopf des Gimbal-Roboters mit `>_` als Gesicht, flach gezeichnet. Das alte (dünne Ringe auf dunklem Verlauf) war klein nicht lesbar. Verglichen habe ich fünf Entwürfe in allen Größen auf heller und dunkler Taskleiste. Gezeichnet wird es von `scripts/icon/GimbalIcon.java`, jede Größe eigens.
- **17.12.2026, behoben:** Lag im Benutzer- oder Temp-Ordner eine vergessene `package.json`, hielt der Sprachserver den ganzen Ordner für das Projekt und fragte dafür nach Vertrauen. Solche Ordner gelten jetzt nie als Projekt.
- **17.12.2026, 14:** Companion eingebaut, Quelltext der Figur in `scripts/companion`. Er reagiert auf Builds, Tests, Befehle, Commit, Push, Konflikte und Suche, auch wenn man sie selbst ins Terminal tippt. Bei Musik setzt er Kopfhörer auf. Farbe, Verhalten und Größe stehen unter Settings → Companion, die Größe für jeden Monitor einzeln. Ab Werk ist er aus. Einzelheiten in [docs/companion.md](docs/companion.md).
- **17.12.2026, 18:** Markdown-Vorschau fertig. Beim Ansehen gefunden und behoben: Das Feld mit Sprache und Kopierknopf verdeckte lange Codezeilen, es erscheint jetzt erst unter der Maus.
- **17.12.2026, 19:** Startseite aus frei platzierbaren Widgets.
  - **Ziehen:** Ein Umriss zeigt den Platz. Was im Weg ist, weicht auf dem kürzesten Weg aus, nach oben oder unten; der Rest bleibt stehen. Am Rand scrollt die Seite mit. Die Rechnung steht in `home/Grid`, das Ziehen in `home/Dashboard`.
  - **Projects** und **Recent files** sind jetzt Widgets. Wer eine eigene Anordnung hatte, bekommt sie unter Wetter und Uhr dazu (Einstellungen Version 6).
  - **Breite:** bis 8 Spalten. Im schmalen Fenster wird nur die Anzeige umgebrochen.
  - Das kleine Wetter oben rechts erscheint nur, wenn das Wetter-Widget fehlt.
- **17.12.2026, 20:** Untere Leiste ausblendbar: Pfeil ganz rechts, Befehl **View: show or hide bottom bar** (ohne Kürzel, in den Einstellungen belegbar) oder **Settings → Appearance → Bottom bar**. Das Git-Panel hat ein `×`.
- **17.12.2026, 9:** Unter jeder Projektkachel steht der Branch, auch bei Projekten im Hintergrund (Abfrage alle 20 Sekunden, solange das Fenster vorn ist). Ein roter Punkt heißt: Der letzte Build, Test oder Start schlug fehl. Andere Befehle zählen bewusst nicht, sonst wäre er nach jedem `grep` ohne Treffer rot.
- **17.12.2026, zehn Bug-Runden:** Jede Runde nahm sich einen Bereich vor: lesen, Fehler beheben, Tests, Commit. Die wichtigsten Funde:

  | Runde | Bereich | Behoben |
  |---|---|---|
  | 1 | Fenster, Tabs, Speichern | Schnelles Enter in der Palette führte den falschen Treffer aus; dieselbe Datei öffnete zwei Tabs; kaputte Erweiterungen oder Verlaufsdateien verhinderten den Start |
  | 2 | Terminal | Zwei schnelle Befehle kamen sich in die Quere; gleich geschlossene Terminals ließen eine Shell zurück; Netzwerkpfade in der Ausgabe lösten Anmeldungen an fremden Rechnern aus |
  | 3 | Editor, Markdown | Nachladen überschrieb Getipptes; gemischte Zeilenenden änderten beim Speichern die ganze Datei; viele Warnungen bremsten das Tippen |
  | 4 | Sprachserver | Abgeschaltete und untätige liefen weiter (Java bis 1 GB); Umbenennen während des Tippens zerschoss den Text |
  | 5 | Git | Automatischer Abruf konnte in fremden Repositorys Programme starten; offene Dateien folgten dem Branch-Wechsel nicht |
  | 6 | Explorer, Betrachter | Umbenennen ließ offene Tabs am alten Pfad; geschützte PDFs fragten schon beim Start nach dem Passwort |
  | 7 | Suche, Projekte | Ausdrücke wie `(a+)+$` rechneten ewig weiter; npm-Skripte mit Leerzeichen liefen nicht |
  | 8 | Startseite, Einstellungen | Wetter veraltete, solange die Seite offen blieb; zuletzt getippte Notizen gingen beim Beenden verloren |
  | 9 | Companion | Er schraubte nach einem geschlossenen Terminal ewig weiter und blieb auf abgesteckten Monitoren |
  | 10 | Gepackte App, eigene Korrekturen | Es gab kein Protokoll, jetzt `.gimbal\logs`; vier Fehler in den Korrekturen der Runden 1 bis 9 |

  Nebenbei neu: `Ctrl+Mausrad` zoomt in Terminal und Editor.
- **17.12.2026, aus IDEEN.md:**
  - **Git-Panel:** Änderungen verwerfen (der alte Stand geht in den Papierkorb), letzten Commit ergänzen, Stash.
  - **Entwürfe:** Ungespeicherter Text übersteht einen Absturz (`editor/Drafts`).
  - **Ersetzen im ganzen Projekt:** mit Vorschau, einzeln oder alles, und mit **Undo**.
  - **Nur ein Gimbal je Profil:** Ein zweiter Start holt das offene Fenster nach vorn.
  - **Dabei behoben:** `git commit --amend` im Terminal aktualisierte den Verlauf im Panel nicht; ein Klick auf `+` oder `−` neben einer Datei öffnete auch ihren Unterschied; die Projektsuche fand Umlaute in alten Windows-Dateien nicht und übersah Ungespeichertes.
- **17.12.2026, Vim und Ideen für Terminal und Editor:**
  - **Vim-Modus** im Editor, ab Werk aus. Umschalten mit `Alt+Shift+V` oder unten rechts, wo auch der Modus steht. Siehe [docs/vim.md](docs/vim.md). Der Kern (`editor/Vim`) kennt kein JavaFX und wird mit Tastenfolgen getestet.
  - **Oberfläche:** fester Git-Knopf in der linken Leiste, der das Panel auch bei schmalem Fenster öffnet; Run, Build und Test stehen oben rechts neben den Tabs statt unten.
  - **Editor:** Abschnitte einklappen, Kommentare in HTML, XML, CSS und Markdown, Auswahl verdoppeln, Unterschiede nebeneinander, Java-Datei umbenennen zieht Klasse und Verweise mit.
  - **Terminal:** Bricht die Shell ab, bleibt die letzte Ausgabe stehen; mehrzeilige Befehle werden ganz wiederholt; beim Markieren scrollt es am Rand weiter; Eingabefenster für Chinesisch, Japanisch und Koreanisch.
- **17.12.2026, Debugger und WSL:**
  - **Debugger für Java** (`debug`): Haltepunkte, Schritte, Aufrufe, Variablen, Werte unter der Maus, Halt bei nicht abgefangenen Ausnahmen, Anhängen an laufende Programme. Er nutzt JDI aus dem JDK, braucht also nichts Zusätzliches. Siehe [docs/debugger.md](docs/debugger.md).
  - **Blöcke in WSL** mit Bash, der Explorer folgt dort auch. Geprüft mit demselben Skript in Git Bash, weil WSL auf diesem Rechner erst nach einem Neustart läuft.
  - **Bug-Runde:** Zufällige Tastenfolgen fanden zwei Abstürze im Vim-Kern. Ein gespeicherter Haltepunkt rutschte beim Öffnen der Datei ans Ende. Haltepunkte konnten sich beim Speichern überholen. Die Reiter unten wurden bei wenig Platz unlesbar.
- **18.12.2026, Debugger für mehr Sprachen, Einzeltests, Git-Vertrauen:**
  - **Debugger für Python, JavaScript, TypeScript und Go.** Gimbal spricht jetzt das Debug Adapter Protocol (`debug/DapClient`, `DapSession`), Java bleibt bei JDI; beide stecken hinter `debug/Backend`, Leiste, Haltepunkte und Tasten sind dieselben. debugpy und js-debug liegen im Paket (`scripts/servers/debug.json`, geholt von `fetch-bundle.ps1`), Go braucht Delve. Das Programm läuft wie bei Java im Terminal.
  - **Einzelne Tests:** ▶ neben jedem Test, » neben der Testklasse (`run/TestFinder`). JUnit mit Maven und Gradle, pytest, unittest, Go, Vitest, Jest, node:test. Befehl **Run: test at cursor**.
  - **Git-Vertrauen:** Starten Einstellungen oder Hooks eines Repositorys Programme, ruft Gimbal dort Git erst nach **Trust repository** auf. Dieselbe Liste wie für die Sprachserver.
  - **Dabei gefunden:** js-debug meldet sich zweimal als bereit, beim zweiten Setzen gingen die Haltepunkte verloren. Delve hält unter Windows nicht bei einem `panic`, Gimbal setzt deshalb selbst einen Haltepunkt auf `runtime.fatalpanic`. Im Temp-Ordner liegt ein PNG namens `package.json` (`%TEMP%\package.json`, vom 17.12. um 01:10, nicht aus Gimbal), an dem jedes Node-Programm darunter scheitert. Nicht gelöscht, weil unklar ist, woher es kommt; wer es nicht braucht, löscht es.
  - **WSL:** Ubuntu 26.04 ist installiert, die Blöcke ließen sich aber nicht prüfen: Ubuntu will beim ersten Start einen Linux-Benutzer mit Passwort.
- **17.12.2026, Prüfstand nach den Bug-Runden:** 237 Tests, kein Fehler. 10 davon wurden übersprungen, weil die Werkzeuge für Go, Rust, C/C++ und C# hier nicht installiert sind (`scripts/sprach-werkzeuge.sh` lädt sie, rund 2 GB). PMD, CPD und SpotBugs melden nichts; zwei gewollte Muster stehen begründet in `scripts/quality/spotbugs-exclude.xml`. Der automatische Rundgang läuft ohne Fehler, `dist\Gimbal` ist neu gebaut und startet. Der Offline-Test vom USB-Stick steht seit dem Umbau aus.
- **20.12.2026, WSL, Titelleiste, Bug-Runde:** Blöcke in echtem Ubuntu 26.04 geprüft, Tabs in der Windows-Titelleiste. 464 Tests, kein Fehler, 11 übersprungen (Werkzeuge für Go, Rust, C/C++, C# und Python fehlen). Zeilenabdeckung 81,6 %, Zweige 65,1 % (vorher 80,5 % und 63,8 %). Gefundene und behobene Bugs: `ddp` im Vim-Modus fügte eine alte Zwischenablage ein; „Replace all“ und Änderungen von außen schoben Haltepunkte in eine Zeile; „New branch“ verschwand beim Tippen; `@DisplayName` mit Klammern versteckte den Test-Knopf. Vier wackelige Tests sind jetzt verlässlich.
- **20.12.2026, Debugger für C, C++, Rust und C#:** `debug/CompiledLaunch` übersetzt erst (clang/gcc, cargo/rustc, `dotnet build`), dann läuft lldb-dap bzw. netcoredbg als Server im Terminal und startet das Programm. netcoredbg liegt im Paket. C ist mit echtem lldb-dap geprüft (Haltepunkte, Schritte, Variablen, Ausdrücke, Absturz). Dabei gefunden: Ausdrücke gingen als `hover` an den Adapter, lldb-dap rechnet dort nicht, jetzt `watch`. Nach einem Absturz in nativem Code führte „Weiterlaufen“ unter Windows endlos dieselbe Anweisung aus, jetzt endet das Programm. C#: Ist nur die .NET-Laufzeit ohne SDK installiert, scheiterte der Bau mit einer wirren Meldung, jetzt sagt Gimbal, dass das SDK fehlt. Mit SDK baut Gimbal und verbindet sich, aber netcoredbg 3.2.0 stürzt im Server-Modus (`--server`) unter Windows direkt nach dem Ereignis `initialized` ab, ohne Meldung (geprüft mit `--engineLogging` und einem eigenen Probe-Client). 3.1.3 stürzt genauso ab. Gelöst mit `debug/DapRelay`: Die Brücke läuft im Terminal, lauscht auf dem Port, spricht mit netcoredbg über stdin/stdout und schreibt die `output`-Ereignisse ins Terminal. C# ist damit echt geprüft (Haltepunkte, Variablen, Ausdrücke, Schritte, Ausnahme, Ausgabe). Einschränkung: `Console.ReadLine` geht beim Debuggen nicht, stdin gehört netcoredbg. Rust ist echt geprüft (rustc 1.100, lldb-dap): Windows-GNU nahm den mingw-gcc aus llvm-mingw ohne libgcc, Gimbal nimmt dort jetzt den eigenen Linker von Rust; Vec und String zeigt lldb erst mit `lldb_lookup.py` aus der Rust-Installation; der Halt beim `panic` heißt in lldb `std::panicking::rust_panic`. Linux und Mac: lldb-dap wird auch bei Xcode, Homebrew und `/usr/lib/llvm-*` gesucht, Installationshinweise je System. 478 Tests, kein Fehler.
- **20.12.2026, Betrachter, Geschwindigkeit, Aktivität:** Die Leiste unten zeigt leise, was Gimbal von sich aus tut (`core/Activity`, `ui/ActivityView`; Erweiterungen melden über `app.activity`). PDF und Bilder laden neu, wenn sie sich ändern (`core/FileStamp` wartet, bis die Datei fertig geschrieben ist; sichtbare Tabs werden alle 2 s geprüft, im Hintergrund). Handyfotos stehen richtig herum (EXIF in `ui/Images`), SVG zeigt jsvg als Bild (externe Verweise gesperrt), das PDF-Passwort bleibt verdeckt (`Workspace.promptSecret`). Geschwindigkeit: AppCDS in beiden Build-Skripten (ungemessen, die Startzeit steht jetzt in der Leiste), Netzlaufwerke beim Öffnen und Wiederherstellen mit 300 ms Zeitlimit (`core/DiskCheck`, langsame Tabs kommen später), Sprachserver suchen Startbefehl und Projekt im Hintergrund (`Need.PREPARING`), Einstellungen werden gesammelt nach 300 ms geschrieben, abgestürzte Sprachserver starten bis zu dreimal in 5 Minuten von selbst neu.
- **20.12.2026, Projektgruppen:** Mehrere Ordner (etwa ein Repository fürs Frontend und eins fürs Backend) als ein Projekt, beschrieben in `name.gimbal.json` mit relativen Pfaden (`core/ProjectGroup`, offene Gruppen in `core/ProjectGroups` und `settings.files.groups`). Eine Kachel (`Spaces.rootOf` fragt zuerst die offenen Gruppen), Explorer mit allen Ordnern oben (`FileExplorer.showGroup`), Suche über alle (`ProjectSearch.roots`), **Run all** je Teil im eigenen Terminal (`Runner.runAll`), Repo-Umschalter im Git-Panel, Befehle `group.*` (`ui/GroupCommands`). Von Hand geänderte Gruppendateien werden neu gelesen. Auf Wunsch, weil viele Kollegen Frontend und Backend in getrennten Repositorys haben.
- **20.12.2026, Git und Vim aus IDEEN.md:** Merge-Konflikte in einer eigenen Ansicht auflösen (`git/Conflicts` liest die Marken samt `diff3`, `git/ConflictTab` zeigt je Konflikt beide Seiten, „Save and mark resolved“ speichert und ruft `git add`); geprüft mit einem echten `git merge`. Blockauswahl im Vim-Modus mit `Ctrl+V`/`Ctrl+Q` (`d y c r ~ u U I A $ o O`, `p` fügt Blöcke spaltenweise ein; angezeigt über zusätzliche Auswahlen von RichTextFX), auch im Zufallstest. Projektgruppen: Kachel mit dem Stand aller Repositorys, **Pull all** (ein Fehler hält die anderen nicht auf). Fehlt Git, sagt das Git-Panel das und bietet die Installation an. Medienbearbeitung als Konzept in [KONZEPT-MEDIEN.md](KONZEPT-MEDIEN.md).
- **21.12.2026, Medienbearbeitung begonnen:** Konzept freigegeben (FFmpeg mitliefern, Save überschreibt nach Rückfrage, keine Wiederherstellung, etwas professioneller). Erster Baustein `media/ImageOps` mit allen Bildfunktionen und Tests; dabei behoben, dass Verpixeln bei durchsichtigen Bildern das Original durchscheinen ließ. `ArchitectureTest` prüft jetzt auch voll ausgeschriebene Klassennamen, `viewer/ImageTab` nutzt dafür `Workspace.openAsText`. Stand und nächste Schritte: [KONZEPT-MEDIEN.md](KONZEPT-MEDIEN.md#stand-der-umsetzung-und-nächste-schritte-21122026).
- **21.12.2026, Hänger-Wächter:** Beim Debuggen von Gimbal in Gimbal meldete Windows „OpenJDK Platform binary antwortet nicht“. Im Protokoll stand nichts, denn ein hängendes Fenster schreibt nichts. Neu: `FreezeWatch` schreibt bei mehr als 5 s Stillstand einen vollständigen Thread-Auszug nach `.gimbal/logs/freeze-<Zeit>.txt` (JavaFX-Thread zuerst) und meldet den Hänger danach in der Leiste unten. Die Ursache des Hängers vom 21.12. ist damit noch nicht gefunden; beim nächsten Mal steht sie in dieser Datei.
- **21.12.2026, Bild- und Audioeditor, Protokoll der Bedienschritte:** Bilder lassen sich im Betrachter bearbeiten (`media/ImageEditor`, Schritte mit Undo in `ImageEdit` und `History`), WAV-Aufnahmen ebenso (`media/AudioEditor`; `AudioEdit` merkt sich nur eine Schnittliste `CutList` und kopiert den Ton nicht). Zoom und Verschieben teilen sich Betrachter und Bearbeitung in `ui/ImageStage`. Neue Befehle `media.*` mit eigenem Bereich `Scope.MEDIA`. `core/ActionLog` schreibt nach `logs/actions.log`, was der Nutzer tut, abschaltbar und ohne Inhalte oder Befehlszeilen; der Hänger-Wächter stellt die letzten 50 Schritte über seinen Auszug. Beim Testen gefunden: JavaFX hält eine abgespielte Datei auch nach `dispose()` fest, bis die Speicherbereinigung läuft, und Windows ließ sie nicht ersetzen (`AudioEdit.release`); Ereignisse eines geschlossenen Players liefen ins Leere (NullPointerException in `MediaTab`); `MarkdownTest` lief nur, wenn vorher ein anderer Test JavaFX gestartet hatte. 586 Tests, kein Fehler, 14 übersprungen, dazu `DapSessionTest#cSharp` ausgelassen. Zeilenabdeckung 82,8 %, Zweige 66,7 %, im neuen Code 95 % der Zeilen. PMD und SpotBugs melden inzwischen wieder einiges in älterem Code (seit 17.12. dazugekommen), das ist noch offen. FFmpeg und damit Video fehlen noch, siehe [KONZEPT-MEDIEN.md](KONZEPT-MEDIEN.md).
- **21.12.2026, Videoeditor und FFmpeg:** FFmpeg 9.1 (LGPL) liegt im Paket, rund 155 MB entpackt (`scripts/servers/ffmpeg.json`, `fetch-bundle.ps1`, `build-app.sh`). `media/VideoEdit` baut aus Schnittliste, Rahmen, Drehung, Tempo und Ton den FFmpeg-Aufruf, `VideoEditor` zeigt Vorschau und Zeitleiste (`WaveView` mit `VideoTrack`). Der Betrachter spielt jetzt auch MKV, MOV, WebM, AVI, OGG und FLAC über eine umgewandelte Vorschau. Der Audioeditor schreibt MP3, M4A, OGG und FLAC. 602 Tests, kein Fehler, 14 übersprungen, `DapSessionTest#cSharp` ausgelassen; Zeilenabdeckung 83,1 %, Zweige 67,1 %, Paket `media` 94 %.
- **21.12.2026, Looks, Farben, Klang und Umwandeln:** Bilder und Videos teilen sich Looks und Farbregler (`media/Grade`, `Looks`, `StylePanel`); `Develop` rechnet sie in Bilder ein, `Lut` macht daraus die Farbtabelle für FFmpeg, und `VideoEditTest` prüft bei jedem Look, dass der Export aussieht wie die Vorschau. Videos bekommen Text, Blenden, Musik, ruhigeres Bild und eine gerechnete Vorschau (`VideoPlan` baut die Aufrufe), Ton bekommt Klangregler und Tempo (`SoundEffects`). `Converter` wandelt Bilder, Videos und Ton um und fügt Videos zusammen; der Explorer hat dafür den Erweiterungspunkt `app.fileActions`. Neu lesbar unter anderem HEIC, AVIF, TIFF, MTS, MPG und Opus. 634 Tests, kein Fehler, 14 übersprungen, `DapSessionTest#cSharp` ausgelassen; Zeilenabdeckung 84,0 %, Zweige 68,1 %, Paket `media` 95,5 %. HEIC ist nur mit einer selbst gebauten Datei geprüft. `dist\Gimbal` ist nicht neu gebaut.
- **21.12.2026, Bearbeitung wie im Studio:** Statt langer Listen gibt es eine Leiste mit Themen und je eine Seite (`media/Studio`), größere Regler und Felder, die mit dem Fenster breiter werden. Neu für Bilder und Videos: Gradationskurve (`Curve`, `CurveView`), Farbräder, Histogramm zum Ziehen, Bereiche mit eigener Belichtung und Unschärfe (`Area`, `AreaHandles`), Leuchten, 28 Looks mit Vorschau beim Drüberfahren, Vorher/Nachher-Schieber. Videos: animierte Texte, im Bild und in der Zeitleiste zu ziehen, Pausen herausschneiden, 4K und Zwischenbilder. `Gpu` probiert aus, was die Karte kann; auf einer RTX 4070 Super dauern 15 auf 60 Bilder je Sekunde bei 3 s Video in 720p 1,2 s, mit dem Prozessor 18,8 s. Vergrößern geht ohne KI; Real-ESRGAN ist angesehen, aber weder ausgeführt noch eingebaut.
- **21.12.2026, Haltepunkte mit Bedingung, Filmstreifen:** Rechtsklick auf den roten Punkt oder `Alt+F9`. In Java prüft `debug/Condition` selbst, die anderen Sprachen über ihren Adapter; geprüft mit echten Programmen in Java und Python. Der Bildbetrachter zeigt die Bilder des Ordners als Streifen (`viewer/Filmstrip`, Taste `T`). 655 Tests, 14 übersprungen, `DapSessionTest#cSharp` ausgelassen; Zeilenabdeckung 84,9 %, Zweige 69,0 %, Paket `media` 96,1 %. `AppTest.debugsAJavaFileInTheEditor` lief einmal unter Last in eine Zeitüberschreitung und danach fünfmal durch. `dist\Gimbal` ist nicht neu gebaut.
- **21.12.2026, Bild-KI, RAW, Git und WSL:**
  - **Bild-KI** ohne Internet (`ai`): Eigene Recheneinheit in Java liest ONNX-Modelle, die Grafikkarte rechnet über OpenCL, ohne Karte der Prozessor. Fremde Programme laufen dafür nicht; Real-ESRGAN als Programm und ONNX Runtime durften hier nicht ausgeführt werden. Real-ESRGAN, LaMa, BiRefNet und YuNet kommen als reine Daten ins Paket, rund 340 MB, alle für kommerzielle Weitergabe freigegeben. GFPGAN und CodeFormer sind es nicht oder nicht klar. Auf der RTX 4070 Super: Motiv finden rund 12 s, Entfernen 4 s, 640 × 800 auf das Vierfache 25 s. Dabei behoben: Masken blieben liegen, wenn man das Bild danach drehte, spiegelte, gerade richtete oder rahmte.
  - **RAW-Fotos** (`raw`): CR2, NEF, ARW und DNG, ebenfalls selbst geschrieben, weil LibRaw hier nicht ausgeführt werden durfte. Aus LibRaw stammen nur die Farbmatrizen. An 28 echten Fotos geprüft: 18 entwickelt Gimbal selbst, 17 davon mit dem Bild der Kamera verglichen (eins hat keins). Bei zehn zeigt es nur dieses Bild (CR3, RAF, RW2, ORF, PEF und seltene Packungen).
  - **Git:** Konflikte im Editor (`editor/ConflictBar`), Rebase und Cherry-Pick (`git/BranchWork`).
  - **WSL:** Git-Infos im Prompt, in echtem Ubuntu mit Bash geprüft. Die Skripte für zsh und fish (`terminal/ShellFolder`) sind noch nie gelaufen, weil beide hier nicht installiert sind.
  - 737 Tests, 14 übersprungen, `DapSessionTest#cSharp` ausgelassen; Zeilenabdeckung 85,1 %, Zweige 69,9 %, `raw` 95,5 %, `media` 96,1 %, `ai` 78,4 % (der eigene Prozess zählt nicht mit). Im letzten vollen Lauf scheiterten zwei Tests: einer am Fensterfokus (behoben), `CommandBlocksShellTest` mit Git Bash an einer Zeitüberschreitung unter Last, danach lief er viermal durch.
