# Dateien ansehen

## Explorer

`Ctrl+Shift+E` blendet ihn ein und aus.

- Doppelklick auf einen Ordner wechselt hinein, der Pfeil davor klappt ihn nur auf.
- Rechtsklick: neu anlegen, umbenennen, Pfad kopieren, Terminal hier öffnen, in den Papierkorb.
- `F2` benennt um, `Entf` löscht in den Papierkorb, `Rücktaste` geht eine Ebene hoch.
- Ist eine Java-Datei im Editor offen und der Sprachserver bereit, benennt Umbenennen auch die Klasse und alle Verweise um. Sonst ändert sich nur der Dateiname, und Gimbal sagt es dazu.
- Farben zeigen den Git-Stand: `M` geändert, `N` neu.

Programme wie `.exe` startet Gimbal nie per Klick.

## Was Gimbal anzeigt

| Art | Formate | Bedienung |
|---|---|---|
| Markdown | `.md` | **Source**, **Split** oder **Preview** oben rechts |
| PDF | `.pdf` | blättern mit `Bild auf/ab`, suchen mit `Ctrl+F`, Zoom mit `Ctrl+Mausrad` |
| Bilder | PNG, JPG, GIF, BMP, WebP, SVG | Mausrad zoomt, Ziehen verschiebt, `←` `→` blättert im Ordner, `R` dreht. Fotos vom Handy stehen richtig herum. SVG öffnet sich als Bild, **Edit as text** öffnet es im Editor |
| Video | MP4 mit H.264 | Leertaste startet und hält an |
| Audio | MP3, AAC, WAV | wie Video |

Alles andere, etwa Word-Dateien oder MKV, öffnet das dafür installierte Programm.

![Markdown](bilder/markdown.png)

Die Markdown-Vorschau führt kein HTML und keine Skripte aus. Bilder aus dem Internet lädt sie nicht, sondern zeigt einen Link.

![PDF mit Suche](bilder/pdf.png)

Passwortgeschützte PDFs öffnen sich nach Eingabe des Passworts, das beim Tippen verdeckt bleibt.

Ändert sich ein offenes PDF oder Bild auf der Platte, etwa ein erzeugter Bericht, lädt Gimbal es von selbst neu. Zoom, Stelle und Suche bleiben. Ist die neue Fassung kaputt oder noch nicht fertig geschrieben, bleibt die alte stehen. Text markieren und Formulare ausfüllen geht in Gimbal nicht.
