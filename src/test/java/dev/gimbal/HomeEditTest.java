package dev.gimbal;

import dev.gimbal.home.HomeTab;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Die Startseite anpassen: Widgets an- und abwaehlen, zuruecksetzen, mit den Pfeiltasten schieben und vergroessern. */
class HomeEditTest {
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

    private static Button button(String text) {
        return (Button) app.active().content().lookupAll(".button").stream().filter(b -> b instanceof Button x && text.equals(x.getText()))
                .findFirst().orElseThrow(() -> new AssertionError(text));
    }

    private static ContextMenu widgetMenu() throws Exception {
        Fx.run(() -> button("Widgets").fire());
        AtomicReference<ContextMenu> seen = new AtomicReference<>();
        Fx.await("Menue", 10, () -> {
            Window.getWindows().stream().filter(w -> w instanceof ContextMenu m && m.isShowing()).findFirst().ifPresent(w -> seen.set((ContextMenu) w));
            return seen.get() != null;
        });
        Fx.run(seen.get()::hide);
        return seen.get();
    }

    private static int widgets() throws Exception {
        return Fx.get(() -> app.active().content().lookupAll(".widget").size());
    }

    @Test
    void customizeTheStartPage() throws Exception {
        app.reset();
        Fx.await("Startseite", 10, () -> app.active() instanceof HomeTab);
        Fx.run(() -> button("Customize").fire());
        int before = widgets();

        // Ein Widget, das fehlt, dazu; eins, das da ist, weg
        ContextMenu menu = widgetMenu();
        CheckMenuItem missing = Fx.get(() -> menu.getItems().stream().filter(i -> i instanceof CheckMenuItem c && !c.isSelected())
                .map(CheckMenuItem.class::cast).findFirst().orElse(null));
        if (missing != null) {
            Fx.run(() -> {
                missing.setSelected(true);
                missing.fire();
            });
            Fx.await("eins mehr", 5, () -> app.active().content().lookupAll(".widget").size() == before + 1);
        }
        ContextMenu again = widgetMenu();
        CheckMenuItem present = Fx.get(() -> again.getItems().stream().filter(i -> i instanceof CheckMenuItem c && c.isSelected())
                .map(CheckMenuItem.class::cast).findFirst().orElseThrow());
        int now = widgets();
        Fx.run(() -> {
            present.setSelected(false);
            present.fire();
        });
        Fx.await("eins weniger", 5, () -> app.active().content().lookupAll(".widget").size() == now - 1);

        // Mit den Pfeiltasten schieben, mit Umschalt die Groesse aendern
        Node handle = Fx.get(() -> app.active().content().lookup(".widget-handle"));
        for (KeyCode k : List.of(KeyCode.RIGHT, KeyCode.DOWN, KeyCode.LEFT, KeyCode.UP, KeyCode.A)) {
            Fx.run(() -> handle.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", k, false, false, false, false)));
        }
        for (KeyCode k : List.of(KeyCode.RIGHT, KeyCode.DOWN, KeyCode.LEFT, KeyCode.UP)) {
            Fx.run(() -> handle.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", k, true, false, false, false)));
        }
        Thread.sleep(300);

        // Zurueck zur Standard-Anordnung
        ContextMenu last = widgetMenu();
        MenuItem reset = Fx.get(() -> last.getItems().stream().filter(i -> "Restore default".equals(i.getText())).findFirst().orElseThrow());
        Fx.run(reset::fire);
        Fx.await("wie vorher", 5, () -> app.active().content().lookupAll(".widget").size() == before);
        Fx.run(() -> button("Done").fire());
        TestApp.assertNoErrors();
    }
}
