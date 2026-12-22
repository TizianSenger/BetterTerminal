package dev.gimbal.debug;

import com.sun.jdi.ObjectReference;
import dev.gimbal.debug.DebugSession.Lines;
import dev.gimbal.debug.Backend.Step;
import dev.gimbal.debug.Backend.Stop;
import dev.gimbal.debug.Values.Variable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Debuggt echte, frisch uebersetzte Programme. */
class DebugSessionTest {
    private static final String SOURCE = """
            package demo;

            import java.util.*;

            public class Probe {
                enum Farbe { ROT }
                record Gast(String name, int alter) {}
                static int zaehler = 7;
                private final String feld = "innen";

                int rechne(int a) {
                    int b = a * 2;
                    return b + 1;
                }

                public static void main(String[] args) throws Exception {
                    List<Gast> gaeste = new ArrayList<>(List.of(new Gast("Ada", 36), new Gast("Li\\"nus", 54)));
                    Map<String, Integer> alter = new TreeMap<>(Map.of("Ada", 36));
                    int[] zahlen = {3, 4};
                    Farbe farbe = Farbe.ROT;
                    Integer box = 5;
                    String leer = null;
                    boolean an = true;
                    char zeichen = 'x';
                    float wenig = 1.5f;
                    double viel = 2.5;
                    Probe probe = new Probe();
                    int ergebnis = probe.rechne(20);
                    Runnable r = () -> {
                        int innen = 1;
                        System.out.println("innen " + innen);
                    };
                    r.run();
                    System.out.println("fertig " + ergebnis);
                    if (args.length > 0) Thread.sleep(60_000);
                    throw new IllegalStateException("absichtlich");
                }
            }
            """;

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
        if (session != null) session.stop();
        if (process != null) {
            process.destroyForcibly();
            process.waitFor(30, TimeUnit.SECONDS); // sonst haelt er den Ordner fest
        }
    }

    private static int line(String part) {
        return (int) SOURCE.substring(0, SOURCE.indexOf(part)).lines().count() + (SOURCE.charAt(SOURCE.indexOf(part) - 1) == '\n' ? 1 : 0);
    }

    private JavaLaunch launch() throws Exception {
        Path file = dir.resolve("Probe.java");
        Files.writeString(file, SOURCE);
        assertEquals("demo.Probe", JavaLaunch.mainClass(file, SOURCE).orElseThrow());
        Path classes = JavaLaunch.compile(file, dir.resolve("mit leer zeichen"));
        return new JavaLaunch(Path.of(System.getProperty("java.home"), "bin", "java"), List.of(classes.toString()), "demo.Probe", dir);
    }

    private void start(int... lines) throws Exception {
        JavaLaunch launch = launch();
        session = DebugSession.listen(listener, breakpoints(lines));
        Path arguments = dir.resolve("launch.args");
        launch.writeArguments(arguments, session.agent());
        process = new ProcessBuilder(launch.java().toString(), "@" + arguments).redirectErrorStream(true)
                .redirectOutput(dir.resolve("out.txt").toFile()).start();
        assertEquals("connected", next());
    }

    private static List<Lines> breakpoints(int... lines) {
        return List.of(new Lines("demo/Probe.java", java.util.Arrays.stream(lines).boxed().collect(java.util.stream.Collectors.toMap(l -> l, l -> ""))));
    }

    private Object next() throws InterruptedException {
        Object e = events.poll(30, TimeUnit.SECONDS);
        assertNotNull(e, "keine Meldung vom Debugger");
        return e;
    }

    private Stop stop() throws InterruptedException {
        Object e = next();
        while ("resumed".equals(e)) e = next();
        return assertInstanceOf(Stop.class, e);
    }

    private static String value(List<Variable> list, String name) {
        return list.stream().filter(v -> v.name().equals(name)).map(Variable::value).findFirst().orElseThrow(() -> new AssertionError(name + " fehlt in " + list));
    }

    private static Variable variable(List<Variable> list, String name) {
        return list.stream().filter(v -> v.name().equals(name)).findFirst().orElseThrow();
    }

    private String evaluate(String expression) throws Exception {
        return session.evaluate(0, expression).get(10, TimeUnit.SECONDS).map(Variable::value).orElse("-");
    }

    @Test
    void stopsShowsValuesAndSteps() throws Exception {
        start(line("int ergebnis"), line("int innen"));
        Stop s = stop();
        assertEquals("Breakpoint", s.reason());
        assertEquals("main", s.thread());
        assertEquals(line("int ergebnis"), s.frames().get(0).line());
        assertEquals("demo/Probe.java", s.frames().get(0).source());
        assertEquals("Probe.main", s.frames().get(0).name());

        List<Variable> v = session.variables(0).get(10, TimeUnit.SECONDS);
        assertEquals("ArrayList (2)", value(v, "gaeste"));
        assertEquals("int[2]", value(v, "zahlen"));
        assertEquals("ROT", value(v, "farbe"));
        assertEquals("5", value(v, "box"));
        assertEquals("null", value(v, "leer"));
        assertNull(variable(v, "box").handle(), "nichts zum Aufklappen");
        List<Variable> guests = session.children((ObjectReference) variable(v, "gaeste").handle()).get(10, TimeUnit.SECONDS);
        assertEquals(List.of("[0]", "[1]"), guests.stream().map(Variable::name).toList());
        List<Variable> guest = session.children((ObjectReference) guests.get(1).handle()).get(10, TimeUnit.SECONDS);
        assertEquals("\"Li\\\"nus\"", value(guest, "name"));
        List<Variable> map = session.children((ObjectReference) variable(v, "alter").handle()).get(10, TimeUnit.SECONDS);
        assertEquals("36", value(map, "[\"Ada\"]"));

        assertEquals("4", evaluate("zahlen[1]"));
        assertEquals("2", evaluate("zahlen.length"));
        assertEquals("2", evaluate("gaeste.size()"));
        assertEquals("7", evaluate("zaehler"));
        assertEquals("\"innen\"", evaluate("probe.feld"));
        for (String unknown : new String[]{"gibtsnicht", "zahlen[9]", "leer.x", "1 + 1", "probe.rechne(3)"}) assertEquals("-", evaluate(unknown), unknown);

        session.step(Step.INTO);
        s = stop();
        assertEquals("Probe.rechne", s.frames().get(0).name());
        assertEquals("20", value(session.variables(0).get(10, TimeUnit.SECONDS), "a"));
        assertTrue(value(session.variables(1).get(10, TimeUnit.SECONDS), "farbe").equals("ROT"), "der Aufrufer ist weiter lesbar");
        session.step(Step.OVER);
        s = stop();
        assertEquals(line("return b + 1"), s.frames().get(0).line());
        assertEquals("40", evaluate("b"));
        assertEquals("\"innen\"", evaluate("this.feld"));
        session.step(Step.OUT);
        s = stop();
        assertEquals("Probe.main", s.frames().get(0).name());

        session.resume();
        s = stop();
        assertEquals(line("int innen"), s.frames().get(0).line(), "auch in einem Lambda");
        session.resume();
        s = stop();
        assertEquals("IllegalStateException: absichtlich", s.reason(), "haelt an, bevor das Programm abstuerzt");
        session.resume();
        Object end = next();
        while ("resumed".equals(end)) end = next();
        assertEquals("ended ", end);
        assertTrue(process.waitFor(10, TimeUnit.SECONDS));
        assertTrue(Files.readString(dir.resolve("out.txt")).contains("fertig 41"));
    }

    @Test
    void stopsOnlyWhenTheConditionHolds() throws Exception {
        start(line("Farbe farbe"));
        stop();
        session.setBreakpoints(List.of(new Lines("demo/Probe.java", java.util.Map.of(
                line("int innen"), "1 == 2",
                line("return b"), "a == 19 || b > 100",
                line("Runnable r"), "ergebnis == 41 && leer == null && box == 5 && zahlen[1] == 4 && gaeste.size() == 2 && farbe.name() == \"ROT\" && an == true && zeichen == 'x' && wenig > 1 && viel == 2.5",
                line("System.out.println(\"fertig"), "gibtsNicht > 3"))));
        session.resume();
        Stop s = stop();
        assertEquals("Breakpoint", s.reason());
        assertEquals(line("Runnable r"), s.frames().get(0).line(), "die Zeile davor wurde uebersprungen");
        session.resume();
        s = stop();
        assertEquals(line("System.out.println(\"fertig"), s.frames().get(0).line());
        assertTrue(s.reason().contains("gibtsNicht"), "ein Tippfehler haelt an und sagt warum: " + s.reason());
    }

    @Test
    void breakpointsCanChangeWhileItRuns() throws Exception {
        start(line("Farbe farbe"));
        stop();
        session.setBreakpoints(breakpoints(line("System.out.println(\"fertig")));
        session.resume();
        assertEquals(line("System.out.println(\"fertig"), stop().frames().get(0).line());
        session.stop();
        Object end = next();
        while ("resumed".equals(end)) end = next();
        assertEquals("ended ", end);
        assertTrue(process.waitFor(10, TimeUnit.SECONDS));
        assertEquals(130, process.exitValue(), "gilt als abgebrochen, nicht als fehlgeschlagen");
    }

    @Test
    void attachesPausesAndLeavesTheProgramRunning() throws Exception {
        JavaLaunch launch = launch();
        process = new ProcessBuilder(launch.java().toString(), "-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=127.0.0.1:0",
                "-cp", launch.classpath().get(0), "demo.Probe", "warten").redirectErrorStream(true).start();
        var out = process.inputReader();
        String listening = out.readLine();
        int port = Integer.parseInt(listening.replaceAll(".*\\D(\\d+)\\s*$", "$1"));
        while (!out.readLine().startsWith("fertig")) Thread.onSpinWait();
        session = DebugSession.attach(listener, List.of(), "127.0.0.1", port);
        session.begin();
        assertEquals("connected", next());
        session.pause();
        Stop s = stop();
        assertEquals("Paused", s.reason());
        assertTrue(s.frames().stream().anyMatch(f -> "Probe.main".equals(f.name())), s.toString());
        session.stop();
        Object end = next();
        while ("resumed".equals(end)) end = next();
        assertEquals("ended ", end);
        assertFalse(process.waitFor(1, TimeUnit.SECONDS), "ein fremdes Programm laeuft weiter");
    }

    @Test
    void cancelledBeforeTheProgramStarts() throws Exception {
        session = DebugSession.listen(listener, List.of());
        session.stop();
        assertEquals("ended ", next());
    }

    @Test
    void breakpointsMoveWithTheText() throws Exception {
        Breakpoints b = new Breakpoints(dir.resolve("b.json"));
        Path f = dir.resolve("A.java");
        b.toggle(f, 3);
        b.toggle(f, 10);
        b.edited(f, 5, false, 0, 2); // zwei neue Zeilen nach Zeile 5
        assertEquals(Set.of(3, 12), b.of(f));
        b.edited(f, 3, true, 0, 1); // Enter am Anfang von Zeile 3 schiebt sie selbst
        assertEquals(Set.of(4, 13), b.of(f));
        b.edited(f, 4, false, 0, 1); // Enter mitten in Zeile 4 nicht
        assertEquals(Set.of(4, 14), b.of(f));
        b.edited(f, 10, true, 5, 0); // die Zeile mit dem zweiten ist weg
        assertEquals(Set.of(4, 10), b.of(f));
        for (int i = 0; i < 50 && !Files.exists(dir.resolve("b.json")); i++) Thread.sleep(20);
        Thread.sleep(200);
        assertEquals(Set.of(4, 10), new Breakpoints(dir.resolve("b.json")).of(f));
    }

    @Test
    void findsTheMainClass() {
        Path f = dir.resolve("Start.java");
        assertEquals("Start", JavaLaunch.mainClass(f, "class Hilfe {}\npublic final class Start {\n public static void main(String[] a) {}\n}").orElseThrow());
        assertEquals("Anders", JavaLaunch.mainClass(f, "class Anders { public static void main(String... a) {} }").orElseThrow());
        assertTrue(JavaLaunch.mainClass(f, "class Start { void main() {} }").isEmpty());
        assertEquals("\"C:\\\\a b\"", JavaLaunch.quoted("C:\\a b"));
    }
}
