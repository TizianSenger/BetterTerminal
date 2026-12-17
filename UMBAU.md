# UI-Umbau von Gimbal

Arbeitsdokument für den Umbau der Oberfläche. Wird nach jedem Schritt aktualisiert.

**Stand: alle Schritte 6a bis 6e umgesetzt** · zuletzt aktualisiert am 17.12.2026

---

## 1. Auftrag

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

## 2. Plan und Stand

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
| 6d | **Startseite** als Übersicht der Spaces statt Wetter-Dashboard | ✅ fertig | siehe Protokoll |
| 6e | Feinschliff: eindeutige Tab-Namen, leere Zustände, helle Themes, Beschriftungen | ✅ fertig | siehe Protokoll |
| 7 | Tests, Doku-Bilder, Paket, Commit und Push je Teilschritt | laufend | |

Zu jedem Teilschritt gibt es Bilder vorher und nachher.

## 3. Review: Was gut ist, was nicht

Grundlage: alle Ansichten aus der automatischen UI-Tour (45 Bilder, dunkles und helles Theme, schmales Fenster) und dein Screenshot mit asdf.py.

### Gut

- **Befehlspalette, Projektsuche, Problemliste:** sauber und schnell, auf Augenhöhe mit VS Code.
- **Git-Stand im Prompt** (`(main) ↑2 1 staged`): direkter als bei allen Konkurrenten, aber unauffällig.
- **Git-Panel:** gut lesbar, klare Abschnitte.
- **Theme-Auswahl mit Vorschau:** man sieht die Wirkung sofort.
- **Fehlerstellen aus der Terminal-Ausgabe** sind anklickbar: stark, aber versteckt.

### Nicht gut

| Problem | Wo | Gewicht |
|---|---|---|
| **Kein eigenes Gesicht.** Icon-Leiste links, Explorer, Tabs oben, Panel rechts, graue Flächen, blaue Linie: Aufbau und Optik von VS Code. | überall | hoch |
| **Das Terminal, der Kern, ist das unscheinbarste Element.** Befehle und Ausgaben laufen ineinander, Erfolg oder Fehler sieht man nicht, der lange Prompt bricht um. | Terminal | hoch |
| **Run-Leiste sieht aus wie ein weiterer Tab** („Main.java ▷“ direkt neben dem Tab „Main.java“). | Tab-Leiste | hoch |
| **Kontext verstreut:** Statuszeile nur im Editor, Branch im Git-Panel, Projekt oben rechts, Ordner im Explorer. | überall | mittel |
| **Startseite ist ein Wetter-Dashboard.** Große, leere Karten; die Uhr nimmt ein Viertel ein; Projekte stehen ganz unten. Wirkt wie eine Vorlage. | Home | mittel |
| **Gleichnamige Tabs** (zweimal „demo“ oder „src“), im schmalen Fenster „demo-…“. | Tabs | mittel |
| **Symbol-Leisten ohne Text** (6 Mini-Icons im Explorer) und **leere Formulare** (Commit-Knopf ohne Repository). | Panels | mittel |
| **Helle Themes:** beige auf beige, zu wenig Tiefe. | Paper, Daylight | niedrig |
| **Schmales Fenster:** die Seitenleisten bleiben, der Inhalt wird winzig. | Layout | niedrig |

## 4. Konkurrenzvergleich

| Produkt | Was es gut löst | Wo es schwächelt | Was Gimbal daraus macht |
|---|---|---|---|
| **Windows Terminal** | schnell, Tabs und Panes, `Alt+Shift+D`, Profile | kein Explorer, kein Editor, kein Git, kennt keine Projekte, viel JSON | Teilen mit denselben Kürzeln; Projekte und Git eingebaut |
| **Warp** | Befehle als **Blöcke**, moderne Eingabe, Befehlspalette | ersetzt die Shell-Eingabe, will ein Konto, Cloud- und KI-lastig, für Firmennetze schwierig | **Blöcke mit der echten Shell**, offline, ohne Konto |
| **VS Code** | Erweiterungen, Suche, Statusleiste, Palette | Terminal nur ein Nebenpanel, ein Fenster pro Projekt, überladen, Electron | Terminal im Mittelpunkt, **mehrere Projekte in einem Fenster** |
| **IntelliJ IDEA** (neue Oberfläche) | Run-Widget, starke Java-Unterstützung | schwer, langsamer Start, ein Projekt pro Fenster | Run/Build/Test für viele Ökosysteme ohne Projekt-Import |
| **Zed** | sehr schnell, ruhige Typografie, klare Flächen | Windows-Version jung, Terminal Nebensache | ruhige Optik als Vorbild, aber Terminal-first |
| **Arc** (Browser, als Muster) | **Spaces:** Arbeitsbereiche mit Farbe, vertikale Ordnung | – | Spaces für Projekte, **automatisch** aus Git und Projektdateien |

Fazit: Niemand verbindet ein echtes Terminal mit **projektbewusster** Ordnung. Windows Terminal kennt keine Projekte. VS Code und IntelliJ kennen Projekte, aber nur eins pro Fenster, und das Terminal ist Beiwerk. Warp hat die besten Terminal-Ideen, verlangt dafür aber Konto und Cloud.

## 5. Konzept: „Gimbal hält die Orientierung“

Ein Gimbal stabilisiert und hält den Horizont. Daraus folgen drei Merkmale:

1. **Spaces:** Gimbal erkennt Projekte (Git-Repository oder Projektdatei) und ordnet Terminals und Dateien automatisch zu. Links steht eine farbige Kachel pro Projekt, mit Status (Befehl läuft, letzter Lauf fehlgeschlagen, Branch). Die Tab-Leiste zeigt nur die Tabs des aktiven Projekts. Mehrere Repositories in einem Fenster, ohne Ordnungsarbeit.
2. **Command Blocks:** Jeder Befehl im Terminal bekommt einen farbigen Rand (läuft / ✓ / ✗) und die Dauer. Dazu Aktionen (wiederholen, Ausgabe kopieren, zu den Fehlern) und Springen mit `Ctrl+↑/↓`. Die Shell bleibt die echte PowerShell oder Bash.
3. **Horizon-Leiste:** unten eine Leiste für das ganze Fenster mit Ort, Branch, Projekt samt Run/Build/Test sowie Zeile und Spalte im Editor. Die Tab-Leiste ist nur noch für Tabs da.

Optisch:

- **Gimbal Ink** als neues Standard-Theme, abgeleitet vom Logo: tiefes Tintenblau, Mint-Grün aus dem `>_`-Prompt als Akzent, Ring-Blau als zweiter Akzent, kein Lila.
- Die Fenster-Chrome ist **dunkler** als der Inhalt, damit Code und Terminal hervortreten. Bei VS Code ist es umgekehrt.

## 6. Entscheidungen und offene Fragen

- Bisherige Nutzer von „Gimbal Dark“ werden einmalig auf „Gimbal Ink“ umgestellt. Gimbal Dark bleibt wählbar.
- Ein Terminal gehört zu dem Projekt, in dem es geöffnet wurde. Wechselt es per `cd` in ein anderes Projekt, zieht es in dessen Space um. Ist es der aktive Tab, wechselt die Ansicht mit, es verschwindet also nie etwas vor deinen Augen.
- Startseite, Einstellungen und andere Tabs ohne Ordner gelten in allen Spaces.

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

## 8. Was aus dem Review noch offen ist

| Punkt | Einschätzung |
|---|---|
| **Schmales Fenster:** Die Seitenleisten klappen erst spät ein. | klein, lohnt sich als Nächstes |
| **Tabs in der Windows-Titelleiste** wie bei Windows Terminal: spart eine Zeile und wirkt moderner. | groß, weil JavaFX 21 das nicht von sich aus kann |
| **Spaces nach dem Neustart wiederherstellen:** offene Tabs je Projekt merken. | mittel, großer Nutzen im Alltag |
| **Blöcke in WSL:** Dort meldet die Shell noch nichts. | mittel |
