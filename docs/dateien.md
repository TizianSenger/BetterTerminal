# Dateien ansehen

## Explorer

`Ctrl+Shift+E` blendet ihn ein und aus.

- Doppelklick auf einen Ordner wechselt hinein, der Pfeil davor klappt ihn nur auf.
- Rechtsklick: neu anlegen, umbenennen, Pfad kopieren, Terminal hier öffnen, in den Papierkorb.
- `F2` benennt um, `Entf` löscht in den Papierkorb, `Rücktaste` geht eine Ebene hoch.
- Ist eine Java-Datei im Editor offen und der Sprachserver bereit, benennt Umbenennen auch die Klasse und alle Verweise um. Sonst ändert sich nur der Dateiname, und Gimbal sagt es dazu.
- `Ctrl+V` legt ein Bild aus der Zwischenablage, etwa einen Screenshot, als PNG im gewählten Ordner ab.
- Farben zeigen den Git-Stand: `M` geändert, `N` neu.

Programme wie `.exe` startet Gimbal nie per Klick.

## Was Gimbal anzeigt

| Art | Formate | Bedienung |
|---|---|---|
| Markdown | `.md` | **Source**, **Split** oder **Preview** oben rechts |
| PDF | `.pdf` | blättern mit `Bild auf/ab`, suchen mit `Ctrl+F`, Zoom mit `Ctrl+Mausrad` |
| Bilder | PNG, JPG, GIF, BMP, WebP, SVG, TIFF; mit FFmpeg auch HEIC (iPhone), AVIF, JPEG XL, PSD, ICO, TGA, JPEG 2000, EXR und weitere | Mausrad zoomt, Ziehen verschiebt, `←` `→` blättert im Ordner, `R` dreht. Fotos vom Handy stehen richtig herum. SVG öffnet sich als Bild, **Edit as text** öffnet es im Editor. **Edit** [bearbeitet](#bilder-bearbeiten) das Bild |
| Video | MP4, MOV, MKV, WebM, AVI, WMV, MPG, VOB, MTS, M2TS, FLV, 3GP, OGV, MXF und weitere | Leertaste startet und hält an, **Edit** [bearbeitet](#videos-bearbeiten) |
| Audio | MP3, AAC, M4A, M4B, WAV, AIFF, OGG, Opus, FLAC, WMA, AMR, AC3, APE und weitere | wie Video, **Edit** [bearbeitet](#ton-bearbeiten) |

Alles andere, etwa Word-Dateien, öffnet das dafür installierte Programm. Rohdaten von Kameras (CR2, NEF, ARW) kann Gimbal nicht lesen. `.ts` gilt immer als TypeScript, nie als Video.

MP4 mit H.264, MP3, AAC und WAV spielt Gimbal direkt. Für alles andere legt FFmpeg erst eine Vorschau an, das dauert bei langen Videos einen Moment. Die Datei selbst bleibt unberührt. FFmpeg liegt im Windows- und Linux-Paket bei; auf dem Mac nimmt Gimbal das installierte, etwa von Homebrew.

![Markdown](bilder/markdown.png)

Die Markdown-Vorschau führt kein HTML und keine Skripte aus. Bilder aus dem Internet lädt sie nicht, sondern zeigt einen Link.

![PDF mit Suche](bilder/pdf.png)

Passwortgeschützte PDFs öffnen sich nach Eingabe des Passworts, das beim Tippen verdeckt bleibt.

Ändert sich ein offenes PDF oder Bild auf der Platte, etwa ein erzeugter Bericht, lädt Gimbal es von selbst neu. Zoom, Stelle und Suche bleiben. Ist die neue Fassung kaputt oder noch nicht fertig geschrieben, bleibt die alte stehen. Text markieren und Formulare ausfüllen geht in Gimbal nicht.

## Bilder bearbeiten

**Edit** unten im Betrachter schaltet die Werkzeuge ein, **Cancel** wieder aus.

| Werkzeug | So geht es |
|---|---|
| Zuschneiden | Rahmen ziehen, an Kanten und Ecken anpassen, `Enter`. Feste Verhältnisse wie 16:9 stehen daneben |
| Geraderücken | beim Zuschneiden den Regler **Straighten** ziehen; leere Ecken schneidet Gimbal weg |
| **Shape** | drehen, spiegeln, Farben umkehren, Größe ändern, Rand mit Schatten hinzufügen |
| Markieren | Pfeil, Linie, Rahmen, Ellipse, Textmarker, Stift, Text, fortlaufende Nummern. Farbe und Strichstärke stehen rechts davon |
| Markierung ändern | mit dem Pfeil links anklicken, ziehen oder mit `Entf` löschen. Nach dem Zuschneiden oder Drehen geht das nicht mehr, dann hilft Rückgängig |
| Unkenntlich machen | schwarzer Balken, verpixeln, weichzeichnen. **Für Passwörter den schwarzen Balken nehmen**, Verpixeltes lässt sich manchmal zurückrechnen |
| Farbe aufnehmen | Klick ins Bild kopiert den Wert, etwa `#1E2A3B` |
| **Adjust** (`C`) | [Looks und Farben](#looks-und-farben) |

- `Ctrl+Z` und `Ctrl+Y` gehen beliebig weit zurück und vor. **Compare** gedrückt halten zeigt das Original.
- **Save** überschreibt die Datei nach einer Rückfrage, die alte Fassung kommt in den Papierkorb.
- **Save as** (`Ctrl+Shift+S`) schreibt PNG, JPEG, WebP, AVIF, JPEG XL, TIFF, GIF, BMP, ein Windows-Symbol (`.ico`) oder PNGs in allen Symbolgrößen und nennt vorher die Dateigröße. GIF, SVG, HEIC und animiertes WebP kann Gimbal nur als Kopie speichern. AVIF verliert Durchsichtigkeit.
- Beim Speichern fallen Angaben aus der Kamera weg, etwa Ort und Datum der Aufnahme.
- Ungespeichertes ist nach dem Schließen weg, Gimbal fragt vorher nach.

## Looks und Farben

Gilt für Bilder und Videos gleich. **Adjust** oder die Taste `C` öffnet das Feld rechts:

- **Looks:** 14 fertige Stimmungen wie **Cinematic**, **Vintage** oder **Noir**, jede als kleine Vorschau mit deinem Bild. **Strength** regelt, wie stark der Look wirkt.
- **Auto** schlägt Werte für Licht und Farbe vor, **Reset** nimmt alles zurück.
- **Regler:** Licht (Belichtung, Kontrast, Lichter, Schatten, Weiß, Schwarz), Farbe (Temperatur, Tönung, Dynamik, Sättigung), **Color mixer** für einzelne Farben, **Toning** für Schatten und Lichter in verschiedenen Farben, Klarheit, Vignette, Korn, Schärfe und Rauschen. Doppelklick auf den Namen stellt einen Regler zurück.
- **Save look** hebt die jetzige Einstellung als eigenen Look auf. Er steht danach auch bei Videos und beim Umwandeln bereit; Rechtsklick löscht ihn. Eigene Looks liegen in `looks.json` im Profilordner.

Look und Regler bleiben bis zum Speichern änderbar und liegen unter den Markierungen: Ein roter Pfeil bleibt rot.

## Videos bearbeiten

**Edit** zeigt unter dem Video eine Zeitleiste mit Vorschaubildern und Tonspur. Auswählen, schneiden und abspielen geht mit denselben Tasten wie beim [Ton](#ton-bearbeiten); die Vorschau überspringt Herausgeschnittenes. Dazu kommen:

- **Zuschneiden:** Knopf mit dem Rahmen drücken und im Bild ziehen. **Remove crop** nimmt den Rahmen wieder weg.
- **Drehen**, **Tempo** von 0,25× bis 4×, **stumm** und **Lautstärke**.
- **Kamera:** speichert das Bild an dieser Stelle als PNG und öffnet es, dort lässt es sich gleich beschriften.
- **Adjust** (`C`): [Looks und Farben](#looks-und-farben), auch beim Abspielen zu sehen. Darunter Ein- und Ausblenden und **Steady a shaky recording** gegen leichtes Wackeln.
- **Text** (`T`): blendet Text ein, mit Größe, Farbe und Position. **Starts here** und **Ends here** legen fest, von wo bis wo. Schneidest du davor etwas heraus, wandert der Text mit.
- **Sound** (`M`): [Klang](#klang) wie beim Ton, dazu Musik unter dem ganzen Video.
- **Preview** (`P`): rechnet die nächsten 10 Sekunden genau so, wie sie exportiert werden. Nur dort hörst du Klang und Musik und siehst das beruhigte Bild. `Esc` geht zurück.

**Save** überschreibt MP4, MOV, MKV, WebM, AVI und WMV nach einer Rückfrage, die alte Fassung kommt in den Papierkorb; bei mehreren Tonspuren bleibt nur die erste. **Export** schreibt eine Kopie in einem dieser Formate, als GIF oder nur den Ton, auf Wunsch kleiner oder bis zu einer Größe in MB. Den Fortschritt zeigt die Leiste unten, **Stop export** bricht ab. **Copy command** kopiert den genauen FFmpeg-Befehl; mit Farben oder Text geht das nicht, weil dafür Hilfsdateien nötig sind.

Wer nur Anfang oder Ende kürzt, bekommt das in Sekunden und ohne Verlust, der Schnitt kann aber etwa eine Sekunde danebenliegen. **Exact cut** im Feld **Export** schneidet genau und kodiert dafür neu.

## Ton bearbeiten

**Edit** zeigt die Wellenform, bis etwa 50 Minuten Länge in CD-Qualität. Speichern geht als WAV, AIFF, FLAC, MP3, M4A, OGG, Opus und WMA. Die ersten drei bewahren alles, die anderen verlieren bei jedem Speichern ein wenig Qualität.

| Aktion | Kürzel |
|---|---|
| Bereich auswählen | ziehen, oder `I` für den Anfang und `O` für das Ende |
| Auswahl herausschneiden / nur sie behalten | `Entf` / **Keep only** |
| Abspielen, anhalten | `Leertaste`; mit Auswahl nur diese |
| 5 Sekunden zurück / vor | `J` / `L` |
| Teilen | `S` setzt eine Marke oder nimmt sie weg, **Save parts** schreibt jeden Teil in eine eigene Datei |
| Zoomen / verschieben | Mausrad / `Shift+Mausrad` |

**Fade in** und **Fade out** blenden die Auswahl, sonst die ersten und letzten zwei Sekunden. **Normalize** bringt die Aufnahme auf eine übliche Lautstärke (−16 LUFS), ohne zu übersteuern. **Shorten pauses** kürzt lange Stille auf 0,7 Sekunden. Rot in der Wellenform heißt übersteuert.

### Klang

**Sound** (`M`) öffnet die Klangregler. Braucht FFmpeg.

- **Voreinstellungen** wie **Clear voice**, **Podcast**, **Telephone** oder **Big room**
- **Clean up:** Rauschen und Brummen entfernen, scharfe S-Laute mildern, Lautstärke ausgleichen
- **Equalizer** für Bässe, Mitten und Höhen; **Effects** für Tonhöhe, Hall und Telefonklang
- **Speed** (nur beim Ton): 0,5× bis 2×, die Tonhöhe bleibt

## In ein anderes Format umwandeln

**Convert** unten im Betrachter, Rechtsklick im Explorer oder der Befehl **Media: convert to another format**. Das Original bleibt liegen, die neue Datei steht daneben.

- **Videos:** MP4, MOV, MKV, WebM, AVI, WMV, GIF oder nur der Ton. Passen Bild und Ton unverändert in das neue Format, etwa von MP4 nach MOV, dauert es Sekunden und verliert nichts. Untertitel fallen weg.
- **Bilder und Ton:** alle Formate, die Gimbal speichern kann.
- **Mehrere Dateien:** mit **Add files** dazunehmen. Bilder und Videos bekommen auf Wunsch alle denselben Look.
- **Videos zusammenfügen:** bei mehreren Videos **Join them into one video** ankreuzen. Alle bekommen die Größe des ersten.

**Media: stop converting** bricht ab.

Alle Kürzel zum Bearbeiten lassen sich unter **Settings → Shortcuts** ändern.
