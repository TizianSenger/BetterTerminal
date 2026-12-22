# Ideen: Was Gimbal noch besser machen würde

Stand 22.12.2026. Das hier sind **keine Fehler**, sondern Lücken und Möglichkeiten. Was gebaut und repariert wurde, steht in [UMBAU.md](UMBAU.md).

Aufwand: **klein** = ein Schritt, **mittel** = mehrere Schritte, **groß** = eigenes Vorhaben.

## Schon umgesetzt

- **17.12.:** Änderungen verwerfen, Commit ergänzen und Stash im Git-Panel, Ungespeichertes übersteht einen Absturz, Ersetzen im ganzen Projekt, nur ein Gimbal je Profil, Vim-Modus, Debugger für Java, alle Ideen für Terminal und Editor.
- **18.12.:** Projekten vertrauen, auch für Git; einzelne Tests aus dem Editor starten; Debugger für Python, JavaScript, TypeScript und Go.
- **20.12.:** Blöcke in echtem WSL; Tabs in der Windows-Titelleiste; Debugger für C, C++, Rust und C#; alle Ideen zu **Dateien und Betrachtern** (Handyfotos richtig herum, PDF und Bilder laden neu, verdecktes PDF-Passwort, SVG als Bild) und zur **Geschwindigkeit** (AppCDS, Netzlaufwerke im Hintergrund, Sprachserver im Hintergrund vorbereiten, Einstellungen gesammelt speichern, abgestürzte Sprachserver starten neu); die Leiste unten zeigt, was Gimbal von sich aus tut; **Projektgruppen** für Frontend und Backend in getrennten Repositorys; danach Merge-Konflikte auflösen, Blockauswahl im Vim-Modus (`Ctrl+V`), Git-Stand aller Repositorys einer Gruppe auf der Kachel, alle auf einmal pullen und ein Hinweis, wenn Git fehlt.
- **21.12.:** Bilder, Videos und Ton bearbeiten (FFmpeg liegt bei), Bild aus der Zwischenablage, Protokoll der Bedienschritte, Hänger-Wächter; Looks und Farbregler, Text und Musik im Video, Klangregler, Umwandeln und Zusammenfügen; Bearbeitung wie im Studio mit Kurve, Farbrädern, Bereichen, 4K und Zwischenbildern; Filmstreifen im Bildbetrachter; Haltepunkte mit Bedingung; Bild-KI auf dem eigenen Rechner; RAW-Fotos (CR2, NEF, ARW, DNG); Konflikte im Editor, Rebase und Cherry-Pick; Git-Infos im Prompt von WSL.
- **22.12.:** KI-Auswahl erst rot zeigen und mit dem Pinsel nachbessern, Motiv oder Hintergrund als Bereich mit allen Reglern, Hervorhebung beim Überfahren. Bewegung in der ganzen Oberfläche, Befehlspalette mit zuletzt benutzten Befehlen, Explorer folgt der offenen Datei.

## Meine Empfehlungen

In dieser Reihenfolge würde ich weitermachen:

| # | Idee | Aufwand | Warum zuerst |
|---|---|---|---|
| 1 | **Offline-Test vom USB-Stick** | klein | Steht seit dem Umbau aus, und das ist ein Kernversprechen. Seitdem sind netcoredbg, jsvg und AppCDS dazugekommen |
| 2 | **Tests automatisch auf GitHub** | klein | Es gibt noch keine. Jeder Push würde geprüft |
| 3 | **Einzelne Tests debuggen** | mittel | Der Knopf neben dem Test startet ihn; unter dem Debugger geht das bisher nur von Hand (Java: anhängen) |
| 4 | **`MainWindow` aufteilen** | mittel | Fast 1600 Zeilen: Tabs, Teilung, Projekte und Befehle in einer Klasse. Die Projektgruppen liegen schon in einer eigenen Klasse |

## Bedienung und Oberfläche

Aus der Usability-Analyse vom 22.12.2026; was davon schon umgesetzt ist, steht in UMBAU.md.

| Idee | Aufwand | Was es bringt |
|---|---|---|
| Hover-Farben weich überblenden | mittel | Geht in CSS erst ab JavaFX 23. Dafür kämen neue native Bibliotheken ins Paket; das ist hier noch nicht freigegeben |
| Git-Panel blendet sich in Tabs ohne Repository aus | klein | Bei Bildern oder Dateien außerhalb eines Projekts zeigt es nur „No repository here“ und nimmt 300 Pixel weg |
| Vertrauensfrage nennt das Projekt, nicht den Ordner | klein | Bei `src/Main.java` ohne Projektdatei fragt sie nach „src“; besser wäre der Ordner des Repositorys |
| „VIM off“ unten nur zeigen, wenn Vim je benutzt wurde | klein | Für alle anderen ist es ein unverständliches Wort in der Leiste |
| Leere Widgets der Startseite mit Hinweis | klein | Aufgaben und Notizen sind zu Beginn große leere Flächen |
| Befehlspalette mit Gruppen | mittel | Überschriften wie „Git“, „Editor“, „Medien“ statt eines Präfixes im Titel |

## Debugger

| Idee | Aufwand | Was es bringt |
|---|---|---|
| Eingaben beim Debuggen von C# | mittel | `Console.ReadLine` geht nicht, weil netcoredbg stdin selbst braucht. Ginge über eine eigene Eingabezeile, die Gimbal an das Programm weiterreicht |
| C und C++ mit CMake oder Makefile | mittel | Heute übersetzt Gimbal nur die eine Datei |
| Kotlin, Groovy, PowerShell | mittel | Kotlin und Groovy laufen auf der JVM und können den Java-Debugger mitbenutzen, PowerShell über PowerShellEditorServices |

## Terminal

| Idee | Aufwand | Was es bringt |
|---|---|---|
| zsh und fish echt ausprobieren | klein | Blöcke und Git-Infos sind eingebaut, liefen aber noch nie. Dafür in WSL `sudo apt install zsh fish`, dann prüfen `TerminalTest` und `CommandBlocksShellTest` beide mit |

## Medien

| Idee | Aufwand | Was es bringt |
|---|---|---|
| Übergänge zwischen Clips, Bild im Bild, Tempo nur für Teile | groß | Dafür bräuchte die Zeitleiste mehrere Spuren; heute hat sie eine für Bild und eine für Ton |
| Weitere RAW-Formate (CR3, RAF mit X-Trans, RW2, ORF) | mittel je Format | CR2, NEF, ARW und DNG entwickelt Gimbal selbst, bei den anderen zeigt es das Bild der Kamera |
| Entrauschen und Objektivkorrektur für RAW | mittel | Lightroom gleicht Rauschen und Verzeichnung nach Kamera und Objektiv aus |
| Videos mit KI vergrößern | groß | Für Bilder gibt es das. Ein Full-HD-Bild braucht einige Sekunden, eine Minute Video also Stunden; dafür müsste die Recheneinheit um ein Vielfaches schneller werden |
| Gesichter wiederherstellen (GFPGAN, CodeFormer) | mittel | Weggelassen, weil die Lizenzen kommerzielle Nutzung nicht oder nicht klar erlauben. Lohnt, sobald es ein freies Modell gibt |

## Weitergeben

| Idee | Aufwand | Was es bringt |
|---|---|---|
| Auf echtem Linux ausprobieren | mittel | Das Skript gibt es, gelaufen ist es noch nie. Die Debugger sind für Linux und Mac vorbereitet, aber nur unter Windows geprüft |
| Kleineres Paket | mittel | Rund 950 MB, weil ein vollständiges Java und alle Sprachserver dabei sind. Eine kleine Ausgabe ohne sie wäre möglich |
| Signieren | mittel, kostet Geld | Dann warnt Windows beim ersten Start nicht mehr |
| Startzeit mit AppCDS messen | klein | Eingebaut, aber nicht gemessen; die Startzeit steht jetzt in der Leiste unten |

## Was ich lassen würde

- **Konto, Cloud oder Synchronisierung:** widerspricht dem, was Gimbal ausmacht.
- **Ein eigener Erweiterungs-Marktplatz:** Die Erweiterungs-Schnittstelle reicht vorerst.
