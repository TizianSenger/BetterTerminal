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
| Bilder | PNG, JPG, GIF, BMP, WebP, SVG | Mausrad zoomt, Ziehen verschiebt, `←` `→` blättert im Ordner, `R` dreht. Fotos vom Handy stehen richtig herum. SVG öffnet sich als Bild, **Edit as text** öffnet es im Editor. **Edit** [bearbeitet](#bilder-bearbeiten) das Bild |
| Video | MP4 mit H.264 | Leertaste startet und hält an |
| Audio | MP3, AAC, WAV | wie Video; WAV lässt sich [bearbeiten](#ton-bearbeiten) |

Alles andere, etwa Word-Dateien oder MKV, öffnet das dafür installierte Programm.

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
| **Shape** | drehen, spiegeln, Größe ändern, Rand mit Schatten hinzufügen |
| Markieren | Pfeil, Linie, Rahmen, Ellipse, Textmarker, Stift, Text, fortlaufende Nummern. Farbe und Strichstärke stehen rechts davon |
| Markierung ändern | mit dem Pfeil links anklicken, ziehen oder mit `Entf` löschen. Nach dem Zuschneiden oder Drehen geht das nicht mehr, dann hilft Rückgängig |
| Unkenntlich machen | schwarzer Balken, verpixeln, weichzeichnen. **Für Passwörter den schwarzen Balken nehmen**, Verpixeltes lässt sich manchmal zurückrechnen |
| Farbe aufnehmen | Klick ins Bild kopiert den Wert, etwa `#1E2A3B` |
| **Adjust** | Helligkeit, Kontrast, Sättigung, Belichtung, Farbtemperatur, Schärfe, Schwarzweiß, Sepia, Invertieren |

- `Ctrl+Z` und `Ctrl+Y` gehen beliebig weit zurück und vor. **Compare** gedrückt halten zeigt das Original.
- **Save** überschreibt die Datei nach einer Rückfrage, die alte Fassung kommt in den Papierkorb.
- **Save as** (`Ctrl+Shift+S`) schreibt PNG, JPEG, BMP, ein Windows-Symbol (`.ico`) oder PNGs in allen Symbolgrößen und nennt vorher die Dateigröße. WebP, GIF und SVG kann Gimbal nur als Kopie speichern.
- Beim Speichern fallen Angaben aus der Kamera weg, etwa Ort und Datum der Aufnahme.
- Ungespeichertes ist nach dem Schließen weg, Gimbal fragt vorher nach.

## Ton bearbeiten

Geht mit WAV bis etwa 50 Minuten. **Edit** zeigt die Wellenform.

| Aktion | Kürzel |
|---|---|
| Bereich auswählen | ziehen, oder `I` für den Anfang und `O` für das Ende |
| Auswahl herausschneiden / nur sie behalten | `Entf` / **Keep only** |
| Abspielen, anhalten | `Leertaste`; mit Auswahl nur diese |
| 5 Sekunden zurück / vor | `J` / `L` |
| Teilen | `S` setzt eine Marke oder nimmt sie weg, **Save parts** schreibt jeden Teil in eine eigene Datei |
| Zoomen / verschieben | Mausrad / `Shift+Mausrad` |

**Fade in** und **Fade out** blenden die Auswahl, sonst die ersten und letzten zwei Sekunden. **Normalize** bringt die Aufnahme auf eine übliche Lautstärke (−16 LUFS), ohne zu übersteuern. **Shorten pauses** kürzt lange Stille auf 0,7 Sekunden. Rot in der Wellenform heißt übersteuert.

Alle Kürzel zum Bearbeiten lassen sich unter **Settings → Shortcuts** ändern.
