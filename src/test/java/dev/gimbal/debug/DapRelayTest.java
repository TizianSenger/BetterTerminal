package dev.gimbal.debug;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Die Bruecke reicht Nachrichten unveraendert durch und schreibt die Ausgabe des Programms ins Terminal. */
class DapRelayTest {
    private static String frame(String json) {
        return "Content-Length: " + json.getBytes(StandardCharsets.UTF_8).length + "\r\n\r\n" + json;
    }

    @Test
    void forwardsEverythingAndPrintsProgramOutput() throws Exception {
        String stdout = "{\"type\":\"event\",\"event\":\"output\",\"body\":{\"category\":\"stdout\",\"output\":\"fertig 41 – ü\\r\\n\"}}";
        String stderr = "{\"type\":\"event\",\"event\":\"output\",\"body\":{\"category\":\"stderr\",\"output\":\"kaputt\\n\"}}";
        String console = "{\"type\":\"event\",\"event\":\"output\",\"body\":{\"category\":\"console\",\"output\":\"Loaded x.dll\\n\"}}";
        String response = "{\"type\":\"response\",\"command\":\"initialize\",\"success\":true}";
        String all = frame(response) + frame(stdout) + "\r\n" + frame(console) + frame(stderr) + frame("kein json");
        ByteArrayOutputStream toGimbal = new ByteArrayOutputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        DapRelay.pump(new ByteArrayInputStream(all.getBytes(StandardCharsets.UTF_8)), toGimbal,
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
        // Gimbal bekommt jede Nachricht, die Leerzeile dazwischen faellt weg
        assertEquals(frame(response) + frame(stdout) + frame(console) + frame(stderr) + frame("kein json"), toGimbal.toString(StandardCharsets.UTF_8));
        assertEquals("fertig 41 – ü\r\n", out.toString(StandardCharsets.UTF_8));
        assertEquals("kaputt\n", err.toString(StandardCharsets.UTF_8));
    }

    @Test
    void endsWhenNobodyConnects() throws Exception {
        // Ein Port, an dem niemand anklopft: Damit der Test nicht eine Minute wartet, gleich besetzt melden
        try (java.net.ServerSocket taken = new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            assertThrows(java.net.BindException.class, () -> DapRelay.run(taken.getLocalPort(), List.of("x"), System.out, System.err));
        }
    }

    @Test
    void relayCommandUsesTheSameJavaAndAShortClassPath() {
        List<String> c = CompiledLaunch.relay(4711, List.of("netcoredbg", "--interpreter=vscode"));
        assertTrue(c.get(0).startsWith(System.getProperty("java.home")), c.get(0));
        assertEquals("-cp", c.get(1));
        assertTrue(c.get(2).split(java.io.File.pathSeparator).length <= 4, "nur das Noetigste: " + c.get(2));
        assertEquals(List.of(DapRelay.class.getName(), "4711", "netcoredbg", "--interpreter=vscode"), c.subList(3, c.size()));
    }
    @Test
    void launchBecomesAttachToTheProgramTheRelayStarted() throws Exception {
        String launch = "{\"seq\":2,\"type\":\"request\",\"command\":\"launch\",\"arguments\":{\"program\":\"a.dll\",\"justMyCode\":false}}";
        var m = new com.fasterxml.jackson.databind.ObjectMapper().readTree(DapRelay.attachInstead(launch.getBytes(StandardCharsets.UTF_8), 4711));
        assertEquals("attach", m.path("command").asText());
        assertEquals(2, m.path("seq").asInt());
        assertEquals(4711, m.path("arguments").path("processId").asLong());
        assertFalse(m.path("arguments").path("justMyCode").asBoolean());
        assertFalse(m.path("arguments").has("program"));
        byte[] other = "{\"command\":\"threads\"}".getBytes(StandardCharsets.UTF_8);
        assertSame(other, DapRelay.attachInstead(other, 1));
        byte[] broken = "kein json".getBytes(StandardCharsets.UTF_8);
        assertSame(broken, DapRelay.attachInstead(broken, 1));

        // Von Gimbal zum Adapter: nur "launch" aendert sich
        ByteArrayOutputStream toAdapter = new ByteArrayOutputStream();
        DapRelay.forward(new ByteArrayInputStream((frame(launch) + frame("{\"command\":\"threads\"}")).getBytes(StandardCharsets.UTF_8)), toAdapter, 7);
        String sent = toAdapter.toString(StandardCharsets.UTF_8);
        assertTrue(sent.contains("\"command\":\"attach\"") && sent.contains("\"processId\":7") && sent.endsWith(frame("{\"command\":\"threads\"}")), sent);
    }

    @Test
    void theProgramStartsOnceTheBreakpointsAreSet(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        assertTrue(DapRelay.configured(frame0("{\"type\":\"response\",\"command\":\"configurationDone\",\"success\":true}")));
        assertFalse(DapRelay.configured(frame0("{\"type\":\"request\",\"command\":\"configurationDone\"}")));
        assertFalse(DapRelay.configured(frame0("kaputt")));

        // Ein Programm, das wartet, bis die Datei erscheint: so wie der Startup-Hook
        java.nio.file.Path go = dir.resolve("los");
        String jvm = java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process p = new ProcessBuilder(jvm, "-version").start(); // nur ein Prozess zum Beenden
        DapRelay.Held held = new DapRelay.Held(p, go);
        String done = "{\"type\":\"response\",\"command\":\"configurationDone\",\"success\":true}";
        DapRelay.pump(new ByteArrayInputStream(frame(done).getBytes(StandardCharsets.UTF_8)), new ByteArrayOutputStream(), System.out, System.err, held);
        assertTrue(java.nio.file.Files.exists(go), "losgelassen");
        held.end();
        assertFalse(java.nio.file.Files.exists(go));
        assertTrue(p.waitFor(10, java.util.concurrent.TimeUnit.SECONDS));
    }

    @Test
    void startsTheProgramWithTheHookAndTheGoFile(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        // Ein Java-Programm statt .NET: Es schreibt die beiden Umgebungsvariablen in eine Datei
        java.nio.file.Path probe = java.nio.file.Files.writeString(dir.resolve("Env.java"), """
                public class Env {
                    public static void main(String[] a) throws Exception {
                        java.nio.file.Files.writeString(java.nio.file.Path.of(a[0]),
                                System.getenv("DOTNET_STARTUP_HOOKS") + "|" + System.getenv("GIMBAL_DEBUG_GO"));
                    }
                }
                """);
        String jvm = java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java").toString();
        java.nio.file.Path seen = dir.resolve("env.txt");
        DapRelay.Held held = DapRelay.Held.start(dir.resolve("hook.dll"), List.of(jvm, probe.toString(), seen.toString()));
        assertTrue(held.process.waitFor(60, java.util.concurrent.TimeUnit.SECONDS));
        String[] env = java.nio.file.Files.readString(seen).split("\\|");
        assertTrue(env[0].startsWith(dir.resolve("hook.dll").toString()), env[0]);
        assertTrue(env[1].contains("gimbal-debug-") && !java.nio.file.Files.exists(java.nio.file.Path.of(env[1])), "noch nicht losgelassen: " + env[1]);
        held.release();
        assertTrue(java.nio.file.Files.exists(java.nio.file.Path.of(env[1])));
        held.end();
    }

    @Test
    void knowsTheTargetFramework(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path bin = java.nio.file.Files.createDirectories(dir.resolve("bin/Debug/net9.0"));
        assertEquals("net9.0", CompiledLaunch.tfmOf(bin.resolve("App.dll")), "ohne runtimeconfig: der Ordner");
        java.nio.file.Files.writeString(bin.resolve("App.runtimeconfig.json"), "{\"runtimeOptions\":{\"tfm\":\"net10.0\"}}");
        assertEquals("net10.0", CompiledLaunch.tfmOf(bin.resolve("App.dll")));
        assertEquals("net8.0", CompiledLaunch.tfmOf(dir.resolve("App.dll")), "nichts bekannt");
        List<String> c = CompiledLaunch.relay(1, List.of("hook.dll", "dotnet", "a.dll"), List.of("netcoredbg"));
        assertEquals(List.of("1", "--start", "hook.dll", "dotnet", "a.dll", "--", "netcoredbg"), c.subList(4, c.size()));
    }

    /** Der Startup-Hook baut sich mit dem .NET, das auch das Programm baut, und nur einmal. */
    @Test
    void buildsTheStartupHookOnce(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        var dotnet = CompiledLaunch.dotnetSdk();
        org.junit.jupiter.api.Assumptions.assumeTrue(dotnet.isPresent(), "dotnet mit SDK fehlt");
        java.nio.file.Path hook = CompiledLaunch.debugHook(dotnet.get(), "net10.0", dir);
        assertTrue(java.nio.file.Files.isRegularFile(hook));
        long built = java.nio.file.Files.getLastModifiedTime(hook).toMillis();
        assertEquals(hook, CompiledLaunch.debugHook(dotnet.get(), "net10.0", dir));
        assertEquals(built, java.nio.file.Files.getLastModifiedTime(hook).toMillis(), "nicht noch einmal gebaut");
    }

    private static byte[] frame0(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }
    @Test
    void readsItsCommandLine() {
        assertNull(DapRelay.parse(new String[]{"4711"}));
        assertNull(DapRelay.parse(new String[]{"port", "adapter"}));
        assertNull(DapRelay.parse(new String[]{"4711", "--start", "hook.dll", "--", }));
        assertNull(DapRelay.parse(new String[]{"4711", "--start", "hook.dll", "--", "adapter"}), "ohne Programm");
        var plain = DapRelay.parse(new String[]{"4711", "netcoredbg", "--interpreter=vscode"});
        assertEquals(4711, plain.port());
        assertNull(plain.program());
        assertEquals(List.of("netcoredbg", "--interpreter=vscode"), plain.adapter());
        var started = DapRelay.parse(new String[]{"1", "--start", "hook.dll", "dotnet", "a.dll", "--", "netcoredbg"});
        assertEquals(List.of("hook.dll", "dotnet", "a.dll"), started.program());
        assertEquals(List.of("netcoredbg"), started.adapter());
    }

    /** Die ganze Bruecke im selben Prozess: Gimbal verbindet sich, der Adapter antwortet, das Programm wartet auf "los". */
    @Test
    void relaysBetweenGimbalAndTheAdapter(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        String jvm = java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java").toString();
        List<String> adapter = List.of(jvm, "-cp", System.getProperty("java.class.path"), EchoAdapter.class.getName());
        java.nio.file.Path seen = dir.resolve("gestartet.txt");
        // Das "Programm": wartet wie der Startup-Hook auf die Datei aus GIMBAL_DEBUG_GO und vermerkt dann den Start
        java.nio.file.Path program = java.nio.file.Files.writeString(dir.resolve("Warte.java"), """
                public class Warte {
                    public static void main(String[] a) throws Exception {
                        java.nio.file.Path go = java.nio.file.Path.of(System.getenv("GIMBAL_DEBUG_GO"));
                        for (int i = 0; i < 600 && !java.nio.file.Files.exists(go); i++) Thread.sleep(50);
                        java.nio.file.Files.writeString(java.nio.file.Path.of(a[0]), "los");
                        Thread.sleep(60_000);
                    }
                }
                """);
        int port;
        try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
            port = s.getLocalPort();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        java.util.concurrent.CompletableFuture<Integer> exit = new java.util.concurrent.CompletableFuture<>();
        int p = port;
        Thread.ofPlatform().start(() -> {
            try {
                exit.complete(DapRelay.run(p, List.of(dir.resolve("hook.dll").toString(), jvm, program.toString(), seen.toString()), adapter,
                        new PrintStream(out, true, StandardCharsets.UTF_8), System.err));
            } catch (Exception e) {
                exit.completeExceptionally(e);
            }
        });
        java.net.Socket gimbal = null;
        for (int i = 0; i < 100 && gimbal == null; i++) {
            try {
                gimbal = new java.net.Socket(java.net.InetAddress.getLoopbackAddress(), port);
            } catch (java.io.IOException e) {
                Thread.sleep(50);
            }
        }
        assertNotNull(gimbal, "Bruecke lauscht");
        try (java.net.Socket g = gimbal) {
            var to = g.getOutputStream();
            var from = g.getInputStream();
            to.write(frame("{\"seq\":1,\"type\":\"request\",\"command\":\"launch\",\"arguments\":{\"program\":\"a.dll\"}}").getBytes(StandardCharsets.UTF_8));
            to.flush();
            var attach = new com.fasterxml.jackson.databind.ObjectMapper().readTree(DapRelay.read(from));
            assertEquals("attach", attach.path("command").asText(), "aus launch wurde attach");
            assertTrue(attach.path("body").path("processId").asLong() > 0);
            DapRelay.read(from); // die Ausgabe des Adapters
            assertFalse(java.nio.file.Files.exists(seen), "wartet noch");
            to.write(frame("{\"seq\":2,\"type\":\"request\",\"command\":\"configurationDone\"}").getBytes(StandardCharsets.UTF_8));
            to.flush();
            DapRelay.read(from);
            for (int i = 0; i < 200 && !java.nio.file.Files.exists(seen); i++) Thread.sleep(50);
            assertTrue(java.nio.file.Files.exists(seen), "nach configurationDone losgelassen");
            to.write(frame("{\"seq\":3,\"type\":\"request\",\"command\":\"disconnect\"}").getBytes(StandardCharsets.UTF_8));
            to.flush();
            DapRelay.read(from);
        }
        assertEquals(0, (int) exit.get(30, java.util.concurrent.TimeUnit.SECONDS));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("vom Adapter"), "Ausgabe im Terminal");

        // Ohne --start: unveraendert durchgereicht
        int q;
        try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
            q = s.getLocalPort();
        }
        java.util.concurrent.CompletableFuture<Integer> plain = new java.util.concurrent.CompletableFuture<>();
        Thread.ofPlatform().start(() -> {
            try {
                plain.complete(DapRelay.run(q, adapter, new PrintStream(new ByteArrayOutputStream()), System.err));
            } catch (Exception e) {
                plain.completeExceptionally(e);
            }
        });
        java.net.Socket second = null;
        for (int i = 0; i < 100 && second == null; i++) {
            try {
                second = new java.net.Socket(java.net.InetAddress.getLoopbackAddress(), q);
            } catch (java.io.IOException e) {
                Thread.sleep(50);
            }
        }
        try (java.net.Socket g = second) {
            g.getOutputStream().write(frame("{\"seq\":1,\"type\":\"request\",\"command\":\"launch\",\"arguments\":{}}").getBytes(StandardCharsets.UTF_8));
            g.getOutputStream().flush();
            assertEquals("launch", new com.fasterxml.jackson.databind.ObjectMapper().readTree(DapRelay.read(g.getInputStream())).path("command").asText());
        }
        plain.get(30, java.util.concurrent.TimeUnit.SECONDS);
    }
}
