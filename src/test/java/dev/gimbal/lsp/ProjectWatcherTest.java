package dev.gimbal.lsp;

import dev.gimbal.terminal.ShellRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ProjectWatcherTest {
    @Test
    void reportsEvenWhileAProgramKeepsWriting(@TempDir Path dir) throws Exception {
        assumeTrue(ShellRegistry.isWindows());
        Set<Path> seen = ConcurrentHashMap.newKeySet();
        ProjectWatcher watcher = ProjectWatcher.start(dir, changes -> seen.addAll(changes.keySet()));
        assertNotNull(watcher);
        try {
            Path wanted = Files.writeString(dir.resolve("Neu.java"), "class Neu {}");
            long end = System.nanoTime() + 8_000_000_000L;
            int i = 0;
            while (!seen.contains(wanted) && System.nanoTime() < end) {
                Files.writeString(dir.resolve("server.log"), "Zeile " + i++);
                Thread.sleep(100);
            }
            assertTrue(seen.contains(wanted), "ein Protokoll, das dauernd waechst, haelt die Meldung nicht auf");
        } finally {
            watcher.stop();
        }
    }
}
