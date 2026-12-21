# Konzept: Bilder, Videos und Audio bearbeiten

Stand 21.12.2026. **Freigegeben** mit den Entscheidungen ganz unten; gebaut wird in der Reihenfolge Bilder, Video, Audio.

## Worum es geht

Gimbal zeigt Bilder, PDFs, Videos und Audio schon an. Bearbeiten kann man sie bisher nicht. Wer einen Screenshot zuschneiden, eine Bildschirmaufnahme kürzen oder eine Sprachnotiz leiser machen will, braucht dafür ein zweites Programm.

**Ziel:** die Handgriffe, die beim Entwickeln und Dokumentieren ständig anfallen, direkt in Gimbal. Kein Photoshop und kein Premiere, sondern **schnelles Nachbearbeiten**:

- einen Screenshot für einen Bug-Bericht zuschneiden, markieren und Passwörter schwärzen
- eine Bildschirmaufnahme für einen Pull Request kürzen, verkleinern oder als GIF speichern
- aus einem Video ein Standbild oder die Tonspur holen
- eine Sprachaufnahme schneiden, ein- und ausblenden und die Lautstärke angleichen

## Grundsätze für alle drei

1. **Speichern fragt nach.** **Save** überschreibt das Original erst nach einer Rückfrage; der alte Stand landet zur Sicherheit im Papierkorb. **Save as** legt eine Kopie an, etwa `aufnahme-bearbeitet.mp4`.
2. **Rückgängig ohne Grenze.** Bis zum Speichern ist jede Änderung nur eine Liste von Schritten. `Ctrl+Z` und `Ctrl+Y` gehen beliebig weit zurück, und die Vorschau zeigt immer das Ergebnis.
3. **Offen, was passiert.** Längeres wie Export oder Komprimieren läuft im Hintergrund und steht mit Fortschritt in der Leiste unten (die Aktivitätsanzeige gibt es schon). Bei Video und Audio zeigt **Show command** den genauen FFmpeg-Befehl zum Kopieren. Das passt zu „nichts passiert heimlich“, und man lernt nebenbei FFmpeg.
4. **Gleiche Bedienung wie jetzt:** Die Werkzeuge stehen in der Leiste unten am Betrachter, wie heute Zoom und Drehen. Kein neues Fenster, keine Seitenleisten voller Symbole. Mit **Edit** wechselt der Betrachter in den Bearbeiten-Modus.
5. **Tastatur zuerst:** Für Video und Audio dieselben Tasten wie in Schnittprogrammen. `Space` startet und hält an, `I` und `O` setzen Anfang und Ende, `Del` schneidet die Auswahl heraus, `S` teilt an der Abspielposition, `J` `K` `L` spulen. Alles steht auch in der Befehlspalette und lässt sich in den Einstellungen umbelegen.
6. **Läuft auf Windows, Linux und Mac**, ohne Konto und ohne Netz.

## 1. Bilder

Braucht nichts Neues: reines Java, so wie Gimbal Bilder schon liest.

| Werkzeug | Was es tut |
|---|---|
| **Zuschneiden** | Rahmen ziehen, frei oder fest (1:1, 4:3, 16:9, 9:16); `Enter` übernimmt |
| **Drehen und spiegeln** | 90° Schritte und spiegeln; bei JPEG ohne Qualitätsverlust, wo möglich |
| **Größe ändern** | in Pixeln oder Prozent, Seitenverhältnis gekoppelt; schnelle Knöpfe 50 % und „max. 1920 breit“ |
| **Markieren** | Pfeil, Rahmen, Linie, Text, nummerierte Punkte (①②③ für Schritt-für-Schritt-Anleitungen); Farbe und Stärke wählbar, verschiebbar, bis zum Speichern einzeln löschbar |
| **Schwärzen und verpixeln** | Bereich ziehen: schwarzer Balken oder unkenntlich. Für Passwörter, Tokens und Namen in Screenshots |
| **Helligkeit, Kontrast, Sättigung** | drei Regler mit Vorher/Nachher (Taste gedrückt halten zeigt das Original) |
| **Farbe aufnehmen** | Klick ins Bild zeigt den Farbwert als `#1E2A3B` und `rgb(…)`, ein Klick kopiert ihn |
| **Speichern als** | PNG oder JPEG mit Qualität und erwarteter Dateigröße; WebP und SVG nur lesen |
| **Symbolgrößen** | aus einem Bild ein `.ico` und PNGs in 16, 32, 48 … 512 Pixeln, für App-Icons |

**Auch praktisch:** Bild aus der Zwischenablage als neue Datei (`Ctrl+V` im Explorer), damit ein Screenshot gleich bearbeitet werden kann.

## 2. Videos

**Braucht FFmpeg.** JavaFX kann Videos nur abspielen, nicht schreiben, und nur MP4 mit H.264. FFmpeg ist das Werkzeug, das fast alle Programme dafür nutzen. Wie es auf den Rechner kommt, steht unten bei den Entscheidungen.

So sieht der Bearbeiten-Modus aus:

```
┌──────────────────────────────────────────────┐
│                                              │
│                 Vorschau                     │
│                                              │
├──────────────────────────────────────────────┤
│ ▶  00:12.4 / 01:30.0          Trim  Crop  …  │
│ ▕▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▏ │  Vorschaubilder
│ ▕▁▂▃▅▃▂▁▁▂▅▇▅▃▂▁▁▁▁▂▃▂▁ ░░░░░░ ▁▂▃▅▃▂▁▂▃▂▁▁▏ │  Tonspur; ░ = herausgeschnitten
│        [I──────────O]                        │  Auswahl
└──────────────────────────────────────────────┘
```

| Werkzeug | Was es tut |
|---|---|
| **Kürzen** | Anfang und Ende setzen (`I`, `O`) |
| **Teile herausschneiden** | Auswahl markieren, `Del`. Beliebig viele Stellen, die Zeitleiste zeigt die Lücken |
| **Zuschneiden und drehen** | Rahmen wie beim Bild, etwa nur ein Fenster aus einer Bildschirmaufnahme |
| **Ton** | stumm schalten, lauter oder leiser, Tonspur als MP3 oder WAV speichern |
| **Standbild** | aktuelles Bild als PNG, gleich im Bildeditor öffnen |
| **Tempo** | 0,5× bis 4×, etwa um eine lange Installation zu raffen |
| **Exportieren** | Voreinstellungen statt Codec-Fragen: **Original**, **Web (MP4)**, **Klein für Chat und E-Mail** (Ziel in MB), **GIF** (mit Breite und Bildrate), **Nur Ton** |

**Schnell oder genau:** Kürzen ohne neues Kodieren dauert Sekunden, schneidet aber nur an Schlüsselbildern, also bis etwa eine Sekunde ungenau. Genaues Schneiden kodiert neu und dauert länger. Gimbal nimmt ab Werk das schnelle Verfahren und bietet **Exact cut** an.

**Andere Formate:** MKV, WebM, MOV und AVI lassen sich mit FFmpeg bearbeiten, aber nicht direkt in JavaFX abspielen. Für die Vorschau legt Gimbal im Hintergrund eine kleine MP4-Kopie an. Das steht in der Leiste unten, die Kopie wird danach gelöscht.

## 3. Audio

Gleiche Zeitleiste wie beim Video, nur mit großer Wellenform statt Bild.

| Werkzeug | Was es tut |
|---|---|
| **Schneiden** | Auswahl löschen, nur Auswahl behalten, an Markern teilen (`S`) und als einzelne Dateien speichern |
| **Ein- und ausblenden** | am Anfang und Ende oder für die Auswahl |
| **Lautstärke** | Regler, dazu **Normalize**, das die Datei auf eine übliche Lautheit bringt |
| **Stille** | lange Pausen finden und auf Wunsch kürzen |
| **Speichern als** | WAV, MP3, M4A, OGG, FLAC |

WAV kann Java selbst lesen und schreiben. Alles andere läuft über FFmpeg.

## Was ich bewusst weglasse

- **Mehrere Spuren und Übergänge:** Das ist ein eigenes Schnittprogramm, und es gibt gute. (Farbkorrektur und Effekte standen hier auch, seit dem 21.12. auf Wunsch doch dabei, siehe unten.)
- **Ebenen, Pinsel und Retusche im Bild:** Dafür gibt es GIMP und Co.
- **Aufnehmen** von Bildschirm oder Mikrofon: wäre eine eigene Idee, eventuell später.
- **Mehrere Clips zusammenfügen:** erst in einer späteren Stufe, siehe unten.

## Reihenfolge und Aufwand

| Stufe | Inhalt | Aufwand | Braucht |
|---|---|---|---|
| 1 | **Bilder** komplett, dazu Bild aus der Zwischenablage | mittel | nichts Neues |
| 2 | **FFmpeg-Anbindung** und **Video**: Zeitleiste, Kürzen, Herausschneiden, Zuschneiden, Ton, Standbild, Export mit Voreinstellungen, GIF | groß | FFmpeg |
| 3 | **Audio**: Wellenform, Schneiden, Blenden, Lautstärke, Formate | mittel | FFmpeg (WAV geht ohne) |
| 4 | später, wenn gewünscht: Clips zusammenfügen, Text einblenden, Tempo nur für Teile | mittel | FFmpeg |

Jede Stufe ist für sich nutzbar und kommt mit Tests:

- **Bildbearbeitung:** reine Funktionen, die Unit-Tests direkt prüfen.
- **FFmpeg:** echte Läufe mit kleinen erzeugten Dateien. Fehlt FFmpeg, werden diese Tests übersprungen, wie heute bei Rust und Co.
- **Oberfläche:** dazu ein Test, der die Bedienung durchspielt.

Danach kommen Doku und ein Eintrag in UMBAU.

## Entscheidungen vom 21.12.2026

1. **FFmpeg wird mitgeliefert** (LGPL-Version).
2. **Save** überschreibt das Original nach einer Rückfrage, **Save as** legt eine Kopie an.
3. Reihenfolge ist egal; ich fange mit Bildern an, weil sie nichts Neues brauchen.
4. **Keine Wiederherstellung:** Was nicht gespeichert ist, ist weg. Beim Schließen mit ungespeicherten Änderungen fragt Gimbal nach.
5. Etwas professioneller als zuerst gedacht: kein Photoshop, aber gut genug für alles, was man „schnell mal“ machen will.

## Ursprüngliche Fragen

1. **Woher kommt FFmpeg?**
   - **a) Mitliefern** (mein Vorschlag): rund 80 MB mehr im Paket. Läuft sofort, auch offline und vom USB-Stick. Ich nehme eine LGPL-Version, die man frei weitergeben darf. H.264 kodiert sie über den Encoder des Systems (Windows Media Foundation, macOS VideoToolbox) oder über OpenH264 von Cisco.
   - **b) Vom Rechner nehmen:** Gimbal sucht `ffmpeg` im PATH und bietet sonst die Installation an (`winget install Gyan.FFmpeg`, `brew install ffmpeg`, `apt install ffmpeg`). Das Paket bleibt klein, aber im Firmennetz ohne Installationsrechte geht Video dann nicht.
   - **c) Beides:** mitliefern im vollen Paket, und ein vorhandenes FFmpeg im PATH hat Vorrang.
2. **Speichern:** ab Werk als Kopie, Überschreiben nur nach Rückfrage. Oder lieber wie bei Texten direkt in die Datei, mit dem alten Stand im Papierkorb?
3. **Reihenfolge:** mit Bildern anfangen (schnell nutzbar, kein FFmpeg nötig) oder gleich mit Video?
4. **Bearbeitungen merken:** Soll Gimbal eine angefangene Bearbeitung nach einem Neustart wiederherstellen, etwa als Datei `.gimbal-edit.json` neben dem Video? Mein Vorschlag: zunächst nein. Bis zum Speichern hält Gimbal die Schritte im Speicher und warnt beim Schließen, wie bei ungespeichertem Text.

Wenn du die vier Punkte beantwortest oder sagst „wie vorgeschlagen“, fange ich mit Stufe 1 an.

## Stand der Umsetzung und nächste Schritte (21.12.2026)

So halten wir es fest, damit es morgen nahtlos weitergeht.

**Aus dem Gespräch vom 21.12.:** Das Konzept ist freigegeben. Du wünschst dir die Bearbeitung „etwas professioneller“: kein Photoshop, aber gut genug für alles, was man schnell machen will. Deine Antworten auf die vier Fragen stehen oben unter „Entscheidungen“: FFmpeg mitliefern, **Save** überschreibt nach Rückfrage, Reihenfolge egal, keine Wiederherstellung ungespeicherter Bearbeitungen.

**Fertig und getestet:**

- `media/ImageOps`: alle Bildfunktionen ohne Oberfläche, mit `ImageOpsTest`:
  - zuschneiden, drehen, spiegeln, Größe ändern
  - Helligkeit, Kontrast, Sättigung, Belichtung, Farbtemperatur, Graustufen, Sepia, Invertieren, Schärfen
  - schwärzen, verpixeln, weichzeichnen
  - Pfeil, Linie, Rahmen, Ellipse, Textmarker, Stift, Text, nummerierte Schritte
  - Rahmen mit Hintergrund, runden Ecken und Schatten für Screenshots
  - Farbwert an einer Stelle
- Beim Testen gefunden und behoben: Verpixeln und Weichzeichnen ließen bei durchsichtigen Bildern das Original durchschimmern.
- Neues Paket `media`. Laut `ArchitectureTest` darf es nur `core`, `ext`, `files` und `ui` benutzen, und `viewer` darf `media` benutzen. Der Test prüft jetzt auch voll ausgeschriebene Klassennamen, nicht nur Imports.
- Dabei aufgeräumt: `viewer/ImageTab` griff über einen solchen Namen auf den Editor zu. Jetzt geht das über `Workspace.openAsText`.

- **Bildeditor** (`ImageEdit`, `ImageEditor`): alles aus der Tabelle „Bilder“, dazu Bild aus der Zwischenablage und Symbolgrößen (`.ico` und PNG-Satz). Bedienung in [docs/dateien.md](docs/dateien.md#bilder-bearbeiten).
- **Audioeditor für WAV** (`AudioEdit`, `AudioEditor`): schneiden, blenden, teilen, Lautstärke, Lautheit angleichen, Pausen kürzen. Geht ohne FFmpeg.
- **Protokoll der Bedienschritte** (`core/ActionLog`, `ui/ActionRecorder`), siehe [docs/probleme-loesen.md](docs/probleme-loesen.md).

- **FFmpeg** (`media/Ffmpeg`): LGPL-Fassung im Paket, Quelle und Prüfsummen in `scripts/servers/ffmpeg.json`. Kodiert wird mit OpenH264, das läuft auf jedem Rechner gleich. Quelle ist `FFmpeg-Builds/FFmpeg-Builds`, das frühere `BtbN/FFmpeg-Builds`, auf das ffmpeg.org verweist (im November 2026 in eine Organisation umgezogen, gleiche GitHub-ID).
- **Videoeditor** (`VideoEdit`, `VideoEditor`): alles aus der Tabelle „Videos“.
- **Andere Tonformate:** MP3, M4A, OGG und FLAC lesen und schreiben, AIFF und AAC nur lesen.

- **Looks, Farben, Klang, Umwandeln** (Wunsch vom 21.12.: „sowas wie Lightroom, abgespeckt, für Bilder und Videos“):
  - `Grade` hält alle Regler als Zahlen, `Looks` die fertigen und eigenen Looks. `Develop` rechnet sie in Bilder ein, `Lut` macht für FFmpeg eine Farbtabelle daraus. So sieht der Export aus wie die Vorschau.
  - Die Vorschau im Video nimmt jedes gezeigte Bild auf und legt es umgerechnet darüber (`VideoStage`), weil JavaFX beim Abspielen keine Farbtabelle kennt.
  - `Title` zeichnet Text für Vorschau und Export mit demselben Code, `SoundEffects` beschreibt den Klang für Aufnahmen und Videos.
  - `Converter` und `ConvertDialog` wandeln um und fügen Videos zusammen, `MediaFormat` kennt die Formate, `Pictures` liest Bilder, die Java nicht versteht.
  - HDR-Aufnahmen vom Handy rechnet `VideoPlan` in normale Farben um, sonst wären sie flau.

**Noch offen**

- Das Linux-Paket mit FFmpeg ist nie gebaut worden, für den Mac gibt es keins zum Mitliefern.
- HEIC ist nur mit einer selbst gebauten, gekachelten Datei geprüft, nicht mit einem echten iPhone-Foto.
- Von Stufe 4 fehlt: Tempo nur für Teile.
- `Gpu` probiert aus, was die Karte kann: Zwischenbilder (`fruc_vulkan`, braucht NVIDIA), Vergrößern (`libplacebo`) und H.264 (NVENC, AMF). Fehlt etwas, rechnet der Prozessor. AMD ist nicht geprüft.
