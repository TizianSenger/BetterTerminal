package dev.gimbal;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Der Debugger an den Raendern: an einen Port andocken (Unsinn, niemand da, ein echtes Java-Programm), zweimal starten,
 * mehrere Programme zur Wahl und keins.
 */
class DebuggerEdgesTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":6}");
    }

    @AfterAll
    static void stop() throws Exception {
        Fx.run(() -> app.app.debug.stop());
        app.close();
    }

    private static String toasts() {
        return TestApp.text(app.window.lookup(".toast-layer"));
    }

    private static int freePort() throws Exception {
        try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    @Test
    void attachToAPort() throws Exception {
        app.reset();
        app.answering(() -> app.app.commands.run("debug.attach"), "abc", true);
        Fx.await("kein Port", 5, () -> toasts().contains("“abc” is not a port"));
        app.answering(() -> app.app.commands.run("debug.attach"), "99999", true);
        Fx.await("zu gross", 5, () -> toasts().contains("“99999” is not a port"));
        app.answering(() -> app.app.commands.run("debug.attach"), null, false); // abgebrochen
        int nobody = freePort();
        app.answering(() -> app.app.commands.run("debug.attach"), String.valueOf(nobody), true);
        Fx.await("niemand da", 20, () -> toasts().contains("Nothing answers on port " + nobody));

        // Ein echtes Java-Programm, das auf einen Debugger wartet
        Path source = Files.writeString(dir.resolve("Warten.java"), """
                public class Warten {
                    public static void main(String[] a) throws Exception {
                        int runde = 0;
                        while (runde < 600) {
                            runde++;
                            Thread.sleep(50);
                        }
                    }
                }
                """);
        int port = freePort();
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process p = new ProcessBuilder(java, "-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=127.0.0.1:" + port, source.toString())
                .redirectErrorStream(true).redirectOutput(dir.resolve("warten.txt").toFile()).start();
        try {
            for (int i = 0; i < 100 && !Files.readString(dir.resolve("warten.txt")).contains("Listening"); i++) Thread.sleep(100);
            app.answering(() -> app.app.commands.run("debug.attach"), String.valueOf(port), true);
            Fx.await("verbunden", 20, () -> app.app.debug.active());
            // Noch einmal andocken oder starten: laeuft schon
            app.answering(() -> app.app.commands.run("debug.attach"), null, false);
            Fx.await("laeuft schon", 5, () -> toasts().contains("The debugger is already running"));
            Fx.run(() -> app.app.debug.pause());
            Fx.await("angehalten", 10, () -> app.app.debug.paused());
            Fx.run(() -> app.app.debug.start(null)); // angehalten: Starten heisst weiterlaufen
            Fx.await("laeuft weiter", 10, () -> !app.app.debug.paused());
            Fx.run(() -> app.app.debug.stop());
            Fx.await("getrennt", 20, () -> !app.app.debug.active());
        } finally {
            p.destroyForcibly();
        }
        TestApp.assertNoErrors();
    }

    @Test
    void choosesAmongPrograms() throws Exception {
        Path project = Files.createDirectories(dir.toRealPath().resolve("zwei"));
        Files.writeString(project.resolve("pom.xml"), "<project/>");
        Path src = Files.createDirectories(project.resolve("src/main/java/app"));
        Files.writeString(src.resolve("Eins.java"), "package app;\npublic class Eins { public static void main(String[] a) {} }\n");
        Files.writeString(src.resolve("Zwei.java"), "package app;\npublic class Zwei { public static void main(String[] a) {} }\n");
        Path helper = Files.writeString(src.resolve("Helfer.java"), "package app;\nclass Helfer { int x; }\n");
        app.reset();
        Fx.run(() -> app.window.openFile(helper));
        Fx.await("offen", 10, () -> app.active() instanceof dev.gimbal.editor.EditorTab);
        Fx.run(() -> app.app.commands.run("debug.start"));
        Fx.await("Auswahl", 10, () -> app.window.lookup(".palette-backdrop") != null && app.window.lookup(".palette-backdrop").isVisible()
                && TestApp.text(app.window.lookup(".palette")).contains("Eins.java"));
        Fx.run(() -> app.window.lookup(".palette .text-field").fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED,
                "", "", javafx.scene.input.KeyCode.ESCAPE, false, false, false, false)));

        // Ein Ordner ganz ohne Programm
        Path empty = Files.createDirectories(dir.toRealPath().resolve("leer"));
        Path lonely = Files.writeString(empty.resolve("Nur.java"), "class Nur { int x; }\n");
        Fx.run(() -> app.window.openFile(lonely));
        Fx.await("offen", 10, () -> app.active() instanceof dev.gimbal.editor.EditorTab e && e.file().equals(lonely));
        Fx.run(() -> app.app.commands.run("debug.start"));
        Fx.await("kein Programm", 20, () -> toasts().contains("No Java program with a main method found here"));
        app.reset();
        TestApp.assertNoErrors();
    }
}
