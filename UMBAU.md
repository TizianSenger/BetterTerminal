# UI-Umbau von Gimbal

Arbeitsdokument für den Umbau der Oberfläche. Wird nach jedem Schritt aktualisiert.

Zuletzt aktualisiert am 17.12.2026

---

## 1. Plan und Stand

**Hier morgen weitermachen:** zuerst Schritt 18 (Markdown) fertig prüfen, dann 19 (Widgets), dann 20 (untere Leiste).

### Auftrag vom 17.12.2026, noch offen

| # | Dein Wunsch | Stand | Was noch fehlt |
|---|---|---|---|
| 18 | **Markdown-Vorschau besser**, vor allem die Tabellenspalten | 🔶 Code fertig, ungeprüft | Tests schreiben, Bilder ansehen, Feinschliff |
| 19 | **Wetter nach oben** an die markierte Stelle (über die Projekte). **Widgets frei platzieren** und einzeln in der Größe ziehen | ⏳ geplant, kein Code | alles, Plan steht unten |
| 20 | **„Git-Leiste“ ausblenden oder minimieren** | ⏳ geplant, kein Code | alles, Plan steht unten |
| 21 | Abschluss für 15 bis 20 | ⏳ offen | volle Testsuite, Qualitätsprüfung, Doku, Bilder, Paket `dist\Gimbal` neu bauen |

### Heute gebaut

| # | Dein Wunsch | Stand |
|---|---|---|
| 15 | **Reset to defaults** in den Einstellungen | ✅ gebaut, Tests grün. Knopf unten links in den Einstellungen, mit Rückfrage. Aufgaben, Startseite, Projektfarben, vertraute Projekte und Wetterort bleiben. Der alte Stand liegt danach als `settings.json.before-reset` daneben |
| 16 | **Schöneres Rechtsklick-Menü** am Companion | ✅ gebaut, Tests grün. Eigenes Menü in den Farben des Themes: Farbe, Größe, nicht stören, Bewegungen vorführen, Einstellungen, ausblenden |
| 17 | **Vorschau bei Terminal und Editor** in den Einstellungen | ✅ gebaut, auf Bildern geprüft. Im Editor-Beispiel kann man tippen |
| – | Nebenbei gefunden: Tabulatoren waren im Editor immer 4 Zeichen breit, egal was eingestellt war | ✅ behoben |
| – | Nebenbei gefunden: Die Pfadleiste im Explorer schnitt den aktuellen Ordner ab (Test `explorerPathShowsTheCurrentFolder` war auch ohne die neuen Änderungen rot) | ✅ behoben (`files/EndPane`), Test wieder grün |

### Einzelheiten zu den offenen Schritten

**18 Markdown.** Neu sind `editor/MarkdownTable`, `MarkdownFlow` und `WideBox`, `MarkdownView` ist umgebaut.
- Enthalten: Spaltenbreiten nach Inhalt ohne zerrissene Wörter, hinterlegter Code im Text, farbige Hinweise (`> [!NOTE]`), anklickbare blanke Adressen, YAML-Kopf, Bilder aus `<img>`, Sprache am Codeblock, Bilder in Tabellen passen sich an. Beim Tippen wird nur Geändertes neu gebaut, und die Vorschau scrollt mit dem Quelltext mit.
- Noch prüfen: diese Datei und README.md in der Vorschau ansehen (breit, schmal, helles Theme), `MarkdownTable.widths`, `frontMatter` und Hinweise mit Tests absichern, Mitscrollen von Hand ausprobieren.

**19 Widgets.** Heute speichert die Startseite nur die Reihenfolge, deshalb geht frei platzieren nicht. Plan:
- `Settings.Tile` bekommt `column` und `row`. Ziehen setzt ein Widget auf ein Rasterfeld, andere weichen nach unten aus, Lücken sind erlaubt. Beim Ziehen zeigt ein Umriss das Ziel.
- Aus `home/Overview` wird ein normales Widget **Projects**; „Recent files“ übernimmt das vorhandene Widget **Files**.
- Neue Anordnung: Wetter 4×2 und Uhr 2×2 oben, darunter Projekte 4×3 und Dateien 2×3, dann der Rest. Deine gespeicherte Anordnung wird übernommen (Einstellungen Version 6).
- **Customize** wandert nach oben neben das Datum. Das kleine Wetter dort verschwindet, wenn das Wetter-Widget zu sehen ist. Die Seite darf breiter werden als 1180 Pixel.
- Passt die Anordnung nicht in ein schmales Fenster, wird sie nur für die Anzeige umgebrochen, die Plätze bleiben gespeichert.
- Anpassen: `DashboardTest`, `CoreTest` (Migration), Schritt `43a` in `UiTour`, docs/startseite.md.

**20 Leiste.** Ich verstehe darunter die Leiste unten mit Ordner, Branch, Run, Build und Test. Plan: ein Knopf in der Leiste klappt sie zu einem schmalen Streifen ein, ein Klick darauf holt sie zurück; dazu ein Befehl und ein Schalter unter **Appearance**.
- **Frage an dich:** Meinst du diese untere Leiste oder das Git-Panel rechts? Das rechte Panel lässt sich schon mit `Ctrl+Shift+G` oder einem Klick auf den Branch aus- und einblenden. Es bekommt zusätzlich einen Schließen-Knopf.

**21 Abschluss.** In docs/einstellungen.md (Reset, Vorschauen), companion.md (neues Menü), editor.md (Markdown) und startseite.md nachtragen. `dist\Gimbal` ist noch der Stand von `1bb1df7`, die Änderungen von heute sind darin **nicht** enthalten.

### Danach, nicht dringend

| # | Schritt | Stand | Aufwand | Warum |
|---|---|---|---|---|
| 9 | **Kacheln aussagekräftiger:** letzter Lauf fehlgeschlagen, Branch | ⏳ offen | klein | war im Konzept vorgesehen, fehlt noch |
| 11 | **Blöcke in WSL** | ⏳ offen | mittel | dort meldet die Shell noch nichts |
| 12 | **Tabs in der Windows-Titelleiste** | ⏳ offen | groß | spart eine Zeile; JavaFX 21 kann das nicht von sich aus |
| – | **Ordner `gimbalModel3d`:** alte Version 1 (48 MB) aus GitHub nehmen und `gimbal2` hochladen? | ❓ deine Entscheidung | klein | `gimbal2` liegt nur auf deinem Rechner |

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

**Prüfstand:** Nach den Änderungen von heute liefen die 49 Tests der betroffenen Klassen ohne Fehler. Die volle Testsuite mit allen Sprachservern (zuletzt 200 Tests ohne Fehler, Stand `1bb1df7`) sowie PMD, CPD und SpotBugs wurden danach **noch nicht** wiederholt. Der Offline-Test vom USB-Stick steht seit dem Umbau aus.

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

1. **Spaces:** Gimbal erkennt Projekte (Git-Repository oder Projektdatei) und ordnet Terminals und Dateien automatisch zu. Links steht eine farbige Kachel pro Projekt, mit Punkten für „Befehl läuft“ und „Ungespeichertes“. Branch und fehlgeschlagene Läufe zeigt die Kachel noch nicht, siehe Schritt 9. Die Tab-Leiste zeigt nur die Tabs des aktiven Projekts. Mehrere Repositories in einem Fenster, ohne Ordnungsarbeit.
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

**Noch zu entscheiden: der Ordner mit dem 3D-Modell**

- Der Ordner `gimbalModel3d/` (291 Dateien, rund 48 MB) ist versehentlich mit Commit `155cb95` auf GitHub gelandet. Bleibt er dort, oder soll er wieder raus? Bei einem normalen Commit bleibt er in der Git-Historie sichtbar.
- Die 40 Bilder der Build-Animation fehlen auf GitHub, weil `.gitignore` jeden Ordner namens `build` ausschließt. Lokal sind sie da.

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
- **17.12.2026, 14:** Companion eingebaut, auf Basis von `gimbalModel3d/gimbal2`. Er reagiert auf Builds, Tests, Befehle, Commit, Push, Konflikte und Suche, auch wenn man sie selbst ins Terminal tippt. Bei Musik setzt er Kopfhörer auf. Farbe, Verhalten und Größe stehen unter Settings → Companion, die Größe für jeden Monitor einzeln. Ab Werk ist er aus. Einzelheiten in [docs/companion.md](docs/companion.md).
