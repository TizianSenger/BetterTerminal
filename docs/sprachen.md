# Sprachen

Gimbal unterscheidet zwei Dinge:

- **Farben** macht Gimbal selbst. Das funktioniert immer.
- **Verstehen** (Fehler, Vorschläge, Umbenennen) übernimmt ein Sprachserver. Das ist ein eigenes Programm, das nur läuft, wenn du eine Datei dieser Sprache öffnest.

## Übersicht

| Sprache | Farben | Fehler | Vorschläge | Sprachserver | Debuggen |
|---|---|---|---|---|---|
| Java | ja | ja | ja | liegt bei | ja |
| Python | ja | ja | ja | liegt bei | ja |
| TypeScript | ja | ja | ja | liegt bei | ja |
| JavaScript | ja | Syntaxfehler | ja | liegt bei | ja |
| HTML | ja | nein | ja | liegt bei | – |
| CSS, SCSS, Less | ja | ja | ja | liegt bei | – |
| JSON | ja | ja | nein | liegt bei | – |
| YAML | ja | ja | nein | liegt bei | – |
| Bash | ja | mit installiertem `shellcheck` | ja | liegt bei | – |
| Go, Rust, C, C++, C# | ja | ja* | ja* | selbst installieren | nur Go, mit Delve |
| Kotlin, Groovy, SQL, PowerShell, Batch, XML, Markdown, INI/TOML, Dockerfile | ja | nein | nur Wörter aus der Datei | – | – |

\* Angebunden, aber noch nicht mit diesen Servern erprobt.

## Server nachinstallieren

Beim Öffnen einer Datei zeigt der Editor, was fehlt. **Install in terminal** führt den Befehl sichtbar aus. Das Werkzeug der Sprache muss vorher da sein:

| Sprache | Braucht | Befehl |
|---|---|---|
| Go | Go | `go install golang.org/x/tools/gopls@latest` |
| Rust | rustup | `rustup component add rust-analyzer` |
| C, C++ | einen Compiler | `winget install LLVM.LLVM` |
| C# | .NET SDK | `dotnet tool install --global csharp-ls` |

Danach zum Tab zurückkehren, Gimbal erkennt den Server. Klappt das nicht, Gimbal neu starten, damit der geänderte PATH gilt.

## Java

Der Server ist der Eclipse JDT Language Server, dieselbe Engine wie in VS Code. Er läuft mit JDK 21 oder neuer, ein passendes liegt bei.

Die **Java-Version deines Projekts** ist davon unabhängig. Gimbal liest sie aus `pom.xml` oder `build.gradle`:

```xml
<maven.compiler.release>17</maven.compiler.release>
```

Steht dort 17, meldet der Editor neuere Sprachmittel als Fehler. Ein bestimmtes JDK wählst du unter **Settings → Editor → JDK for Java projects**.

## Python

Eine virtuelle Umgebung namens `.venv`, `venv` oder `env` im Projektordner benutzt Gimbal von selbst. Ihre Pakete sind dann bekannt.

## Vertrauen

Beim Analysieren von Java, Python, TypeScript, Go, Rust, C und C# kann Code aus dem Projekt laufen, etwa Build-Skripte. Deshalb fragt Gimbal beim ersten Mal. Vertraue nur Projekten, deren Herkunft du kennst. Die Liste lässt sich in den Einstellungen zurücksetzen.

Dieselbe Liste gilt für Git, siehe [Git: Fremde Repositorys](git.md#fremde-repositorys).
