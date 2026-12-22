package dev.gimbal;

import javafx.scene.control.Button;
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

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Die Projektsuche mit Tastatur und Maus: Enter, Pfeil nach unten, Esc, Treffer auf- und zuklappen, alle zuklappen;
 * Ersetzen, wenn eine Datei sich inzwischen geaendert hat, schreibgeschuetzt ist, und Rueckgaengig danach.
 */
class SearchEdgesTest {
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

    private static javafx.scene.Node panel() {
        return app.window.lookup(".search-results").getParent();
    }

    private static TextField query() {
        return (TextField) panel().lookupAll(".text-field").iterator().next();
    }

    @SuppressWarnings("unchecked")
    private static ListView<Object> results() {
        return (ListView<Object>) app.window.lookup(".search-results");
    }

    private static Button button(String tipOrText) {
        return (Button) panel().lookupAll(".button").stream().filter(b -> b instanceof Button x && (tipOrText.equals(x.getText())
                || x.getTooltip() != null && x.getTooltip().getText().startsWith(tipOrText))).findFirst().orElseThrow(() -> new AssertionError(tipOrText));
    }

    private static void key(javafx.scene.Node n, KeyCode code) {
        n.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    private static void click(javafx.scene.Node n) {
        n.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                false, false, false, false, false, false, false, false, false, true, null));
    }

    private static String outcome() {
        return TestApp.text(panel());
    }

    @Test
    void keysClicksAndReplacing() throws Exception {
        Path project = Files.createDirectories(dir.toRealPath().resolve("suche"));
        Files.createDirectories(project.resolve(".git"));
        Path a = Files.writeString(project.resolve("a.txt"), "Apfel eins\nApfel zwei\n");
        Path b = Files.writeString(project.resolve("b.txt"), "Apfel drei\n");
        Path c = Files.writeString(project.resolve("c.txt"), "Apfel vier\n");
        app.reset();
        Fx.run(() -> {
            app.window.navigateTo(project);
            app.app.commands.run("search.project");
        });
        Fx.await("Suchfeld", 10, () -> app.window.lookup(".search-results") != null && app.window.lookup(".search-results").isVisible());
        Fx.run(() -> {
            query().setText("Apfel");
            key(query(), KeyCode.ENTER);
        });
        Fx.await("Treffer", 20, () -> results().getItems().size() >= 7);

        // Pfeil nach unten springt in die Liste; Enter auf einer Datei klappt sie zu, noch einmal auf
        Fx.run(() -> key(query(), KeyCode.DOWN));
        int all = Fx.get(() -> results().getItems().size());
        Fx.run(() -> key(results(), KeyCode.ENTER));
        Fx.await("zugeklappt", 5, () -> results().getItems().size() < all);
        Fx.run(() -> click(results()));
        Fx.await("aufgeklappt", 5, () -> results().getItems().size() == all);
        // Ein Treffer oeffnet die Datei an der Stelle
        Fx.run(() -> {
            results().getSelectionModel().select(1);
            click(results());
        });
        Fx.await("Datei offen", 10, () -> app.active() instanceof dev.gimbal.editor.EditorTab);
        Fx.run(() -> button("Collapse all").fire());
        Fx.await("alle zu", 5, () -> results().getItems().size() == 3);
        Fx.run(() -> button("Search again").fire());

        // Ersetzen: Die offene Datei hat sich im Editor geaendert, eine andere ist schreibgeschuetzt
        Fx.run(() -> app.app.commands.run("search.replace"));
        TextField replacement = Fx.get(() -> (TextField) panel().lookupAll(".text-field").toArray()[1]);
        Fx.run(() -> {
            replacement.setText("Birne");
            ((dev.gimbal.editor.EditorTab) app.active()).change(java.util.List.of(new dev.gimbal.core.TextChange(0, 0, "neu ")));
        });
        Fx.await("Treffer nach dem Aendern", 20, () -> results().getItems().size() >= 3);
        Thread.sleep(800); // die Suche nach dem Tippen ist durch
        assertTrue(c.toFile().setReadOnly());
        try {
            app.answering(() -> button("Replace all").fire(), null, true);
            Fx.await("ersetzt: " + Fx.get(SearchEdgesTest::outcome), 20, () -> outcome().contains("Replaced"));
            String text = Fx.get(SearchEdgesTest::outcome);
            assertTrue(text.contains("changed in the meantime"), text);
            assertTrue(text.contains("Failed"), text);
            assertTrue(Files.readString(b).contains("Birne"));
            // Rueckgaengig: b.txt hat sich seitdem wieder geaendert und bleibt
            Files.writeString(b, "von Hand geaendert\n");
            Fx.run(() -> button("Undo").fire());
            Fx.await("rueckgaengig", 20, () -> outcome().contains("Undone"));
            assertTrue(Fx.get(SearchEdgesTest::outcome).contains("changed in the meantime"));
        } finally {
            assertTrue(c.toFile().setWritable(true));
        }
        Fx.run(() -> key(query(), KeyCode.ESCAPE));
        assertEquals("", Fx.get(() -> query().getText()));
        Fx.run(() -> query().setText(""));
        Thread.sleep(500);
        assertTrue(Files.readString(a).contains("Apfel"));
        app.reset();
        TestApp.assertNoErrors();
    }
}
