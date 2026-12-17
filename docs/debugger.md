# Debugger

![Angehaltenes Programm mit Aufrufen und Variablen](bilder/debugger.png)

Mit dem Debugger hältst du ein Java-Programm an einer Zeile an und siehst dir an, was in den Variablen steht. Er ist dabei, es muss nichts installiert werden. Andere Sprachen kann er bisher nicht.

## In drei Schritten

1. Klicke links neben eine Zeilennummer oder drücke `F9`. Ein roter Punkt erscheint, das ist ein Haltepunkt.
2. Drücke `Shift+F9` oder oben rechts auf **Debug**. Das Programm startet in einem Terminal, dort siehst du auch seine Ausgabe.
3. Am Haltepunkt bleibt es stehen. Die Zeile ist hervorgehoben, unten stehen links die Aufrufe und rechts die Variablen.

| Aktion | Kürzel |
|---|---|
| Haltepunkt setzen oder entfernen | `F9` |
| Starten | `Shift+F9` |
| Weiterlaufen | `F5` oder `Ctrl+F8` |
| Zur nächsten Zeile | `F10` |
| In die Methode hinein | `F11` |
| Aus der Methode heraus | `Shift+F11` |
| Beenden | `Shift+F5` |

## Werte ansehen

- Fahre mit der Maus über einen Namen im Code, dann erscheint sein Wert.
- Listen, Maps und Objekte lassen sich in der Leiste unten aufklappen.
- Rechts oben in der Leiste gibst du Ausdrücke wie `gast.name`, `zahlen[2]` oder `liste.size()` ein. Rechnen und Aufrufe mit Parametern gehen nicht.
- Ein Klick auf einen Aufruf links zeigt dessen Stelle und Variablen.

Bei einer Ausnahme, die niemand abfängt, hält Gimbal an, bevor das Programm endet.

## Was gestartet wird

Hat die offene Datei eine `main`-Methode, startet sie. Sonst das zuletzt gestartete Programm oder das einzige im Projekt; gibt es mehrere, fragt Gimbal.

- **Einzelne Datei** ohne Projekt: Gimbal übersetzt sie selbst.
- **Maven und Gradle:** Übersetzen und Klassenpfad übernimmt der Java-Sprachserver. Dafür muss dem Projekt vertraut sein, siehe [Sprachen](sprachen.md).

## An ein laufendes Programm anhängen

Für alles, was Gimbal nicht selbst startet, etwa Tests mit Maven oder ein Server:

1. Das Programm mit offener Debug-Schnittstelle starten. Für Maven-Tests ist das `mvn test -Dmaven.surefire.debug`, es wartet dann auf Port 5005. Sonst gehört `-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=5005` hinter `java`.
2. Mit `Ctrl+Shift+P` den Befehl **Debug: attach to a running program** wählen und den Port eingeben.

**Stop** trennt hier nur die Verbindung, das Programm läuft weiter.

## Gut zu wissen

- Haltepunkte wandern beim Tippen mit und bleiben nach einem Neustart. **Debug: remove all breakpoints** entfernt alle.
- Änderst du den Code, während das Programm läuft, gilt das erst nach dem nächsten Start.
- Steht in den Variablen „compiled without debug information“, wurde die Klasse ohne Variablennamen übersetzt.
