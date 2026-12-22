package dev.gimbal;

import dev.gimbal.git.ConflictTab;
import javafx.scene.control.Button;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Die Ansicht fuer Konflikte mit jedem Knopf: je Konflikt, fuer alle, aendern, halb speichern, im Editor, ohne Marken. */
class ConflictViewTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":6}");
    }

    @AfterAll
    static void stop() throws Exception {
        app.close();
    }

    private static void press(String text, int index) throws Exception {
        Fx.run(() -> app.active().content().lookupAll(".button").stream().filter(b -> b instanceof Button x && text.equals(x.getText()))
                .skip(index).map(Button.class::cast).findFirst().orElseThrow(() -> new AssertionError(text + " #" + index)).fire());
    }

    private static ConflictTab open(Path root, Path file) throws Exception {
        Fx.run(() -> app.window.openTab(new ConflictTab(app.app, root, file)));
        Fx.await("Ansicht", 10, () -> app.active() instanceof ConflictTab);
        return Fx.get(() -> (ConflictTab) app.active());
    }

    @Test
    void everyButton() throws Exception {
        Path root = Files.createDirectories(dir.toRealPath().resolve("repo"));
        Path file = Files.writeString(root.resolve("streit.txt"), """
                oben
                <<<<<<< HEAD
                rot
                ||||||| basis
                grau
                =======
                blau
                >>>>>>> feature
                mitte
                <<<<<<< HEAD
                eins
                =======
                zwei
                >>>>>>> feature
                mitte2
                <<<<<<< HEAD
                drei
                =======
                vier
                >>>>>>> feature
                unten
                """);
        app.reset();
        ConflictTab tab = open(root, file);
        Fx.await("drei Konflikte", 10, () -> tab.open() == 3);
        Fx.await("Knoepfe da", 10, () -> app.active().content().lookupAll(".button").stream().anyMatch(b -> b instanceof Button x && "Take base".equals(x.getText())));
        press("Take base", 0);
        press("Change", 0);
        press("Take both", 0);
        press("Change", 0);
        press("Both, theirs first", 0);
        press("Take theirs", 0);
        assertEquals(1, (long) Fx.get(tab::open));
        // Halb fertig gespeichert: Die offenen behalten ihre Marken
        press("Save (1 still open)", 0);
        Fx.await("noch offen", 10, () -> TestApp.text(app.window.lookup(".toast-layer")).contains("conflicts are still open"));
        press("Take all ours", 0);
        assertEquals(0, (long) Fx.get(tab::open));
        press("Change", 2);
        press("Take all theirs", 0);
        press("Open in editor", 0);
        Fx.await("im Editor", 10, () -> app.active() instanceof dev.gimbal.editor.EditorTab);

        // Eine Datei ohne Marken, und eine, die es nicht gibt
        Path clean = Files.writeString(root.resolve("sauber.txt"), "nichts\n");
        open(root, clean);
        Fx.await("keine Marken", 10, () -> TestApp.text(app.active().content()).contains("No conflict markers left"));
        open(root, root.resolve("weg.txt"));
        Fx.await("nicht lesbar", 10, () -> TestApp.text(app.active().content()).contains("Can't read"));
        app.reset();
        TestApp.assertNoErrors();
    }
}
