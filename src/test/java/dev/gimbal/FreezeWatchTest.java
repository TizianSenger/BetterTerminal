package dev.gimbal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/** Haengt das Fenster, steht danach im Protokoll, woran. */
class FreezeWatchTest {
    @TempDir
    Path logs;

    static void stuck() throws InterruptedException {
        Thread.sleep(FreezeWatch.FREEZE_MS + 1_500);
    }

    @Test
    void writesWhereTheWindowHung() throws Exception {
        Fx.start();
        List<String> said = new CopyOnWriteArrayList<>();
        FreezeWatch watch = new FreezeWatch(logs, () -> List.of("12:00:00  opened file Demo.java"), said::add);
        watch.start();
        try {
            Thread.sleep(1_500);
            Fx.run(FreezeWatchTest::stuck); // haelt den JavaFX-Thread an, wie ein Fehler in Gimbal
            long end = System.nanoTime() + 5_000_000_000L;
            while (said.isEmpty() && System.nanoTime() < end) Thread.sleep(100);
            assertEquals(1, said.size(), "eine Meldung nach dem Haenger");
            assertTrue(said.get(0).startsWith("The window was frozen for "), said.get(0));
            List<Path> reports;
            try (var s = Files.list(logs)) {
                reports = s.filter(p -> p.getFileName().toString().startsWith("freeze-")).toList();
            }
            assertEquals(1, reports.size());
            String text = Files.readString(reports.get(0));
            assertTrue(text.startsWith("Gimbal: window not responding"), text);
            assertTrue(text.indexOf("JavaFX Application Thread") < text.indexOf("gimbal-freeze-watch"), "der JavaFX-Thread steht vorn");
            assertTrue(text.contains("Last actions:\n12:00:00  opened file Demo.java"), "zeigt, was davor geschah");
            assertTrue(text.contains("FreezeWatchTest.stuck"), "zeigt, wo es haengt");
        } finally {
            watch.stop();
        }
    }
}
