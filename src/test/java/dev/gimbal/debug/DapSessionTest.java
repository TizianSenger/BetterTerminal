package dev.gimbal.debug;

import dev.gimbal.core.Bundle;
import dev.gimbal.debug.Backend.Step;
import dev.gimbal.debug.Backend.Stop;
import dev.gimbal.debug.Values.Variable;
import dev.gimbal.core.PathUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Debuggt echte Programme ueber die mitgelieferten Adapter. Ohne .cache/bundle (scripts/fetch-bundle.ps1) uebersprungen. */
class DapSessionTest {
    private static final String PYTHON = """
            import sys

            def rechne(a):
                b = a * 2
                return b + 1

            gaeste = ["Ada", "Linus"]
            alter = {"Ada": 36}
            ergebnis = rechne(20)
            print("fertig", ergebnis)
            if len(sys.argv) > 1:
                import time
                while True:
                    time.sleep(0.05)
            raise ValueError("absichtlich")
            """;

    private static final String SCRIPT = """
            function rechne(a) {
              const b = a * 2;
              return b + 1;
            }

            const gaeste = ["Ada", "Linus"];
            const alter = { Ada: 36 };
            const ergebnis = rechne(20);
            console.log("fertig", ergebnis);
            if (process.argv.length > 2) setTimeout(() => {}, 60000);
            else throw new Error("absichtlich");
            """;

    private static final String GO = """
            package main

            import (
            	"errors"
            	"fmt"
            	"os"
            	"time"
            )

            func rechne(a int) int {
            	var b = a * 2
            	return b + 1
            }

            func main() {
            	gaeste := []string{"Ada", "Linus"}
            	alter := map[string]int{"Ada": 36}
            	var ergebnis = rechne(20)
            	fmt.Println("fertig", ergebnis, len(alter), len(gaeste))
            	if len(os.Args) > 1 {
            		for {
            			time.Sleep(50 * time.Millisecond)
            		}
            	}
            	panic(errors.New("absichtlich"))
            }
            """;

    /** Der Zugriff auf NULL haelt das Programm an wie eine Ausnahme. */
    private static final String C = """
            #include <stdio.h>
            #include <string.h>
            #ifdef _WIN32
            #include <windows.h>
            #define warte() Sleep(50)
            #else
            #include <unistd.h>
            #define warte() usleep(50000)
            #endif

            int rechne(int a) {
                int b = a * 2;
                return b + 1;
            }

            int main(int argc, char **argv) {
                const char *gaeste[] = {"Ada", "Linus"};
                int alter[] = {36};
                int ergebnis = rechne(20);
                printf("fertig %d %d\\n", ergebnis, alter[0]);
                fflush(stdout);
                if (argc > 1) for (;;) warte();
                volatile int *nichts = 0;
                *nichts = 1; /* absichtlich */
                return 0;
            }
            """;

    private static final String CSHARP = """
            using System;
            using System.Collections.Generic;
            using System.Threading;

            class Probe {
                static int rechne(int a) {
                    int b = a * 2;
                    return b + 1;
                }

                static void Main(string[] args) {
                    var gaeste = new List<string> { "Ada", "Linus" };
                    var alter = new Dictionary<string, int> { ["Ada"] = 36 };
                    int ergebnis = rechne(20);
                    Console.WriteLine("fertig " + ergebnis + " " + alter.Count);
                    if (args.Length > 0) while (true) Thread.Sleep(50);
                    throw new InvalidOperationException("absichtlich");
                }
            }
            """;

    private static final String RUST = """
            fn rechne(a: i32) -> i32 {
                let b = a * 2;
                return b + 1;
            }

            fn main() {
                let gaeste = vec!["Ada", "Linus"];
                let alter = [36];
                let ergebnis = rechne(20);
                println!("fertig {} {} {}", ergebnis, alter[0], gaeste.len());
                if std::env::args().count() > 1 {
                    loop { std::thread::sleep(std::time::Duration::from_millis(50)); }
                }
                panic!("absichtlich");
            }
            """;

    /** Dasselbe mit Typen; Node entfernt sie selbst, die Zeilen bleiben gleich. */
    private static final String TYPED = SCRIPT.replace("rechne(a)", "rechne(a: number): number").replace("const alter =", "const alter: Record<string, number> =");

    /** Nicht im Temp-Ordner: Liegt dort eine kaputte package.json, scheitert jedes Node-Programm darunter. */
    private Path dir;
    private final BlockingQueue<Object> events = new LinkedBlockingQueue<>();
    private DapSession session;
    private Process process;

    private final Backend.Listener listener = new Backend.Listener() {
        @Override public void connected() { events.add("connected"); }
        @Override public void stopped(Stop stop) { events.add(stop); }
        @Override public void resumed() { events.add("resumed"); }
        @Override public void ended(String reason) { events.add("ended " + reason); }
    };

    @BeforeEach
    void folder() throws Exception {
        dir = Files.createDirectories(Path.of("target", "dap-test", java.util.UUID.randomUUID().toString())).toAbsolutePath();
    }

    @AfterEach
    void cleanUp() throws Exception {
        if (session != null) {
            session.stop();
            // Erst wenn die Sitzung zu ist, ist auch der Adapter weg, der den Ordner sonst festhaelt
            for (Object e = events.poll(10, TimeUnit.SECONDS); e != null && !(e instanceof String t && t.startsWith("ended")); ) e = events.poll(10, TimeUnit.SECONDS);
        }
        if (process != null) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
        }
        PathUtil.deleteTree(dir);
    }

    private static int line(String source, String part) {
        return (int) source.substring(0, source.indexOf(part)).chars().filter(c -> c == '\n').count() + 1;
    }

    /** Startet das Programm wie im Terminal und verbindet sich. */
    private DapLaunch start(String name, String source, String... marks) throws Exception {
        return start(name, source, java.util.Arrays.stream(marks).collect(java.util.stream.Collectors.toMap(m -> m, m -> "")));
    }

    /** @param conditions Stelle und Bedingung */
    private DapLaunch start(String name, String source, Map<String, String> conditions) throws Exception {
        Path file = dir.resolve(name);
        Files.writeString(file, source);
        DapLaunch launch;
        try {
            launch = DapLaunch.forFile(file);
        } catch (DapLaunch.Missing e) {
            assumeTrue(false, e.getMessage());
            throw e;
        }
        Map<Integer, String> lines = new java.util.HashMap<>();
        conditions.forEach((m, condition) -> lines.put(line(source, m), condition));
        process = new ProcessBuilder(launch.program()).directory(launch.directory().toFile()).redirectErrorStream(true)
                .redirectOutput(dir.resolve("out.txt").toFile()).start();
        session = DapSession.connect(launch, listener, Map.of(file, lines), process::isAlive);
        session.begin();
        assertEquals("connected", next(), () -> "Ausgabe: " + output());
        return launch;
    }

    private Object next() throws InterruptedException {
        Object e = events.poll(30, TimeUnit.SECONDS);
        assertNotNull(e, "keine Meldung vom Debugger; Ausgabe: " + output());
        return e;
    }

    private String output() {
        try {
            return Files.readString(dir.resolve("out.txt"));
        } catch (Exception e) {
            return "-";
        }
    }

    private Stop stop() throws InterruptedException {
        Object e = next();
        while ("resumed".equals(e)) e = next();
        return assertInstanceOf(Stop.class, e, "statt anzuhalten: " + e + "; Ausgabe: " + output());
    }

    private static Variable variable(List<Variable> list, String name) {
        return list.stream().filter(v -> v.name().equals(name)).findFirst().orElseThrow(() -> new AssertionError(name + " fehlt in " + list));
    }

    private String evaluate(String expression) throws Exception {
        return session.evaluate(0, expression).get(10, TimeUnit.SECONDS).map(Variable::value).orElse("-");
    }

    /** Gemeinsamer Ablauf: anhalten, Werte, Schritte, Haltepunkt entfernen, Ausnahme, Ende. */
    private void drive(String name, String source, String number, String lengthOfGuests) throws Exception {
        drive(name, source, number, lengthOfGuests, "absichtlich");
    }

    /** @param crash steht im Grund des letzten Halts; null = ein Absturz ohne eigenen Text, etwa ein Zugriff auf NULL */
    private void drive(String name, String source, String number, String lengthOfGuests, String crash) throws Exception {
        start(name, source, "b = a * 2", "ergebnis = rechne");
        Path file = dir.resolve(name).toRealPath();

        Stop s = stop();
        assertEquals("Breakpoint", s.reason());
        assertEquals(line(source, "ergebnis = rechne"), s.frames().get(0).line());
        assertEquals(file, Path.of(s.frames().get(0).source()).toRealPath());
        List<Variable> v = session.variables(0).get(10, TimeUnit.SECONDS);
        Variable guests = variable(v, "gaeste");
        assertNotNull(guests.handle(), "Liste laesst sich aufklappen: " + guests);
        List<Variable> inner = new java.util.ArrayList<>(session.expand(guests).get(10, TimeUnit.SECONDS));
        // netcoredbg zeigt eine List mit ihrem Innenleben, die Eintraege stehen eine Ebene tiefer in _items
        for (Variable x : List.copyOf(inner)) if (x.handle() != null && x.name().startsWith("_items")) inner.addAll(session.expand(x).get(10, TimeUnit.SECONDS));
        assertTrue(inner.stream().anyMatch(x -> x.value().contains("Linus")), "Inhalt: " + inner);
        if (lengthOfGuests != null) assertEquals("2", evaluate(lengthOfGuests), "Ausdruck");

        session.step(Step.INTO);
        s = stop();
        // Auf der Zeile liegt auch ein Haltepunkt; manche Adapter melden dann den
        assertTrue(Set.of(Stop.STEP, "Breakpoint").contains(s.reason()), s.reason());
        // Delve haelt zuerst auf der Zeile mit "func"
        if (s.frames().get(0).line() == line(source, "b = a * 2") - 1) {
            session.step(Step.OVER);
            s = stop();
        }
        assertEquals(line(source, "b = a * 2"), s.frames().get(0).line(), "in rechne hinein");
        assertEquals("20", variable(session.variables(0).get(10, TimeUnit.SECONDS), "a").value());

        session.step(Step.OVER);
        s = stop();
        assertEquals(line(source, "return b + 1"), s.frames().get(0).line());
        assertEquals(number, evaluate("b + 1"));
        assertTrue(s.frames().size() >= 2, "Aufrufer steht darunter: " + s.frames());
        assertEquals(line(source, "ergebnis = rechne"), s.frames().get(1).line());
        assertNotNull(variable(session.variables(1).get(10, TimeUnit.SECONDS), "gaeste"), "Variablen des Aufrufers");

        session.step(Step.OUT);
        s = stop();
        // Python bleibt in der Zeile des Aufrufs, Node schliesst die Zuweisung gleich ab
        int back = s.frames().get(0).line() - line(source, "ergebnis = rechne");
        assertTrue(back == 0 || back == 1, "zurueck beim Aufrufer: " + s.frames().get(0));

        session.updateBreakpoints(Map.of(file, Map.of()));
        session.resume();
        s = stop();
        // Delve liest den Wert eines panic nicht bei jeder Go-Version; dann steht dort nur "panic"
        assertTrue(crash == null || s.reason().contains(crash) || (source == GO || source == RUST) && "panic".equals(s.reason()), "Ausnahme, die niemand faengt: " + s.reason());
        assertTrue(s.frames().stream().anyMatch(f -> f.line() == line(source, "absichtlich")), "Stelle im eigenen Code: " + s.frames());
        // Ein Absturz in nativem Code laesst sich unter Windows nicht fortsetzen; Weiterlaufen beendet das Programm
        if (source == C && dev.gimbal.terminal.ShellRegistry.isWindows()) assertTrue(s.reason().endsWith(DapSession.FATAL_HINT), s.reason());
        session.resume();
        Object e = next();
        while ("resumed".equals(e)) e = next();
        assertEquals("ended ", e);
    }

    @Test
    void python() throws Exception {
        assumeTrue(Bundle.resolve("debug", "debugpy").isPresent(), "debugpy fehlt");
        drive("probe.py", PYTHON, "41", "len(gaeste)");
    }

    @Test
    void pythonStopsOnlyWhenTheConditionHolds() throws Exception {
        start("bedingt.py", PYTHON, Map.of("return b + 1", "a == 19", "print(\"fertig\"", "ergebnis == 41"));
        assertEquals(line(PYTHON, "print(\"fertig\""), stop().frames().get(0).line());
    }

    @Test
    void javaScript() throws Exception {
        assumeTrue(Bundle.resolve("debug", "js-debug").isPresent(), "js-debug fehlt");
        drive("probe.js", SCRIPT, "41", "gaeste.length");
    }

    @Test
    void typeScript() throws Exception {
        assumeTrue(Bundle.resolve("debug", "js-debug").isPresent(), "js-debug fehlt");
        drive("probe.ts", TYPED, "41", "gaeste.length");
    }

    @Test
    void go() throws Exception {
        assumeTrue(DapLaunch.delve().isPresent(), "Delve fehlt; scripts/sprach-werkzeuge.sh und scripts/test-alle-sprachen.sh");
        drive("probe.go", GO, "41", "len(gaeste)");
    }

    @Test
    void c() throws Exception {
        drive("probe.c", C, "41", "sizeof(gaeste) / sizeof(gaeste[0])", null);
    }

    /** Dasselbe als CMake-Projekt: Gimbal baut es selbst und debuggt das Programm, zu dem die Datei gehoert. */
    @Test
    void cmakeProject() throws Exception {
        assumeTrue(dev.gimbal.terminal.ShellRegistry.findOnPath(dev.gimbal.terminal.ShellRegistry.isWindows() ? "cmake.exe" : "cmake").isPresent(), "CMake fehlt");
        Files.writeString(dir.resolve("CMakeLists.txt"), "cmake_minimum_required(VERSION 3.16)\nproject(probe C)\nadd_executable(probe probe.c)\n");
        drive("probe.c", C, "41", "sizeof(gaeste) / sizeof(gaeste[0])", null);
    }

    @Test
    void cSharp() throws Exception {
        drive("Probe.cs", CSHARP, "41", "gaeste.Count");
        // Ueber die Bruecke: Was das Programm ausgibt, steht trotzdem im Terminal
        assertTrue(output().contains("fertig 41"), "Ausgabe im Terminal: " + output());
    }

    /** Console.ReadLine liest, was im Terminal getippt wird, obwohl stdin von netcoredbg die Nachrichten traegt. */
    @Test
    void cSharpReadsWhatIsTypedInTheTerminal() throws Exception {
        String source = """
                using System;

                class Frage {
                    static void Main() {
                        Console.WriteLine("Name?");
                        string name = Console.ReadLine();
                        int laenge = name.Length;
                        Console.WriteLine("Hallo " + name + " " + laenge);
                    }
                }
                """;
        start("Frage.cs", source, "int laenge");
        Thread.sleep(1500);
        assertTrue(output().contains("Name?"), "Frage im Terminal: " + output());
        process.getOutputStream().write("Ada\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        process.getOutputStream().flush();
        Stop s = stop();
        assertEquals(line(source, "int laenge"), s.frames().get(0).line());
        assertEquals("\"Ada\"", variable(session.variables(0).get(10, TimeUnit.SECONDS), "name").value());
        session.resume();
        Object e = next();
        while ("resumed".equals(e)) e = next();
        assertEquals("ended ", e);
        assertTrue(output().contains("Hallo Ada 3"), output());
    }

    /** PowerShell ueber die PowerShell Editor Services: halten, hineinschreiten, Ausdruck, Fehler, Ende; Ausgabe im Terminal. */
    @Test
    void powerShell() throws Exception {
        assumeTrue(Bundle.resolve("debug", "pses").isPresent(), "PowerShell Editor Services fehlen");
        String source = """
                function Rechne($a) {
                    $b = $a * 2
                    return $b + 1
                }

                $gaeste = @("Ada", "Linus")
                $ergebnis = Rechne 20
                Write-Output "fertig $ergebnis $($gaeste.Count)"
                throw "absichtlich"
                """;
        start("probe.ps1", source, "$ergebnis = Rechne", "$b = $a * 2");
        Stop s = stop();
        assertEquals(line(source, "$ergebnis = Rechne"), s.frames().get(0).line(), "erster Halt: " + s.frames());
        assertEquals("2", evaluate("$gaeste.Count"));
        session.step(Step.INTO);
        s = stop();
        // PowerShell haelt beim Eintritt zuerst auf der Zeile mit "function"
        for (int i = 0; i < 3 && s.frames().get(0).line() == line(source, "function Rechne"); i++) {
            session.step(Step.OVER);
            s = stop();
        }
        assertEquals(line(source, "$b = $a * 2"), s.frames().get(0).line(), "in der Funktion: " + s.frames() + " " + s.reason());
        assertEquals("20", evaluate("$a"));
        session.updateBreakpoints(Map.of(dir.resolve("probe.ps1"), Map.of()));
        session.resume();
        Object e = next();
        while (e instanceof Stop || "resumed".equals(e)) {
            if (e instanceof Stop) session.resume(); // ein Halt am Fehler, je nach Version
            e = next();
        }
        assertEquals("ended ", e);
        assertTrue(output().contains("fertig 41 2"), "Ausgabe in der Konsole: " + output());
    }

    @Test
    void rust() throws Exception {
        drive("probe.rs", RUST, "41", null, "panic");
    }

    @Test
    void compileErrorsAreShown() throws Exception {
        Path file = dir.resolve("kaputt.c");
        Files.writeString(file, "int main(void) { return nichts; }\n");
        try {
            DapLaunch.forFile(file);
            fail("kaputtes Programm uebersetzt");
        } catch (DapLaunch.Missing e) {
            assumeTrue(false, e.getMessage());
        } catch (java.io.IOException e) {
            assertTrue(e.getMessage().startsWith("The program did not compile"), e.getMessage());
            assertTrue(e.getMessage().contains("nichts"), "Meldung des Compilers: " + e.getMessage());
        }
    }

    @Test
    void pauseAndStopEndTheProgram() throws Exception {
        assumeTrue(Bundle.resolve("debug", "debugpy").isPresent(), "debugpy fehlt");
        Path file = dir.resolve("warten.py");
        Files.writeString(file, PYTHON);
        DapLaunch launch = DapLaunch.forFile(file);
        List<String> program = new java.util.ArrayList<>(launch.program());
        program.add("warte");
        process = new ProcessBuilder(program).directory(dir.toFile()).redirectErrorStream(true).redirectOutput(dir.resolve("out.txt").toFile()).start();
        session = DapSession.connect(launch, listener, Map.of(), process::isAlive);
        session.begin();
        assertEquals("connected", next(), () -> "Ausgabe: " + output());
        Thread.sleep(500);
        session.pause();
        Stop s = stop();
        assertEquals("Paused", s.reason());
        session.stop();
        Object e = next();
        while (!(e instanceof String text && text.startsWith("ended"))) e = next();
        assertTrue(process.waitFor(10, TimeUnit.SECONDS), "Programm ist beendet");
    }
}
