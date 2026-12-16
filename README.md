# Nox

Terminal, Git, Datei-Explorer, Code-Editor und Wetter in einer Desktop-App. Java 21 + JavaFX.

## Starten

Voraussetzungen: JDK 21, Maven, Git.

```powershell
mvn compile exec:java        # direkt aus den Quellen
.\scripts\build-app.ps1      # baut dist\Nox\Nox.exe (Java ist enthalten)
```

In der IDE: `dev.nox.Launcher` starten, nicht `NoxApp`. JavaFX verweigert auf dem Classpath sonst den Start.

## Was drin ist

- **Terminal**: Tabs für PowerShell, Git Bash, cmd und WSL. Suche im Verlauf, Strg+Klick öffnet Links und Dateien (`Foo.java:12`), Hinweis bei langen Befehlen im Hintergrund.
- **Explorer**: folgt dem Terminal, und ein Doppelklick auf einen Ordner nimmt das Terminal mit. Läuft dort gerade ein Programm, bleibt es unberührt.
- **Git-Leiste**: Pfad, Branch, Unstaged, neue Dateien, Staged, lokale und eingehende Commits. Felder, Reihenfolge, Stil und Position sind einstellbar.
- **Git-Panel**: Stagen, Committen, Fetch, Pull, Push, Branches, Diffs und Verlauf.
- **Editor**: Syntax-Highlighting für rund 20 Sprachen, Wortvorschläge, Suchen und Ersetzen, F5 führt die Datei aus. Kein Language-Server, also keine Typprüfung und kein Refactoring.
- **Betrachter**: Bilder (PNG, JPG, GIF, BMP, WebP), Video (MP4 mit H.264), Audio (MP3, AAC, WAV).
- **Startseite**: Wetter heute, Stundenverlauf und die nächsten sieben Tage.

## Wichtige Tastenkürzel

| Kürzel | Aktion |
|---|---|
| Strg+Umschalt+P | Alle Befehle |
| Strg+P | Datei suchen |
| Strg+Umschalt+O | Zu Ordner springen |
| Strg+Umschalt+T / W | Terminal öffnen / Tab schließen |
| Strg+Tab | Nächster Tab |
| Strg+Umschalt+E / G | Explorer / Git-Panel |
| Strg+Umschalt+F | Im Terminal suchen |
| Strg+Komma | Einstellungen |

Alles ist in den Einstellungen unter „Tastenkürzel“ änderbar.

## Aufbau

| Paket | Inhalt |
|---|---|
| `core` | Einstellungen, Befehle, Hintergrundarbeit |
| `ext` | Erweiterungs-API und `AppContext` (alle Dienste an einer Stelle) |
| `terminal` | Shells, PTY, Terminal-Darstellung |
| `git` | Status, Leiste, Panel, Diff |
| `files`, `editor`, `viewer` | Explorer, Editor, Bild und Video |
| `weather`, `home` | Wetterdienst, Icons, Startseite |
| `theme`, `settings`, `ui` | Themes, Einstellungsseiten, Hauptfenster |

Regel für Threads: Oberfläche nur auf dem JavaFX-Thread, alles Langsame über `Async.run(...)`.

## Erweitern

**Theme**: eine JSON aus `src/main/resources/dev/nox/themes` nach `~/.nox/themes` kopieren, `id` und Farben ändern.

**Sprache**: ein Eintrag wie in `languages.json` als eigene Datei in `~/.nox/languages`.

**Code**: `NoxExtension` implementieren und in `META-INF/services/dev.nox.ext.NoxExtension` eintragen. `BuiltinExtension` zeigt alle Möglichkeiten. Beispiel für ein neues Feld in der Git-Leiste:

```java
public final class MyExtension implements NoxExtension {
    @Override
    public void register(AppContext app) {
        app.gitSegments.add(new GitSegment("files", "Alle Änderungen", "fth-layers", "info",
                (status, dir) -> new GitSegment.View(status.changes().size() + " Dateien", status.changes().isEmpty())));
    }
}
```

Genauso gehen `fileOpeners`, `homeWidgets`, `settingsPages`, `commands`, `shells`, `themes` und `languages`. Icon-Namen stehen auf [feathericons.com](https://feathericons.com), mit dem Präfix `fth-`.

## Tests

```powershell
mvn test                     # startet auch echte Shells und legt Test-Repos an
```

`scripts/ui-tour.sh` (Git Bash) fährt durch die ganze App, prüft die Bedienung mit echten Tastatur-Events und gibt am Ende den Ordner mit den Bildschirmfotos aus.

## Daten und Netzwerk

Einstellungen liegen in `~/.nox`. Ins Netz geht die App nur für das Wetter (open-meteo.com, erst nachdem ein Ort gewählt wurde) und für `git fetch`, das sich in den Git-Einstellungen abschalten lässt.

Wetterdaten: [Open-Meteo](https://open-meteo.com), CC BY 4.0, frei für nicht kommerzielle Nutzung.
