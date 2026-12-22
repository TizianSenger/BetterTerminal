package dev.gimbal;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.logging.FileHandler;
import java.util.logging.Handler;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** Der Startpunkt: ein zweiter Start mit demselben Profil zeigt nur das laufende Gimbal; das Protokoll geht in eine Datei. */
class LauncherTest {
    @TempDir
    Path dir;
    private final String before = System.getProperty("gimbal.home");

    @AfterEach
    void restore() {
        if (before == null) System.clearProperty("gimbal.home");
        else System.setProperty("gimbal.home", before);
    }

    @Test
    void secondStartWithTheSameProfileStopsAtOnce() throws Exception {
        System.setProperty("gimbal.home", dir.toString());
        Files.createDirectories(dir);
        SingleInstance running = SingleInstance.claim(dir, Duration.ofSeconds(1)).orElseThrow();
        running.ready(Runnable::run);
        PrintStream out = System.out;
        ByteArrayOutputStream printed = new ByteArrayOutputStream();
        System.setOut(new PrintStream(printed, true, StandardCharsets.UTF_8));
        try {
            Launcher.main(new String[0]); // kehrt sofort zurueck, statt eine zweite App zu starten
        } finally {
            System.setOut(out);
            running.release();
        }
        assertTrue(printed.toString(StandardCharsets.UTF_8).contains("Gimbal is already running"), printed.toString(StandardCharsets.UTF_8));
    }

    @Test
    void logsIntoAFileInTheProfile() throws Exception {
        System.setProperty("gimbal.home", dir.resolve("profil%1").toString());
        Logger root = Logger.getLogger("");
        Handler[] old = root.getHandlers();
        Method log = Launcher.class.getDeclaredMethod("logToFile");
        log.setAccessible(true);
        log.invoke(null);
        Handler added = Arrays.stream(root.getHandlers()).filter(h -> Arrays.stream(old).noneMatch(o -> o == h)).findFirst().orElseThrow();
        try {
            assertInstanceOf(FileHandler.class, added);
            Logger.getLogger("launcher.test").warning("Probe");
            added.flush();
            try (var files = Files.list(dir.resolve("profil%1").resolve("logs"))) {
                assertTrue(files.anyMatch(f -> f.getFileName().toString().startsWith("gimbal-")));
            }
        } finally {
            root.removeHandler(added);
            added.close();
        }
    }

    @Test
    void anUnusableLogFolderOnlyWarns() throws Exception {
        Path blocked = Files.writeString(dir.resolve("datei"), "kein Ordner");
        System.setProperty("gimbal.home", blocked.toString());
        Logger root = Logger.getLogger("");
        int handlers = root.getHandlers().length;
        Method log = Launcher.class.getDeclaredMethod("logToFile");
        log.setAccessible(true);
        log.invoke(null);
        assertEquals(handlers, root.getHandlers().length);
    }
}
