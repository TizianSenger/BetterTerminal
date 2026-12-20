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
}
