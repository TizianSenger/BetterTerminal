# Offline und Firmennetz

## Auf einen Rechner ohne Netz übertragen

Den ganzen Ordner `Gimbal` auf einen USB-Stick kopieren und dort oder vom Stick aus starten.

**Liegt bei:** vollständiges Java 21, Node, die Sprachserver für Java, Python, TypeScript, JavaScript, HTML, CSS, JSON, YAML und Bash, die Schrift.

**Liegt nicht bei:**

| Was | Folge | Abhilfe |
|---|---|---|
| Git | keine Git-Funktionen | Git für Windows installieren |
| Maven-Bibliotheken | Editor meldet fehlende Klassen | Ordner `C:\Users\<du>\.m2` mitnehmen |
| Python selbst | Analyse geht, Ausführen nicht | Python installieren |
| Werkzeuge für Go, Rust, C, C++, C# | nur Farben | siehe [Sprachen](sprachen.md) |

Ohne Netz zeigt das Wetter-Widget einen Hinweis. Alles andere läuft normal.

## Wann Gimbal ins Netz geht

- **Weather** zu open-meteo.com, nur mit gewähltem Ort.
- **`git fetch`** zu deinen eigenen Git-Servern, abschaltbar.
- **Maven und Gradle**, wenn der Java-Server Abhängigkeiten deines Projekts lädt.

Gimbal sendet keine Nutzungsdaten. Für die Git-Infos im Prompt spricht die Shell über `127.0.0.1` mit Gimbal, von außen ist das nicht erreichbar.

## Eigenes JDK und Firmen-Zertifikate

In vielen Firmen prüft ein Proxy den HTTPS-Verkehr mit einem eigenen Zertifikat. Gimbal vertraut deshalb zusätzlich dem Windows-Zertifikatsspeicher, in dem die IT solche Zertifikate normalerweise verteilt. Das gilt für Gimbal selbst und für den Java-Server.

Stecken die Zertifikate nur in einem eigenen JDK:

1. **Settings → Editor → JDK for Java projects: … → Choose folder …**.
2. Den Ordner wählen, in dem `bin\javac.exe` liegt.

Ab Version 21 läuft der Java-Server damit und übernimmt dessen Zertifikate. Ein älteres JDK benutzt Gimbal als Grundlage für Projekte dieser Version.

## Proxy

Gimbal übernimmt den Proxy aus den Windows-Einstellungen. Verlangt er eine eigene Anmeldung mit Name und Passwort, wird das nicht unterstützt.

Git und Maven im Terminal benutzen ihre eigene Konfiguration.
