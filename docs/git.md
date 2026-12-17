# Git

Gimbal benutzt das installierte `git` mit deiner Konfiguration, deinen Anmeldedaten und Hooks.

## Infos im Prompt

In PowerShell und Git Bash steht hinter dem Pfad, was offen ist:

```
PS C:\projekt (main)  ↑2  ↓1  1 staged  3 unstaged  1 neu
```

| Anzeige | Bedeutung |
|---|---|
| `(main)` | Branch |
| `↑2` | zwei lokale Commits, die noch nicht hochgeladen sind |
| `↓1` | ein Commit auf dem Server, den du noch nicht hast |
| `1 staged` | Dateien für den nächsten Commit |
| `3 unstaged` | geänderte Dateien |
| `1 neu` | Dateien, die Git noch nicht kennt |
| `sauber` | nichts offen |

Außerdem erscheinen bei Bedarf Konflikte, Stashes und ein laufender Merge oder Rebase.

Unter **Settings → Git** wählst du Stil, Angaben und Reihenfolge. Eigene PowerShell-Prompts wie oh-my-posh lässt Gimbal unverändert.

Der Prompt zeigt den Stand, als er gezeichnet wurde. `Enter` aktualisiert ihn.

## Git-Panel

`Ctrl+Shift+G`, das Branch-Symbol links unten oder ein Klick auf den Branch in der unteren Leiste öffnet und schließt es.

- `+` und `−` neben einer Datei stagen sie oder nehmen sie zurück.
- Ein Klick auf eine Datei zeigt den Unterschied, ein Doppelklick öffnet sie. Oben rechts wechselst du zwischen untereinander (**Unified**) und nebeneinander (**Side by side**).
- Der Kreispfeil neben einer Datei verwirft ihre Änderungen, der neben der Überschrift alle. Der bisherige Stand landet im Papierkorb. Was gestagt ist, bleibt.
- Nachricht eingeben, `Ctrl+Enter` erstellt den Commit.
- **Amend last commit** ersetzt den letzten Commit, etwa für eine bessere Nachricht oder eine vergessene Datei. Liegt er schon auf dem Server, fragt Gimbal vorher nach.
- **Stash** legt alle Änderungen beiseite, auch neue Dateien. Sie stehen dann unter **Stashed**: Ein Klick zeigt den Inhalt, der Pfeil holt sie zurück, der Papierkorb löscht sie. Passen sie nicht konfliktfrei, bleibt der Eintrag stehen.
- Oben: abrufen (Fetch), holen (Pull), hochladen (Push).
- Der Branch-Name öffnet die Liste zum Wechseln und Anlegen. Schneller geht `Ctrl+Shift+B`.
- Unten steht der Verlauf. Noch nicht hochgeladene Commits sind mit „local only“ markiert.

## Automatischer Abruf

Alle fünf Minuten holt Gimbal mit `git fetch` den Stand vom Server, damit du von neuen Commits erfährst. Deine Dateien ändert das nicht. Ausgelassen werden Repositorys, deren eigene Einstellungen in `.git/config` beim Abrufen Programme starten könnten, etwa `core.sshCommand` oder ein eigener `credential.helper`. Dort holst du den Stand über den Knopf im Git-Panel. Abschaltbar unter **Settings → Git**.

## Was es nicht gibt

Merge-Konflikte löst du im Editor von Hand. Für Rebase und Ähnliches nimmst du das Terminal.

## Wenn der Pfad zu lang ist

Passt der Prompt nicht in eine Zeile, kürzt Gimbal den Pfad vorn: `PS …\web\src (main)`. Den ganzen Ort zeigt die Leiste unten. In Git Bash gilt stattdessen dein eigenes `PROMPT_DIRTRIM`, falls du es gesetzt hast.
