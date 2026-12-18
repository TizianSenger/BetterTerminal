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
        Path file = dir.resolve(name);
        Files.writeString(file, source);
        DapLaunch launch;
        try {
            launch = DapLaunch.forFile(file);
        } catch (DapLaunch.Missing e) {
            assumeTrue(false, e.getMessage());
            throw e;
        }
        Set<Integer> lines = new java.util.HashSet<>();
        for (String m : marks) lines.add(line(source, m));
        process = new ProcessBuilder(launch.program()).directory(launch.directory().toFile()).redirectErrorStream(true)
                .redirectOutput(dir.resolve("out.txt").toFile()).start();
        session = DapSession.connect(launch, listener, Map.of(file, lines), process::isAlive);
        session.begin();
        assertEquals("connected", next());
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
        start(name, source, "b = a * 2", "ergebnis = rechne");
        Path file = dir.resolve(name).toRealPath();

        Stop s = stop();
        assertEquals("Breakpoint", s.reason());
        assertEquals(line(source, "ergebnis = rechne"), s.frames().get(0).line());
        assertEquals(file, Path.of(s.frames().get(0).source()).toRealPath());
        List<Variable> v = session.variables(0).get(10, TimeUnit.SECONDS);
        Variable guests = variable(v, "gaeste");
        assertNotNull(guests.handle(), "Liste laesst sich aufklappen: " + guests);
        List<Variable> inner = session.expand(guests).get(10, TimeUnit.SECONDS);
        assertTrue(inner.stream().anyMatch(x -> x.value().contains("Linus")), "Inhalt: " + inner);
        assertEquals("2", evaluate(lengthOfGuests), "Ausdruck");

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

        session.updateBreakpoints(Map.of(file, Set.of()));
        session.resume();
        s = stop();
        // Delve liest den Wert eines panic nicht bei jeder Go-Version; dann steht dort nur "panic"
        assertTrue(s.reason().contains("absichtlich") || source == GO && "panic".equals(s.reason()), "Ausnahme, die niemand faengt: " + s.reason());
        assertTrue(s.frames().stream().anyMatch(f -> f.line() == line(source, "absichtlich")), "Stelle im eigenen Code: " + s.frames());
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
        assertEquals("connected", next());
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
