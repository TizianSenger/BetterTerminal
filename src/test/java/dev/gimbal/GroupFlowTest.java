package dev.gimbal;

import dev.gimbal.ui.Native;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Projektgruppen ueber die Befehle, wie ein Mensch sie benutzt: anlegen aus offenen Projekten (Auswahl, Name, Ersetzen),
 * Ordner dazu, alle pullen, oeffnen ueber die Dateiauswahl, mit fehlendem Ordner und kaputter Datei, schliessen.
 */
class GroupFlowTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;
    private static volatile File chosenFile;
    private static volatile File chosenFolder;

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":6}");
        Native.replace(new Native.Answers() {
            public File save(javafx.stage.FileChooser c, Window w) { return null; }
            public File open(javafx.stage.FileChooser c, Window w) { return chosenFile; }
            public List<File> openMany(javafx.stage.FileChooser c, Window w) { return null; }
            public File folder(javafx.stage.DirectoryChooser c, Window w) { return chosenFolder; }
            public void outside(String what, Native.Action system) { }
        });
    }

    @AfterAll
    static void stop() throws Exception {
        Native.replace(null);
        app.close();
    }

    private static void git(Path in, String... args) throws Exception {
        List<String> c = new ArrayList<>(List.of("git", "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                "-c", "init.defaultBranch=main", "-c", "commit.gpgsign=false"));
        c.addAll(List.of(args));
        Process p = new ProcessBuilder(c).directory(in.toFile()).redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        assertEquals(0, p.waitFor(), String.join(" ", args));
    }

    private static String toasts() {
        return TestApp.text(app.window.lookup(".toast-layer"));
    }

    private static Path repo(Path where) throws Exception {
        Files.createDirectories(where);
        git(where, "init", "-q");
        Files.writeString(where.resolve("readme.txt"), "hallo\n");
        git(where, "add", ".");
        git(where, "commit", "-q", "-m", "start");
        return where;
    }

    @Test
    void createAddPullOpenClose() throws Exception {
        Path shop = Files.createDirectories(dir.toRealPath().resolve("shop"));
        Path front = repo(shop.resolve("frontend"));
        Path back = repo(shop.resolve("backend"));
        Path remote = Files.createDirectories(shop.resolve("server.git"));
        git(remote, "init", "-q", "--bare");
        git(back, "remote", "add", "origin", remote.toString());
        git(back, "push", "-q", "-u", "origin", "main");

        app.reset();
        Fx.run(() -> app.app.commands.run("group.create"));
        Fx.await("zu wenige Projekte", 5, () -> toasts().contains("A group needs at least two"));

        // Zwei Projekte offen: Auswahl bestaetigen, Namen eintippen
        Fx.run(() -> {
            app.window.openFile(front.resolve("readme.txt"));
            app.window.openFile(back.resolve("readme.txt"));
        });
        Fx.await("zwei Projekte", 10, () -> app.window.isProjectOpen(front) && app.window.isProjectOpen(back));
        app.answering(() -> app.app.commands.run("group.create"), "Shop", true);
        Path file = shop.resolve("shop.gimbal.json");
        Fx.await("Gruppe angelegt", 10, () -> Files.isRegularFile(file));
        // Gleicher Name noch einmal: Rueckfrage, ersetzen
        Fx.run(() -> {
            app.window.openFile(front.resolve("readme.txt"));
            app.window.openFile(back.resolve("readme.txt"));
        });
        app.answering(() -> app.app.commands.run("group.create"), "Shop", true);

        // Ordner dazu, in der Gruppe gearbeitet
        Path docs = repo(shop.resolve("docs"));
        chosenFolder = docs.toFile();
        Fx.run(() -> app.window.navigateTo(front));
        Fx.run(() -> app.app.commands.run("group.add"));
        Fx.await("Ordner in der Datei", 10, () -> {
            try {
                return Files.readString(file).contains("docs");
            } catch (java.io.IOException e) {
                return false;
            }
        });
        chosenFolder = null;
        Fx.run(() -> app.app.commands.run("group.add")); // abgebrochen

        // Alle pullen: Nur das Backend hat einen Server
        Fx.run(() -> app.app.commands.run("group.pullAll"));
        Fx.await("gepullt", 30, () -> app.app.activity.recent().stream().anyMatch(e -> e.text().contains("Pulled backend")));
        Fx.run(() -> app.app.commands.run("group.edit"));
        Fx.await("Datei im Editor", 10, () -> app.active() instanceof dev.gimbal.editor.EditorTab e && e.file().equals(file));
        Fx.run(() -> app.app.commands.run("group.runAll"));
        Thread.sleep(500);

        // Schliessen; ausserhalb einer Gruppe sagen die Befehle das
        Fx.run(() -> app.window.navigateTo(front));
        Fx.run(() -> app.app.commands.run("group.close"));
        app.reset();
        Fx.run(() -> app.window.navigateTo(dir));
        for (String c : List.of("group.close", "group.edit", "group.pullAll", "group.add", "group.runAll")) Fx.run(() -> app.app.commands.run(c));
        Fx.await("nicht in einer Gruppe", 5, () -> toasts().contains("You are not in a project group"));

        // Oeffnen ueber die Dateiauswahl, mit fehlendem Ordner, und eine kaputte Datei
        Path broken = Files.writeString(shop.resolve("kaputt.gimbal.json"), "{ kein json");
        chosenFile = broken.toFile();
        Fx.run(() -> app.app.commands.run("group.open"));
        Fx.await("kaputt", 10, () -> toasts().contains("Can't open the project group"));
        Path gone = Files.writeString(shop.resolve("weg.gimbal.json"), Files.readString(file).replace("docs", "gibt-es-nicht"));
        chosenFile = gone.toFile();
        Fx.run(() -> app.app.commands.run("group.open"));
        Fx.await("Ordner fehlt", 10, () -> toasts().contains("Not found"));
        chosenFile = file.toFile();
        Fx.run(() -> app.app.commands.run("group.open"));
        Fx.run(() -> app.app.commands.run("group.open")); // schon offen: nur dorthin wechseln
        chosenFile = null;
        Fx.run(() -> app.app.commands.run("group.open"));
        app.reset();
        TestApp.assertNoErrors();
    }
}
