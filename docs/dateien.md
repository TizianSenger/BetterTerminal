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
| Bilder | PNG, JPG, GIF, BMP, WebP, SVG, TIFF; mit FFmpeg auch HEIC (iPhone), AVIF, JPEG XL, PSD, ICO, TGA, JPEG 2000, EXR und weitere; [RAW-Fotos](#raw-fotos) von Kameras | Mausrad zoomt, Ziehen verschiebt, `←` `→` blättert im Ordner, `R` dreht, `T` zeigt alle Bilder des Ordners als Streifen. Fotos vom Handy stehen richtig herum. SVG öffnet sich als Bild, **Edit as text** öffnet es im Editor. **Edit** [bearbeitet](#bilder-bearbeiten) das Bild |
| Video | MP4, MOV, MKV, WebM, AVI, WMV, MPG, VOB, MTS, M2TS, FLV, 3GP, OGV, MXF und weitere | Leertaste startet und hält an, **Edit** [bearbeitet](#videos-bearbeiten) |
| Audio | MP3, AAC, M4A, M4B, WAV, AIFF, OGG, Opus, FLAC, WMA, AMR, AC3, APE und weitere | wie Video, **Edit** [bearbeitet](#ton-bearbeiten) |

Alles andere, etwa Word-Dateien, öffnet das dafür installierte Programm. Rohdaten von Kameras entwickelt Gimbal selbst: CR2, CR3, NEF, ARW, DNG, RW2, ORF und RAF (auch X-Trans). Bei C-RAW (CR3 mit Wavelets) und komprimierten RAF zeigt es das Bild, das die Kamera hineingeschrieben hat. `.ts` gilt immer als TypeScript, nie als Video.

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
| Markierung ändern | mit dem Pfeil links anklicken (was sich anklicken lässt, bekommt unter der Maus einen hellen Rahmen), ziehen oder mit `Entf` löschen. Nach dem Zuschneiden oder Drehen geht das nicht mehr, dann hilft Rückgängig |
| Unkenntlich machen | schwarzer Balken, verpixeln, weichzeichnen. **Für Passwörter den schwarzen Balken nehmen**, Verpixeltes lässt sich manchmal zurückrechnen |
| Farbe aufnehmen | Klick ins Bild kopiert den Wert, etwa `#1E2A3B` |
| Seiten rechts | [Looks und Farben](#looks-und-farben), **Size** (`6`) zum Vergrößern bis 4K und für jede andere Größe, [**AI**](#bilder-mit-ki-bearbeiten) (`7`) |

- `Ctrl+Z` und `Ctrl+Y` (wie in Adobe-Programmen auch `Ctrl+Shift+Z`) gehen beliebig weit zurück und vor. Sie wirken, sobald man irgendwo in den Editor geklickt hat, auch neben das Bild. **Compare** gedrückt halten zeigt das Original.
- **Save** überschreibt die Datei nach einer Rückfrage, die alte Fassung kommt in den Papierkorb.
- **Save as** (`Ctrl+Shift+S`) schreibt PNG, JPEG, WebP, AVIF, JPEG XL, TIFF, GIF, BMP, ein Windows-Symbol (`.ico`) oder PNGs in allen Symbolgrößen und nennt vorher die Dateigröße. GIF, SVG, HEIC und animiertes WebP kann Gimbal nur als Kopie speichern. AVIF verliert Durchsichtigkeit.
- Beim Speichern fallen Angaben aus der Kamera weg, etwa Ort und Datum der Aufnahme.
- Ungespeichertes ist nach dem Schließen weg, Gimbal fragt vorher nach.

## Bilder mit KI bearbeiten

Die Seite **AI** (`7`) rechnet ganz auf deinem Rechner. Kein Bild verlässt ihn, es geht auch ohne Internet.

Erst zeigt Gimbal, was es gefunden hat, dann passiert etwas: **Rot ist, was sich ändert**, mit Umriss. Oben im Bild steht, was das Rot bedeutet.

| Knopf | Was er macht |
|---|---|
| **Select the subject**, **Select the background** | wählt die Person oder das Ding im Mittelpunkt aus, oder alles dahinter. Danach ist es ein Bereich unter **Areas** mit allen Reglern, wie Masken in Lightroom |
| **Paint over something** | mit dem Pinsel übermalen, was weg soll; Gimbal füllt die Stelle mit passendem Hintergrund |
| **Remove the subject** | findet das Motiv und entfernt es. Der Schatten bleibt, den übermalst du danach |
| **Remove the background** | stellt das Motiv frei. Als PNG speichern, sonst geht die Durchsichtigkeit verloren |
| **Bright eyes**, **Soft skin** | findet Gesichter, macht Augen klarer oder Haut weicher |
| **Repair a pixelated picture** | erkennt Klötzchen und zeichnet das Bild in derselben Größe neu |
| **Size** > **Draw new details with AI** | zeichnet beim Vergrößern neue Einzelheiten, statt nur Kanten zu schärfen |

- **Nachbessern:** Solange das Rot zu sehen ist, malt der Pinsel dazu, mit gedrückter `Alt`-Taste nimmt er weg. Der Kreis um die Maus zeigt seine Größe, der Regler daneben ändert sie. `Ctrl+Z` nimmt den letzten Strich zurück.
- `Enter` oder der Knopf oben (**Select**, **Remove**, **Cut out**) führt es aus, `Esc` oder **Discard** verwirft die Auswahl.
- Ein Balken zeigt, wie weit es ist, **Cancel** bricht ab. Danach geht es mit `Ctrl+Z` wie jeder andere Schritt zurück.
- Mit einer Grafikkarte dauert das meiste einige Sekunden, ohne ein Mehrfaches. Das Motiv zu suchen braucht am meisten Speicher, rund 6 GB.
- **Neu gezeichnet heißt erfunden.** Aus einem verpixelten Gesicht wird ein glaubwürdiges, nicht das echte. Als Beweis oder zum Erkennen einer Person taugt es nicht.
- Für Videos gibt es das nicht, ein Bild in Full HD braucht dafür mehrere Sekunden. Über etwa 6 Millionen Bildpunkte vergrößert Gimbal ohne KI.

## RAW-Fotos

Gimbal entwickelt RAW-Fotos selbst, ohne Zusatzprogramm. Helligkeit und Farben orientieren sich am Bild, das die Kamera selbst gemacht hat.

| Kamera | Dateien |
|---|---|
| Canon | `.cr2` |
| Nikon | `.nef`, `.nrw`, außer „High Efficiency“ |
| Sony | `.arw`: unkomprimiert, komprimiert und verlustfrei in voller Größe |
| Adobe DNG | `.dng`, auch von Pentax, Ricoh, Leica, Drohnen und Handys |

**Edit** öffnet die Seite **RAW**: Belichtung bis vier Stufen heller oder dunkler und Weißabgleich, gerechnet aus den Messwerten des Sensors. Zu helle Himmel und dunkle Ecken bekommen so Zeichnung zurück, die in einem JPEG verloren wäre. Danach gelten Looks, Bereiche und KI wie bei jedem Bild.

- Das RAW bleibt immer unverändert, gespeichert wird eine Kopie, vorgeschlagen ist JPEG.
- Viele auf einmal: im Explorer markieren, **Convert to another format …**, auf Wunsch mit einem Look für alle.
- Bei anderen Dateien, etwa Canon `.cr3`, Fujifilm `.raf`, Panasonic `.rw2` und Olympus `.orf`, zeigt und bearbeitet Gimbal das fertige JPEG, das die Kamera mit hineinlegt. Die Seite **RAW** fehlt dann.
- Objektivfehler wie Verzeichnung gleicht Gimbal nicht aus.

## Looks und Farben

Gilt für Bilder und Videos gleich. Die Leiste rechts teilt alles in Seiten auf, `1` bis `5` öffnen sie:

- **Looks** (`1`): 28 fertige Stimmungen wie **Cinematic**, **Vintage** oder **Noir**, jede als kleine Vorschau mit deinem Bild. Fährst du mit der Maus darüber, siehst du den Look sofort im großen Bild. **Strength** regelt, wie stark er wirkt.
- **Light** (`2`): Belichtung, Kontrast, Lichter, Schatten, Weiß und Schwarz, dazu eine Gradationskurve für alles zusammen oder je Farbe. **Auto** schlägt Werte vor. Am Histogramm kannst du direkt ziehen, jeder Abschnitt gehört zu einem Regler.
- **Color** (`3`): Temperatur, Tönung, Dynamik, Sättigung, drei Farbräder für Schatten, Mitten und Lichter und Regler für einzelne Farben.
- **Effects** (`4`): Klarheit, Leuchten, Vignette, Korn, Schärfe und Rauschen.
- **Areas** (`5`): ändert nur einen Teil des Bildes, etwa einen zu hellen Himmel oder die Schärfe im Hintergrund. Vorlage anklicken, dann die Punkte im Bild an ihren Platz ziehen. Bei Bildern finden **Subject** und **Background** das Motiv mit der KI. Rot zeigt, wo der ausgewählte Bereich wirkt; beim Ziehen eines Reglers verschwindet es, damit du die Wirkung siehst, und **Show the area in red** schaltet es ab. Fährst du über eine Zeile der Liste, leuchtet ihr Bereich auf; der Mülleimer in der Zeile löscht ihn.
- **Vergleichen:** **Compare** gedrückt halten zeigt das Original, `B` stellt Vorher und Nachher mit einem Schieber nebeneinander.
- Doppelklick auf einen Regler oder seinen Namen stellt ihn zurück, **Reset all** alles. Mit den Pfeiltasten geht es in Einerschritten, mit `Shift` in Zehnerschritten.
- **Save as look** hebt die jetzige Einstellung als eigenen Look auf. Er steht danach auch bei Videos und beim Umwandeln bereit; Rechtsklick löscht ihn. Eigene Looks liegen in `looks.json` im Profilordner.

Look und Regler bleiben bis zum Speichern änderbar und liegen unter den Markierungen: Ein roter Pfeil bleibt rot.

## Videos bearbeiten

**Edit** zeigt unter dem Video eine Zeitleiste mit Vorschaubildern und Tonspur. Auswählen, schneiden und abspielen geht mit denselben Tasten wie beim [Ton](#ton-bearbeiten); die Vorschau überspringt Herausgeschnittenes. Dazu kommen:

- **Zuschneiden:** Knopf mit dem Rahmen drücken und im Bild ziehen. **Remove crop** nimmt den Rahmen wieder weg.
- **Drehen**, **Tempo** von 0,25× bis 4×, **stumm** und **Lautstärke**. Ist ein Stück der Zeitleiste markiert, gilt das Tempo nur dafür, etwa als Zeitlupe; die Stelle bleibt dabei an ihrem Platz im Film, auch wenn davor noch geschnitten wird. Mit 1× wird sie wieder normal.
- **Bild im Bild:** Der Knopf mit den zwei Rechtecken legt ein zweites Video ins Bild, über die markierte Stelle oder ab dem Cursor so lange, wie es dauert. Im selben Menü stehen für jedes Ecke, Größe (25, 35 oder 50 % der Breite) und Entfernen. Die Vorschau zeigt einen Rahmen mit dem Namen; gerechnet wird das Bild beim Speichern.
- **Kamera:** speichert das Bild an dieser Stelle als PNG und öffnet es, dort lässt es sich gleich beschriften.
- [Looks und Farben](#looks-und-farben), auch beim Abspielen zu sehen. Auf der Seite **Effects** stehen außerdem Ein- und Ausblenden und **Steady a shaky recording** gegen leichtes Wackeln.
- **Cut pauses:** schneidet alle Stellen heraus, an denen niemand spricht.
- **Text** (`T`): sechs Stile, vier Animationen. Den Text ziehst du im Bild an seinen Platz und in der Zeitleiste auf seine Zeit, an den Enden wird er länger oder kürzer. Schneidest du davor etwas heraus, wandert der Text mit.
- **Sound** (`M`): [Klang](#klang) wie beim Ton, dazu Musik unter dem ganzen Video.
- **Preview** (`P`): rechnet die nächsten 10 Sekunden genau so, wie sie exportiert werden. Nur dort hörst du Klang und Musik und siehst das beruhigte Bild. `Esc` geht zurück.
- **Enhance** (`6`): vergrößert bis 4K und rechnet fehlende Zwischenbilder dazu, bis 120 Bilder je Sekunde. Das macht ruckelige Kameras und Zeitlupen flüssig. Mit einer neueren NVIDIA-Karte dauert das Sekunden, sonst rechnet der Prozessor, und das dauert. Vergrößern macht Kanten sauber und scharf, erfindet aber keine Einzelheiten.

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
- **Mehrere Dateien:** mit **Add files** dazunehmen. Bilder und Videos bekommen auf Wunsch alle denselben Look, Videos auch 4K und 60 Bilder je Sekunde.
- **Videos zusammenfügen:** bei mehreren Videos **Join them into one video** ankreuzen. Alle bekommen die Größe des ersten. Unter **Transition** lässt sich ein Übergang wählen: Bild und Ton blenden 0,5, 1 oder 2 Sekunden ineinander, der fertige Film wird um jede Blende so viel kürzer.

**Media: stop converting** bricht ab.

Alle Kürzel zum Bearbeiten lassen sich unter **Settings → Shortcuts** ändern.
