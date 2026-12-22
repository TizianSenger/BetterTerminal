package dev.gimbal.debug;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/** Die Bruecke zur Pipe liest aus der Datei des Adapters, wohin sie sich verbinden soll, und wartet darauf. */
class PipeBridgeTest {
    @TempDir
    Path dir;

    @Test
    void waitsForThePipeName() throws Exception {
        Path session = dir.resolve("session.json");
        Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(300);
                Files.writeString(session, "{\"status\":\"star"); // halb geschrieben
                Thread.sleep(300);
                Files.writeString(session, "{\"status\":\"started\",\"debugServicePipeName\":\"\\\\\\\\.\\\\pipe\\\\PSES_x\"}");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertEquals("\\\\.\\pipe\\PSES_x", PipeBridge.pipeName(session, Duration.ofSeconds(10)));
    }

    @Test
    void reportsAFailedStartAndGivesUp() throws Exception {
        Path failed = Files.writeString(dir.resolve("failed.json"), "{\"status\":\"failed\",\"reason\":\"languageMode\"}");
        IOException e = assertThrows(IOException.class, () -> PipeBridge.pipeName(failed, Duration.ofSeconds(2)));
        assertTrue(e.getMessage().contains("languageMode"), e.getMessage());
        assertThrows(IOException.class, () -> PipeBridge.pipeName(dir.resolve("nie.json"), Duration.ofMillis(300)));
    }

    @Test
    void listensAtOnceAndEndsWithoutAPipe() throws Exception {
        PipeBridge b = PipeBridge.start(dir.resolve("nie.json"), Duration.ofMillis(500));
        assertTrue(b.port() > 0);
        try (java.net.Socket s = new java.net.Socket(java.net.InetAddress.getLoopbackAddress(), b.port())) {
            s.setSoTimeout(5000);
            assertEquals(-1, s.getInputStream().read(), "ohne Pipe macht die Bruecke wieder zu");
        }
    }

    @Test
    void powerShellQuotingAndQuit() {
        assertEquals("'C:\\it''s'", DapLaunch.psQuote("C:\\it's"));
        assertTrue(DapLaunch.debuggable(Path.of("skript.ps1")));
        assertTrue(DapLaunch.supports("powershell"));
    }
}
