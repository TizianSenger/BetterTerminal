package dev.gimbal.debug;

import dev.gimbal.debug.Backend.Stop;
import dev.gimbal.debug.DebugSession.Lines;
import dev.gimbal.debug.Values.Variable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Kotlin und Groovy mit dem Java-Debugger: Haltepunkt, Zeile und Variable wie bei Java. */
class JvmLanguagesTest {
    /** Wo die Werkzeuge beim Entwickeln liegen; installiert im PATH geht es ebenso. */
    private static final String TOOLS = Path.of(".cache/tools/kotlin/kotlinc/bin").toAbsolutePath() + File.pathSeparator
            + Path.of(".cache/tools/groovy-dist/groovy-4.0.9/bin").toAbsolutePath();

    @TempDir
    Path dir;
    private final BlockingQueue<Object> events = new LinkedBlockingQueue<>();
    private DebugSession session;
    private Process process;

    private final Backend.Listener listener = new Backend.Listener() {
        @Override public void connected() { events.add("connected"); }
        @Override public void stopped(Stop stop) { events.add(stop); }
        @Override public void resumed() { events.add("resumed"); }
        @Override public void ended(String reason) { events.add("ended " + reason); }
    };

    @AfterEach
    void cleanUp() throws Exception {
        System.clearProperty(JvmLanguages.EXTRA);
        if (session != null) session.stop();
        if (process != null) {
            process.destroyForcibly();
            process.waitFor(30, TimeUnit.SECONDS);
        }
    }

    private Stop stop() throws InterruptedException {
        Object e;
        do {
            e = events.poll(60, TimeUnit.SECONDS);
            assertNotNull(e, "keine Meldung vom Debugger");
        } while (!(e instanceof Stop));
        return (Stop) e;
    }

    private Stop debug(Path file, int line) throws Exception {
        System.setProperty(JvmLanguages.EXTRA, TOOLS);
        Assumptions.assumeTrue(JvmLanguages.tool(file.toString().endsWith(".kt") ? "kotlinc" : "groovyc", "NONE").isPresent(), "Werkzeug fehlt");
        JavaLaunch launch = JvmLanguages.launch(file, dir.resolve("classes"), dir);
        session = DebugSession.listen(listener, List.of(new Lines(Breakpoints.sourceOf(file), Map.of(line, ""))));
        Path arguments = dir.resolve("launch.args");
        launch.writeArguments(arguments, session.agent());
        process = new ProcessBuilder(launch.java().toString(), "@" + arguments).redirectErrorStream(true)
                .redirectOutput(dir.resolve("out.txt").toFile()).start();
        return stop();
    }

    @Test
    void stopsInKotlin() throws Exception {
        Path file = Files.createDirectories(dir.resolve("demo")).resolve("rechner.kt");
        Files.writeString(file, """
                package demo

                fun doppelt(x: Int): Int {
                    val ergebnis = x * 2
                    return ergebnis
                }

                fun main() {
                    println(doppelt(21))
                }
                """);
        assertEquals("demo.RechnerKt", JvmLanguages.mainClass(file, Files.readString(file)).orElseThrow());
        Stop s = debug(file, 5);
        assertEquals(5, s.frames().get(0).line());
        List<Variable> vars = session.variables(0).get(10, TimeUnit.SECONDS);
        assertTrue(vars.stream().anyMatch(v -> v.name().equals("ergebnis") && v.value().equals("42")), vars.toString());
    }

    @Test
    void stopsInGroovy() throws Exception {
        Path file = dir.resolve("gruss.groovy");
        Files.writeString(file, """
                def name = "Welt"
                def text = "Hallo " + name
                println text
                """);
        assertEquals("gruss", JvmLanguages.mainClass(file, Files.readString(file)).orElseThrow());
        Stop s = debug(file, 3);
        assertEquals(3, s.frames().get(0).line());
    }

    @Test
    void findsTheMainClass() throws Exception {
        assertTrue(JvmLanguages.mainClass(Path.of("leer.kt"), "fun hilfe() {}").isEmpty(), "ohne main nichts zu starten");
        assertEquals("app.Start", JvmLanguages.mainClass(Path.of("Start.groovy"), "package app\nclass Start {\n  static void main(String[] a) {}\n}").orElseThrow());
        assertEquals("Main_appKt", JvmLanguages.mainClass(Path.of("main-app.kt"), "fun main() {}").orElseThrow());
        assertEquals("demo/rechner.kt", Breakpoints.sourceOf(writeTemp("package demo\n")), "Paket ohne Semikolon");
    }

    private Path writeTemp(String text) throws Exception {
        return Files.writeString(Files.createDirectories(dir.resolve("q")).resolve("rechner.kt"), text);
    }
}
