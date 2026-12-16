# Probleme lösen

**Im Editor gibt es keine Fehler und Vorschläge.**
Steht oben eine Leiste mit **Vertrauen** oder **Einrichten**? Dann dort klicken. Sonst mit `Strg+Umschalt+P` den Befehl **Sprachserver neu starten** ausführen. Was der Server meldet, steht in `C:\Users\<du>\.nox\lsp\logs`.

**Ein Java-Projekt zeigt sehr viele Fehler.**
Meist fehlen Maven-Bibliotheken. Im Terminal `mvn compile` ausführen und dessen Meldung lesen. Beim ersten Öffnen braucht der Server außerdem etwas Zeit, sein Stand steht unten in der Statuszeile.

**Der Editor meldet Java-Syntax als Fehler, die es gibt.**
Die Java-Version im Projekt ist niedriger, siehe [Sprachen](sprachen.md#java).

**Im Prompt stehen keine Git-Infos.**
Das geht nur in PowerShell und Git Bash, und nur in einem Repository. Eigene PowerShell-Prompts bleiben unverändert.

**Der Explorer folgt dem Terminal nicht.**
In WSL ist das nicht möglich. Sonst prüfen: **Einstellungen → Terminal → Explorer folgt dem Terminal**.

**`PKIX path building failed` oder andere Zertifikatsfehler.**
Siehe [Offline und Firmennetz](offline-und-firmennetz.md#eigenes-jdk-und-firmen-zertifikate).

**Ein Video startet nicht.**
Nox spielt nur MP4 mit H.264.

**Nox startet mit Standardwerten.**
`settings.json` war nicht lesbar. Die alte Datei liegt daneben als `settings.json.broken`.
