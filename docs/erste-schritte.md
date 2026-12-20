# Erste Schritte

## Starten

1. Den Ordner `Gimbal` an einen beliebigen Ort kopieren. Immer den ganzen Ordner, nicht nur die `Gimbal.exe`.
2. `Gimbal.exe` starten.

Eine Installation oder Admin-Rechte sind nicht nötig. Java, die Schrift und die wichtigsten Sprachserver liegen bei.

Für die Git-Funktionen muss [Git](https://git-scm.com) installiert sein. Ohne Git funktioniert alles andere trotzdem.

> Windows kann beim ersten Start warnen, weil die `.exe` nicht signiert ist.

## Die Oberfläche

![Terminal mit Explorer und Git-Panel](bilder/terminal.png)

- **Links außen**: eine Kachel je Projekt, siehe [Spaces](#spaces). Unten: Seitenleiste ein/aus, Git-Panel ein/aus, Befehle, Einstellungen.
- **Oben rechts**: das Projekt mit Starten, Bauen und Testen.
- **Seitenleiste**: oben zwischen **Files** und **Search** umschalten.
- **Oben**: Tabs, unter Windows direkt in der Titelleiste. Terminals, Dateien und Einstellungen liegen nebeneinander. Ein Punkt statt des Kreuzes heißt: ungespeichert. Freie Stellen der Leiste ziehen das Fenster, ein Doppelklick maximiert, über dem Maximieren-Knopf zeigt Windows 11 die Snap-Layouts. `+` öffnet ein Terminal, der Pfeil daneben eine andere Shell. Heißen zwei gleich, steht der Ordner oder eine Nummer dabei.
- **Mitte**: der aktive Tab, mit `Alt+Shift+D` auch zwei nebeneinander.
- **Rechts**: das Git-Panel, wenn es eingeblendet ist.
- **Unten**: wo du bist, der Branch (ein Klick öffnet das Git-Panel), im Editor auch Fehler, Zeile und Sprache, dazu der Stand des [Vim-Modus](vim.md). Leise rechts daneben steht, was Gimbal von sich aus tut: eine geänderte Datei neu laden, einen Sprachserver starten oder neu starten, auf ein Netzlaufwerk warten. Laufendes bleibt mit kleinem Kreisel stehen, Fertiges nach ein paar Sekunden nur noch als Symbol. Ein Klick darauf zeigt die letzten Vorgänge mit Uhrzeit. Der Pfeil ganz rechts klappt die Leiste zu einem schmalen Streifen ein, ein Klick darauf holt sie zurück.

Wird das Fenster schmal, klappen die Seitenleisten von selbst ein und kommen bei mehr Platz zurück.

## Spaces

Gimbal ordnet Terminals und Dateien von selbst nach Projekt. Jedes Projekt bekommt links eine Kachel mit Kürzel und Farbe, und die Tab-Leiste zeigt nur seine Tabs. So kannst du in mehreren Projekten gleichzeitig arbeiten, ohne dass sich die Tabs mischen.

- Ein Klick auf eine Kachel wechselt das Projekt, ebenso `Ctrl+Bild ab` und `Ctrl+Bild auf`.
- Das Haus oben sammelt alles, was zu keinem Projekt gehört.
- Unter der Kachel steht der Branch, bei `feature/login` nur `login`. Die Maus darauf zeigt ihn ganz, dazu offene Änderungen und Commits.
- Punkte an der Kachel: in der Akzentfarbe läuft dort ein Befehl, rot ist der letzte Build, Test oder Start fehlgeschlagen, hell gibt es ungespeicherte Dateien. Der rote verschwindet mit dem nächsten Lauf, der klappt. Ein Rechtsklick führt zum Terminal mit dem Fehler oder blendet den Punkt aus. Läufe in cmd zählen nicht, weil cmd kein Ergebnis meldet.
- Wechselst du im Terminal mit `cd` in ein anderes Projekt, zieht das Terminal in dessen Space um.
- Beim nächsten Start sind deine Dateien und Terminals wieder da, jeweils in ihrem Projekt. Terminals beginnen neu in ihrem Ordner, ihre alte Ausgabe ist weg. Musik und Videos öffnet Gimbal nicht wieder. Abschalten: **Settings → Appearance → Reopen tabs**.
- Ein Rechtsklick auf die Kachel öffnet dort ein Terminal oder schließt alle Tabs des Projekts.

### Projektgruppen: Frontend und Backend als ein Projekt

Liegen zusammengehörige Teile in eigenen Repositories, etwa `shop/frontend` und `shop/backend`, fasst eine Projektgruppe sie zu einem Projekt zusammen:

1. Öffne in jedem Ordner ein Terminal, sodass beide links eine Kachel haben.
2. `Ctrl+Shift+P` → **Project group: create from open projects**, die Projekte ankreuzen, einen Namen geben.
3. Gimbal legt die Datei `shop.gimbal.json` in den gemeinsamen Ordner. Sie lässt sich weitergeben oder ins Repository legen; die Ordner stehen relativ darin:

```json
{ "name": "Shop", "folders": ["frontend", "backend"] }
```

Danach gilt:

- Beide Repositories teilen sich eine Kachel. Tabs und Terminals aus beiden liegen zusammen.
- Der Explorer zeigt beide Ordner nebeneinander als oberste Einträge.
- **Search in project** (`Ctrl+Shift+F`) sucht in beiden, die Treffer stehen mit `frontend/…` oder `backend/…` da.
- **Project group: run all** oder im Menü des Projekts oben rechts **Run all of Shop** startet jeden Teil in seinem eigenen Terminal, etwa `npm run dev` und `mvn spring-boot:run`. **Stop** hält alle an.
- Das Git-Panel zeigt oben je Repository einen Knopf. Jedes Repository behält seinen Branch, seine Commits und seinen Sprachserver.
- Die Kachel zeigt den gemeinsamen Branch, sonst „2 repos“; die Maus darauf zeigt jedes Repository mit Branch und Änderungen.
- **Project group: pull all repositories** oder der Pfeil in der Repo-Zeile des Git-Panels holt in allen Repositorys die neuen Commits. Schlägt eines fehl, laufen die anderen trotzdem.

Ein Klick auf eine Datei `*.gimbal.json` im Explorer öffnet die Gruppe. Weitere Befehle: **Project group: open …**, **add folder …**, **edit file** (ändert man die Datei, liest Gimbal sie von selbst neu), **close** (die Ordner sind dann wieder einzelne Projekte, die Datei bleibt). Offene Gruppen sind nach einem Neustart wieder da.

## Die ersten fünf Minuten

1. Auf der Startseite im Wetter-Widget deinen Ort wählen, wenn du das Wetter sehen willst.
2. `Ctrl+Shift+T` drücken und mit `cd` in ein Projekt wechseln. Der Explorer springt mit.
3. Eine Datei im Explorer doppelt anklicken oder mit `Ctrl+P` suchen.
4. Bei Java-Projekten fragt Gimbal einmal, ob du dem Projekt vertraust. Danach siehst du Fehler und Vorschläge.
5. `Ctrl+Shift+P` zeigt alle Befehle samt Tastenkürzel.

Weiter mit: [Terminal](terminal.md) oder [Editor](editor.md).
