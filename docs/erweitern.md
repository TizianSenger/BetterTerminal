# Erweitern

## Theme

1. Eine Datei aus `src/main/resources/dev/gimbal/themes` nach `C:\Users\<du>\.gimbal\themes` kopieren.
2. `id`, `name` und Farben ändern. `ansi` sind die 16 Terminalfarben.
3. **Settings → Appearance → Reload**.

## Sprache für die Farben

Eine JSON-Datei in `C:\Users\<du>\.gimbal\languages`, danach Gimbal neu starten:

```json
{
  "id": "lua",
  "name": "Lua",
  "extensions": ["lua"],
  "lineComment": "--",
  "run": "lua {file}",
  "rules": [
    { "style": "comment", "regex": "--[^\\n]*+" },
    { "style": "string", "use": "double-string" },
    { "style": "keyword", "words": "and do else elseif end for function if in local not or repeat return then until while" },
    { "style": "number", "use": "number" }
  ]
}
```

Die erste passende Regel gewinnt. Fertige Muster für `use` stehen in `SharedPatterns.java`, `run` ist der Befehl für `F5`.

## Eigener Code

`GimbalExtension` implementieren und den Klassennamen in `META-INF/services/dev.gimbal.ext.GimbalExtension` eintragen. Alles, was Gimbal mitbringt, meldet sich genauso an, siehe `BuiltinExtension.java`.

```java
public final class MeineErweiterung implements GimbalExtension {
    @Override
    public void register(AppContext app) {
        // Angabe im Git-Prompt
        app.gitSegments.add(new GitSegment("files", "Alle Änderungen", "#", "Dateien", "info",
                status -> status.changes().size()));

        // Widget: 2 Felder breit, 1 hoch
        app.homeWidgets.add(new HomeWidget("hallo", "Hallo", "grüßt", 2, 1, 1, 1,
                a -> new StackPane(new Label("Hallo!"))));

        // Befehl für Palette und Tastenkürzel
        app.commands.register(new AppCommand("hallo.sagen", "Hallo sagen", "fth-smile", "Ctrl+Shift+J",
                () -> app.workspace().toast("Hallo!", Workspace.Tone.INFO)));

        // Sprachserver vom PATH
        app.lsp.register(ServerSpec.of("lua", "Lua", Set.of("lua"),
                ordner -> Optional.of(List.of("lua-language-server"))).readsOnly());
    }
}
```

| Anmelden bei | Wofür |
|---|---|
| `app.fileActions` | eigene Einträge im Menü einer Datei im Explorer |
| `app.fileOpeners` | Dateiarten mit eigenem Tab, der zuletzt angemeldete passende gewinnt |
| `app.homeWidgets` | Widgets der Startseite |
| `app.gitSegments` | Angaben im Git-Prompt |
| `app.settingsPages` | Seiten in den Einstellungen |
| `app.work` | erfährt, wenn getippt, gebaut, getestet, committet oder gesucht wird |
| `app.activity` | meldet leise in der Leiste unten, was deine Erweiterung von sich aus tut: `note("Synced notes")` oder `start("Syncing …")` und später `done()` |
| `app.commands` | Befehle und Tastenkürzel; mit `AppCommand.Scope.EDITOR` oder `TERMINAL` gilt das Kürzel nur dort |
| `app.shells`, `app.themes`, `app.languages`, `app.lsp` | Shells, Themes, Sprachen, Sprachserver |

Icon-Namen stehen auf [feathericons.com](https://feathericons.com), mit dem Präfix `fth-`.
