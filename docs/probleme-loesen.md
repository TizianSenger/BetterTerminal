# Probleme lösen

**Im Editor gibt es keine Fehler und Vorschläge.**
Steht oben eine Leiste mit **Trust** oder **Set up**? Dann dort klicken. Sonst mit `Ctrl+Shift+P` den Befehl **Code: restart language servers** ausführen. Was der Server meldet, steht in `C:\Users\<du>\.gimbal\lsp\logs`.

**Ein Java-Projekt zeigt sehr viele Fehler.**
Meist fehlen Maven-Bibliotheken. Im Terminal `mvn compile` ausführen und dessen Meldung lesen. Beim ersten Öffnen braucht der Server außerdem etwas Zeit, sein Stand steht unten in der Statuszeile.

**Der Editor meldet Java-Syntax als Fehler, die es gibt.**
Die Java-Version im Projekt ist niedriger, siehe [Sprachen](sprachen.md#java).

**Im Prompt stehen keine Git-Infos.**
Das geht in PowerShell, Git Bash und WSL, nicht in cmd, und nur in einem Repository. In WSL bleiben sie auch weg, wenn das Repository eigene Filter oder `core.fsmonitor` eingestellt hat. Eigene PowerShell-Prompts bleiben unverändert.

**Der Explorer folgt dem Terminal nicht.**
In WSL geht das mit Bash, zsh und fish, nicht mit anderen Shells. Sonst prüfen: **Settings → Terminal → Explorer follows the terminal**.

**`PKIX path building failed` oder andere Zertifikatsfehler.**
Siehe [Offline und Firmennetz](offline-und-firmennetz.md#eigenes-jdk-und-firmen-zertifikate).

**Ein Video startet nicht.**
Gimbal spielt MP4 mit H.264 direkt, alles andere über FFmpeg. Fehlt FFmpeg, bietet Gimbal an, die Datei mit einem anderen Programm zu öffnen. Es liegt dem Paket bei; aus den Quellen gestartet holt es `scripts\fetch-bundle.ps1`, sonst zählt eins im PATH.

**Etwas klappt nicht, und es steht nirgends warum.**
Gimbal schreibt ein Protokoll nach `C:\Users\<du>\.gimbal\logs\gimbal-0.log`. Bei einem Fehler hilft es, das Ende dieser Datei mitzuschicken.

**Was habe ich davor eigentlich gemacht?**
Das steht in `C:\Users\<du>\.gimbal\logs\actions.log`, in Gimbal über den Befehl **Help: show recent actions**: geöffnete Projekte und Dateien, benutzte Befehle, Debuggen mit Datei und Zeile, geänderte Einstellungen. Die Datei bleibt auf deinem Rechner. Getipptes, Dateiinhalte und Befehle aus dem Terminal stehen nicht darin, wohl aber Pfade und Dateinamen: vor dem Weitergeben kurz durchsehen. Abschalten: **Settings → Appearance → Keep a log of actions**.

**Wenn das Fenster nicht antwortet** (Windows meldet etwa „OpenJDK Platform binary antwortet nicht“): Steht das Fenster länger als 5 Sekunden, schreibt Gimbal von selbst auf, woran es hängt, nach `C:\Users\<du>\.gimbal\logs\freeze-<Datum>.txt`. Oben stehen die letzten 50 Bedienschritte, darunter zuerst der Oberflächen-Thread mit allen Aufrufen. Läuft das Fenster wieder, sagt die Leiste unten, wie lange es stand und wo die Datei liegt. Schick diese Datei mit, wenn du den Fehler meldest.

**Ein zweites Gimbal öffnet sich nicht.**
Das ist Absicht: Ein zweiter Start holt das offene Fenster nach vorn, sonst würden sich beide Einstellungen und Tabs überschreiben. Hängt das erste, startet nach zehn Sekunden trotzdem ein neues. Wer wirklich zwei braucht, gibt dem zweiten über die Umgebungsvariable `GIMBAL_HOME` einen eigenen Ordner.

**Gimbal startet mit Standardwerten.**
`settings.json` war nicht lesbar. Die alte Datei liegt daneben als `settings.json.broken`.
