package dev.gimbal;

import dev.gimbal.editor.EditorTab;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Der Editor abseits des Tippens: Rechtsklick-Menue, Haltepunkte am Rand mit Links- und Rechtsklick, Pfeile zum
 * Einklappen, Speichern mit Leerzeichen am Zeilenende und ohne Schreibrecht, Starten ohne Befehl.
 */
class EditorEdgesTest {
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

    private static String toasts() {
        return TestApp.text(app.window.lookup(".toast-layer"));
    }

    private static EditorTab open(Path file) throws Exception {
        Fx.run(() -> app.window.openFile(file));
        Fx.await("offen", 10, () -> app.active() instanceof EditorTab e && e.file().equals(file) && app.code().getLength() > 0);
        return Fx.get(() -> (EditorTab) app.active());
    }

    private static void press(Node n, MouseButton button) throws Exception {
        Fx.run(() -> {
            var b = n.localToScreen(n.getBoundsInLocal());
            var s = n.localToScene(n.getBoundsInLocal());
            n.fireEvent(new MouseEvent(MouseEvent.MOUSE_PRESSED, s.getCenterX(), s.getCenterY(), b.getCenterX(), b.getCenterY(), button, 1,
                    false, false, false, false, button == MouseButton.PRIMARY, false, button == MouseButton.SECONDARY, false, false, true, null));
        });
    }

    /** Das Menue, das gerade aufgeht; haelt es fest, auch wenn es sich gleich wieder schliesst. */
    private static ContextMenu shownMenu() throws Exception {
        java.util.concurrent.atomic.AtomicReference<ContextMenu> seen = new java.util.concurrent.atomic.AtomicReference<>();
        Fx.await("Menue", 10, () -> {
            Window.getWindows().stream().filter(w -> w instanceof ContextMenu m && m.isShowing()).findFirst().ifPresent(w -> seen.set((ContextMenu) w));
            return seen.get() != null;
        });
        return seen.get();
    }

    private static List<String> texts(ContextMenu m) {
        return m.getItems().stream().map(i -> i.getText() != null ? i.getText()
                : i instanceof javafx.scene.control.CustomMenuItem c ? TestApp.text(c.getContent()) : "").toList();
    }

    @Test
    void contextMenuOffersEveryCommand() throws Exception {
        app.reset();
        Path file = Files.writeString(dir.resolve("Menue.java"), "class Menue {\n    int a = 1;\n}\n");
        open(file);
        Fx.run(() -> {
            app.code().selectRange(0, 5);
            var menu = app.code().getContextMenu();
            menu.show(app.code(), 200, 200);
        });
        ContextMenu menu = shownMenu();
        List<String> items = Fx.get(() -> texts(menu));
        for (String want : List.of("Fixes and refactorings", "Rename", "Go to definition", "Find usages", "Format", "Organize imports",
                "Toggle comment", "Search in project", "Cut", "Copy", "Paste")) {
            assertTrue(items.stream().anyMatch(t -> t.contains(want)), want + " fehlt in " + items);
        }
        Fx.run(() -> {
            menu.hide();
            for (MenuItem i : List.copyOf(menu.getItems())) i.fire();
        });
        Thread.sleep(300);
        Fx.run(() -> app.press(javafx.scene.input.KeyCode.ESCAPE, false));
        // Strg+Klick ohne Sprachserver tut nichts
        Fx.run(() -> {
            var b = app.code().localToScene(app.code().getBoundsInLocal());
            app.code().fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, b.getMinX() + 30, b.getMinY() + 10, 0, 0, MouseButton.PRIMARY, 1,
                    false, true, false, false, false, false, false, false, false, true, null));
        });
        Fx.run(() -> assertThrows(IllegalArgumentException.class, () -> ((EditorTab) app.active()).command("gibt es nicht")));
        app.reset();
        TestApp.assertNoErrors();
    }

    @Test
    void breakpointsInTheGutter() throws Exception {
        app.reset();
        Path text = Files.writeString(dir.resolve("notiz.txt"), "eins\nzwei\n");
        open(text);
        // In einer Textdatei gibt es keinen Rand fuer Haltepunkte; die Befehle sagen, wo sie gehen
        assertNull(Fx.get(() -> app.active().content().lookup(".breakpoint-area")));
        Fx.run(() -> ((EditorTab) app.active()).command("breakpoint"));
        Fx.await("geht hier nicht", 5, () -> toasts().contains("Breakpoints work in"));
        Fx.run(() -> ((EditorTab) app.active()).command("condition"));

        Path java = Files.writeString(dir.resolve("Halt.java"), "class Halt {\n    public static void main(String[] a) {\n        int x = 1;\n    }\n}\n");
        open(java);
        Fx.await("Rand da", 10, () -> app.active().content().lookupAll(".breakpoint-area").size() >= 3);
        Node third = Fx.get(() -> List.copyOf(app.active().content().lookupAll(".breakpoint-area")).get(2));
        press(third, MouseButton.PRIMARY);
        Fx.await("gesetzt", 5, () -> app.app.breakpoints.has(java, 3));
        Fx.run(() -> app.app.breakpoints.setCondition(java, 3, "x > 0"));
        Fx.await("mit Bedingung gezeichnet", 5, () -> app.active().content().lookup(".breakpoint.conditional") != null);
        Node conditional = Fx.get(() -> app.active().content().lookup(".breakpoint.conditional").getParent());
        press(conditional, MouseButton.SECONDARY);
        ContextMenu again = shownMenu();
        List<String> items = Fx.get(() -> texts(again));
        assertTrue(items.contains("Always stop") && items.contains("Remove breakpoint"), items.toString());
        Fx.run(() -> {
            again.hide();
            again.getItems().stream().filter(i -> "Always stop".equals(i.getText())).findFirst().orElseThrow().fire();
        });
        assertEquals("", app.app.breakpoints.condition(java, 3));
        Node now = Fx.get(() -> List.copyOf(app.active().content().lookupAll(".breakpoint-area")).get(2));
        press(now, MouseButton.SECONDARY);
        ContextMenu last = shownMenu();
        Fx.run(() -> {
            last.hide();
            last.getItems().stream().filter(i -> "Remove breakpoint".equals(i.getText())).findFirst().orElseThrow().fire();
        });
        assertFalse(app.app.breakpoints.has(java, 3));

        // Einklappen mit dem Pfeil am Rand
        Fx.await("Pfeil", 10, () -> app.active().content().lookupAll(".fold-arrow").stream().anyMatch(Node::isVisible));
        Node arrow = Fx.get(() -> app.active().content().lookupAll(".fold-arrow").stream().filter(Node::isVisible).findFirst().orElseThrow());
        press(arrow, MouseButton.PRIMARY);
        Fx.await("eingeklappt", 5, () -> app.active().content().lookup(".fold-arrow.closed") != null);
        press(Fx.get(() -> app.active().content().lookup(".fold-arrow.closed")), MouseButton.PRIMARY);
        Fx.await("aufgeklappt", 5, () -> app.active().content().lookup(".fold-arrow.closed") == null);
        app.reset();
        TestApp.assertNoErrors();
    }

    @Test
    void savingTrimsAndReportsProblems() throws Exception {
        app.reset();
        Fx.run(() -> app.app.settings.update(s -> s.editor.trimTrailingWhitespace = true));
        try {
            Path file = Files.writeString(dir.resolve("leer.txt"), "a\n");
            EditorTab tab = open(file);
            Fx.run(() -> {
                app.code().replaceText("eins   \nzwei\t\n");
                app.code().moveTo(0, 6);
                assertTrue(tab.save());
            });
            assertEquals("eins\nzwei\n", Files.readString(file).replace("\r\n", "\n"));
            assertTrue(Fx.get(() -> app.code().getCaretColumn()) <= 4, "Cursor bleibt in der kuerzeren Zeile");
            Fx.run(() -> assertTrue(tab.save(), "nichts zu kuerzen"));

            // Ohne Schreibrecht: eine Meldung statt eines Absturzes
            assertTrue(file.toFile().setReadOnly());
            try {
                Fx.run(() -> {
                    app.code().appendText("drei\n");
                    assertFalse(tab.save());
                });
                Fx.await("Meldung", 5, () -> toasts().contains("Saving failed"));
            } finally {
                assertTrue(file.toFile().setWritable(true));
            }
            Fx.run(() -> assertTrue(tab.save()));

            // Starten: Text hat keinen Befehl
            Fx.run(tab::run);
            Fx.await("kein Befehl", 5, () -> toasts().contains("No run command is set up"));
        } finally {
            Fx.run(() -> app.app.settings.update(s -> s.editor.trimTrailingWhitespace = false));
        }
        app.reset();
        TestApp.assertNoErrors();
    }
    /** Suchen im Editor: Enter vor, Umschalt+Enter zurueck (auch ueber den Anfang hinweg), leeres Feld, Esc schliesst. */
    @Test
    void findBarWithTheKeyboard() throws Exception {
        app.reset();
        Path file = Files.writeString(dir.resolve("suche.txt"), "Apfel eins\nBirne\nApfel zwei\nApfel drei\n");
        EditorTab tab = open(file);
        Fx.run(() -> tab.command("find"));
        javafx.scene.control.TextField query = Fx.get(() -> (javafx.scene.control.TextField) app.active().content().lookup(".find-bar .text-field"));
        Fx.run(() -> query.setText("Apfel"));
        Fx.await("erster Treffer", 5, () -> "Apfel".equals(app.code().getSelectedText()));
        Fx.run(() -> {
            app.code().moveTo(0);
            query.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", javafx.scene.input.KeyCode.ENTER, true, false, false, false));
        });
        assertEquals(3, (int) Fx.get(() -> app.code().getCurrentParagraph()), "zurueck vom Anfang: der letzte Treffer");
        Fx.run(() -> query.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", javafx.scene.input.KeyCode.ENTER, true, false, false, false)));
        assertEquals(2, (int) Fx.get(() -> app.code().getCurrentParagraph()), "davor");
        Fx.run(() -> query.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", javafx.scene.input.KeyCode.ENTER, false, false, false, false)));
        Fx.run(() -> query.setText(""));
        Fx.run(() -> app.active().content().lookup(".find-bar").fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED,
                "", "", javafx.scene.input.KeyCode.ESCAPE, false, false, false, false)));
        Fx.await("geschlossen", 5, () -> app.active().content().lookup(".find-bar") == null);
        app.reset();
        TestApp.assertNoErrors();
    }
}
