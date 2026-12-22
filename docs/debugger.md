# Debugger

![Angehaltenes Programm mit Aufrufen und Variablen](bilder/debugger.png)

Mit dem Debugger hältst du ein Programm an einer Zeile an und siehst dir an, was in den Variablen steht. Das geht mit Java, Kotlin, Groovy, Python, JavaScript, TypeScript, Go, C, C++, Rust, C# und PowerShell.

| Sprache | Was dafür da sein muss |
|---|---|
| Java | nichts, das JDK bringt alles mit |
| Python | Python selbst; der Debugger (debugpy) liegt bei |
| JavaScript, TypeScript | nichts; der Debugger (js-debug) und Node liegen bei. TypeScript braucht Node 22.18 oder neuer |
| Go | Go und Delve. Fehlt Delve, bietet Gimbal an, es zu installieren |
| C, C++ | clang oder gcc und lldb-dap. Windows: beides in llvm-mingw, Mac: die Xcode Command Line Tools, Linux: die Pakete `clang` und `lldb`. Fehlt etwas, bietet Gimbal an, es zu installieren |
| Rust | Rust (rustup) und lldb-dap wie bei C. Vec, String und Co. zeigt Gimbal mit den Darstellungen, die Rust für lldb mitbringt |
| C# | das .NET SDK; der Debugger (netcoredbg) liegt unter Windows bei, sonst muss er im PATH stehen. Das Programm läuft im Terminal: Dort steht seine Ausgabe, und dort tippst du, was `Console.ReadLine` liest |
| Kotlin | der Kotlin-Compiler (`kotlinc` im PATH oder unter `KOTLIN_HOME`); angehalten wird mit dem Java-Debugger von Gimbal |
| Groovy | Groovy (`groovyc` im PATH oder unter `GROOVY_HOME`); Skripte und Klassen mit `main`, ebenfalls mit dem Java-Debugger |
| PowerShell | nichts; die PowerShell Editor Services liegen bei. Sie nehmen PowerShell 7 (`pwsh`), wenn es im PATH steht, sonst unter Windows die eingebaute 5.1. Das Skript läuft im Terminal: Dort steht seine Ausgabe, und dort tippst du, was `Read-Host` liest |

Bei Python, JavaScript, TypeScript, Go, C, C++, Rust, C# und PowerShell startet Gimbal die offene Datei. Bei Java siehe [Was gestartet wird](#was-gestartet-wird).

## In drei Schritten

1. Klicke links neben eine Zeilennummer oder drücke `F9`. Ein roter Punkt erscheint, das ist ein Haltepunkt.
2. Drücke `Shift+F9` oder oben rechts auf **Debug**. Das Programm startet in einem Terminal, dort siehst du auch seine Ausgabe und kannst Eingaben machen.
3. Am Haltepunkt bleibt es stehen. Die Zeile ist hervorgehoben, unten stehen links die Aufrufe und rechts die Variablen.

| Aktion | Kürzel |
|---|---|
| Haltepunkt setzen oder entfernen | `F9` |
| Nur anhalten, wenn eine Bedingung stimmt | `Alt+F9` oder Rechtsklick auf den Punkt |
| Starten | `Shift+F9` |
| Weiterlaufen | `F5` oder `Ctrl+F8` |
| Zur nächsten Zeile | `F10` |
| In die Methode hinein | `F11` |
| Aus der Methode heraus | `Shift+F11` |
| Beenden | `Shift+F5` |

## Werte ansehen

- Fahre mit der Maus über einen Namen im Code, dann erscheint sein Wert.
- Listen, Maps und Objekte lassen sich in der Leiste unten aufklappen.
- Rechts oben in der Leiste gibst du Ausdrücke wie `gast.name`, `zahlen[2]` oder `liste.size()` ein. Bei Java gehen Rechnen und Aufrufe mit Parametern nicht, bei den anderen Sprachen schon, etwa `len(gaeste)` oder `a + 1`. Vorsicht: Was der Ausdruck aufruft, läuft wirklich im Programm.
- Ein Klick auf einen Aufruf links zeigt dessen Stelle und Variablen.

Bei einer Ausnahme, die niemand abfängt, hält Gimbal an, bevor das Programm endet. Bei Go ist das ein `panic`; den Text dazu kann Delve nicht bei jeder Go-Version lesen, dann steht dort nur „panic“.
Bei C und C++ hält Gimbal bei einem Absturz an, etwa einem Zugriff auf `NULL`, bei Rust bei einem `panic`. Ein Absturz in C oder C++ lässt sich nicht fortsetzen, „Weiterlaufen“ beendet dann das Programm.

## Was gestartet wird

**Python, JavaScript, TypeScript, Go, PowerShell:** die offene Datei. Ist gerade keine offen, die zuletzt debuggte. Python nimmt die virtuelle Umgebung des Projekts (`.venv`, `venv` oder `env`), sonst das Python des Rechners. Bei Go startet in einem Modul das ganze Paket des Ordners.

**C, C++, Rust, C#:** Gimbal übersetzt zuerst, ohne Optimierung und mit Debug-Informationen. Scheitert das, steht die Meldung des Compilers in der Benachrichtigung.

- **C und C++:** Liegt über der Datei eine `CMakeLists.txt`, baut Gimbal das Projekt im Debug-Modus in den Ordner `build-gimbal-debug`, mit demselben Compiler wie bei einzelnen Dateien (unter Windows mit Ninja oder MinGW-Make, auch wenn Visual Studio installiert ist, denn dessen Debug-Informationen liest lldb nicht zuverlässig), und startet das Programm, zu dem die Datei gehört. Mit einem `Makefile` ruft es `make` mit Debug-Schaltern auf und startet das Programm, das dabei neu entsteht. Sonst übersetzt es die eine Datei mit clang oder gcc.
- **Rust:** In einem Projekt mit `Cargo.toml` baut `cargo build` das Programm, sonst übersetzt `rustc` die Datei allein.
- **C#:** Gebaut wird das nächste `.csproj` über der Datei. Ohne Projekt baut .NET 10 die Datei allein.

**Java:** Hat die offene Datei eine `main`-Methode, startet sie. Sonst das zuletzt gestartete Programm oder das einzige im Projekt; gibt es mehrere, fragt Gimbal.

- **Einzelne Datei** ohne Projekt: Gimbal übersetzt sie selbst.
- **Maven und Gradle:** Übersetzen und Klassenpfad übernimmt der Java-Sprachserver. Dafür muss dem Projekt vertraut sein, siehe [Sprachen](sprachen.md).

## An ein laufendes Java-Programm anhängen

Für alles, was Gimbal nicht selbst startet, etwa Tests mit Maven oder ein Server:

1. Das Programm mit offener Debug-Schnittstelle starten. Für Maven-Tests ist das `mvn test -Dmaven.surefire.debug`, es wartet dann auf Port 5005. Sonst gehört `-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=5005` hinter `java`.
2. Mit `Ctrl+Shift+P` den Befehl **Debug: attach to a running program** wählen und den Port eingeben.

**Stop** trennt hier nur die Verbindung, das Programm läuft weiter.

## Gut zu wissen

- **Bedingungen** wie `i == 100` oder `name == "Ada"` machen aus dem Punkt einen Ring. In Java gehen Vergleiche, `&&`, `||`, `!` und Klammern, aber keine Rechnungen; Texte vergleicht `==` dort nach Inhalt. In den anderen Sprachen gilt deren eigene Schreibweise. Lässt sich eine Bedingung nicht prüfen, hält das Programm an und sagt, warum.
- Haltepunkte wandern beim Tippen mit und bleiben nach einem Neustart. **Debug: remove all breakpoints** entfernt alle.
- Änderst du den Code, während das Programm läuft, gilt das erst nach dem nächsten Start.
- Steht in den Variablen „compiled without debug information“, wurde die Klasse ohne Variablennamen übersetzt.
- Bei JavaScript führt „Aus der Methode heraus“ die Zeile des Aufrufs gleich zu Ende, der Pfeil steht dann eine Zeile tiefer. Delve hält bei „In die Methode hinein“ zuerst auf der Zeile mit `func`.
- Wie die anderen Sprachen angebunden sind: Gimbal spricht das Debug Adapter Protocol, dasselbe wie VS Code. Mit `-Dgimbal.dap.trace=true` steht jede Nachricht im Protokoll.
