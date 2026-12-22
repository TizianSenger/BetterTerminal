package dev.gimbal;

import javafx.scene.Node;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Die Befehlspalette mit der Tastatur: Pfeile, Bild auf und ab, Enter, Esc, und ein Klick daneben schliesst sie. */
class PaletteKeysTest {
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

    private static Node palette() {
        return app.window.lookup(".palette");
    }

    /** Die Flaeche hinter der Karte; sie ist es, die auf- und zugeht. */
    private static boolean shown() {
        Node b = app.window.lookup(".palette-backdrop");
        return b != null && b.isVisible();
    }

    private static TextField input() {
        return (TextField) palette().lookup(".text-field");
    }

    private static ListView<?> list() {
        return (ListView<?>) palette().lookup(".list-view");
    }

    private static void key(KeyCode code) throws Exception {
        Fx.run(() -> input().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)));
    }

    private static int selected() throws Exception {
        return Fx.get(() -> list().getSelectionModel().getSelectedIndex());
    }

    @Test
    void keyboardAndClickOutside() throws Exception {
        app.reset();
        Fx.run(() -> app.app.commands.run("palette.commands"));
        Fx.await("offen", 5, () -> shown() && list().getItems().size() > 20);
        int first = selected();
        key(KeyCode.DOWN);
        key(KeyCode.DOWN);
        assertTrue(selected() > first);
        key(KeyCode.PAGE_DOWN);
        int far = selected();
        assertTrue(far >= first + 8, "Bild ab springt weit: " + far);
        key(KeyCode.PAGE_UP);
        key(KeyCode.UP);
        assertTrue(selected() < far);
        key(KeyCode.A); // eine normale Taste geht ins Feld
        key(KeyCode.ESCAPE);
        Fx.await("zu", 5, () -> !shown());

        // Klick neben die Karte schliesst
        Fx.run(() -> app.app.commands.run("palette.commands"));
        Fx.await("wieder offen", 5, () -> shown());
        Fx.run(() -> app.window.lookup(".palette-backdrop").fireEvent(new MouseEvent(MouseEvent.MOUSE_PRESSED, 1, 1, 1, 1, MouseButton.PRIMARY, 1,
                false, false, false, false, true, false, false, false, false, true, null)));
        Fx.await("per Klick zu", 5, () -> !shown());

        // Enter fuehrt den gewaehlten Befehl aus, auch wenn die Suche noch laeuft
        Fx.run(() -> app.app.commands.run("palette.commands"));
        Fx.await("offen zum Ausfuehren", 5, () -> shown());
        Fx.run(() -> input().setText("Toggle Git panel"));
        key(KeyCode.ENTER);
        Fx.await("ausgefuehrt", 5, () -> !shown());
        Fx.run(() -> app.app.commands.run("git.panel"));
        TestApp.assertNoErrors();
    }
}
