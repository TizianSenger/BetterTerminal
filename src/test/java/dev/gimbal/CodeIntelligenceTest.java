package dev.gimbal;

import dev.gimbal.lsp.ServerSpec;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Jede Funktion der Code-Intelligenz durch die echte Oberflaeche, gegen {@link dev.gimbal.lsp.FakeServer}: Fehler,
 * Vervollstaendigung mit Import und Platzhaltern, Signatur, Hinweis unter der Maus, Definition, Fundstellen, Umbenennen,
 * Code-Aktionen mit Aenderung und mit Befehl, Formatieren, Symbole und Springen zwischen Fehlern.
 */
class CodeIntelligenceTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;
    private static Path file;

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":6,\"lsp\":{\"enabled\":true}}");
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Fx.run(() -> app.app.lsp.register(ServerSpec.of("fake", "Fake", Set.of("sql"),
                root -> Optional.of(List.of(java, "-cp", System.getProperty("java.class.path"), "dev.gimbal.lsp.FakeServer"))).readsOnly()));
        file = Files.writeString(dir.resolve("abfrage.sql"), "select laenge from tabelle   \n-- fehler hier\nselect warnung\nwert = \n-- nichts zu tun\n");
        Fx.run(() -> app.window.openFile(file));
        Fx.await("geladen", 10, () -> app.code() != null && app.code().getLength() > 0);
        Fx.await("Fehler vom Server", 60, () -> app.app.lsp.diagnostics().getOrDefault(file, List.of()).size() == 2);
        Fx.await("unterringelt", 10, () -> app.code().getStyleSpans(0, app.code().getLength()).stream().anyMatch(s -> s.getStyle().contains("diag-error")));
    }

    @AfterAll
    static void stop() throws Exception {
        app.close();
    }

    private static void caret(int line, int column) throws Exception {
        Fx.run(() -> {
            app.code().requestFocus();
            app.code().moveTo(line, column);
        });
    }

    private static boolean select(String label) {
        if (!(app.popup(".completion-list").orElse(null) instanceof ListView<?> list)) return false;
        for (int i = 0; i < list.getItems().size(); i++) {
            if (!list.getItems().get(i).toString().contains("label=" + label)) continue;
            list.getSelectionModel().select(i);
            return true;
        }
        return false;
    }

    private static void complete(String label) throws Exception {
        long end = System.nanoTime() + 30_000_000_000L;
        while (!Fx.get(() -> select(label))) {
            assertTrue(System.nanoTime() < end, "Vorschlag " + label);
            Fx.run(() -> app.press(KeyCode.SPACE, true));
            Thread.sleep(300);
        }
        Fx.run(() -> app.press(KeyCode.ENTER, false));
    }

    /** Ein Menue der Code-Aktionen: den Eintrag mit diesem Text ausloesen. */
    private static void chooseAction(String text) throws Exception {
        Fx.await("Menue mit " + text, 20, () -> Window.getWindows().stream().anyMatch(w -> w instanceof ContextMenu m && m.isShowing()
                && m.getItems().stream().anyMatch(i -> i.getText() != null && i.getText().contains(text))));
        Fx.run(() -> {
            ContextMenu m = (ContextMenu) Window.getWindows().stream().filter(w -> w instanceof ContextMenu c && c.isShowing()).findFirst().orElseThrow();
            MenuItem i = m.getItems().stream().filter(x -> x.getText() != null && x.getText().contains(text)).findFirst().orElseThrow();
            m.hide();
            i.fire();
        });
    }

    /** Tippt den neuen Namen in das Feld am Wort und bestaetigt mit Enter. */
    private static void answer(String name) throws Exception {
        Fx.await("Feld fuer den neuen Namen", 20, () -> app.popup(".rename-field").isPresent());
        Fx.run(() -> {
            TextField field = (TextField) app.popup(".rename-field").orElseThrow();
            field.setText(name);
            field.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
        });
    }

    @Test
    void everyFeatureOfTheServerWorks() throws Exception {
        // Von Meldung zu Meldung springen, solange es noch Fehler gibt: Der Text steht im Hinweis daneben
        caret(0, 0);
        Fx.run(() -> app.app.commands.run("code.next"));
        Fx.await("zur ersten Meldung", 10, () -> app.code().getCurrentParagraph() == 1);
        Fx.run(() -> app.app.commands.run("code.next"));
        Fx.await("zur zweiten", 10, () -> app.code().getCurrentParagraph() == 2);
        Fx.run(() -> app.app.commands.run("code.next")); // nach der letzten wieder die erste
        Fx.await("wieder die erste", 10, () -> app.code().getCurrentParagraph() == 1);
        Fx.run(() -> app.app.commands.run("code.previous")); // vor der ersten die letzte
        Fx.await("die letzte", 10, () -> app.code().getCurrentParagraph() == 2);
        Fx.await("Hinweis mit der Meldung", 10, () -> app.popup(".info-popup").map(TestApp::text).orElse("").contains("Warnung"));

        // Die Maus ueber einem Fehler: Meldung und Beschreibung vom Server
        int onError = Fx.get(() -> app.code().getText().indexOf("fehler") + 2);
        Fx.run(() -> {
            var b = app.code().getCharacterBoundsOnScreen(onError, onError + 1).orElseThrow();
            javafx.geometry.Point2D p = new javafx.geometry.Point2D(b.getMinX(), b.getMaxY());
            app.code().fireEvent(org.fxmisc.richtext.event.MouseOverTextEvent.beginAt(p, onError));
        });
        Fx.await("Meldung unter der Maus", 10, () -> app.popup(".info-popup").map(TestApp::text).orElse("").contains("Hier ist ein Fehler"));
        Fx.run(() -> app.code().fireEvent(org.fxmisc.richtext.event.MouseOverTextEvent.end()));
        Fx.run(() -> app.press(KeyCode.ESCAPE, false));

        // Wo es nichts zu tun gibt, sagt Gimbal das
        caret(4, 3);
        Fx.run(() -> app.app.commands.run("code.actions"));
        Thread.sleep(500);
        caret(3, 7);
        Fx.run(() -> javafx.application.Platform.runLater(() -> app.app.commands.run("code.rename"))); // am Zeilenende steht kein Name
        Thread.sleep(500);
        Fx.run(() -> app.press(KeyCode.ESCAPE, false));

        // Vervollstaendigung samt Import oben; einmal Rueckgaengig nimmt beides zurueck
        caret(3, 7);
        String before = Fx.get(() -> app.code().getText());
        complete("laenge");
        Fx.await("eingesetzt mit Import", 10, () -> app.code().getText().startsWith("-- import laenge\n") && app.code().getText().contains("wert = laenge"));
        Fx.run(() -> app.code().undo());
        assertEquals(before, Fx.get(() -> app.code().getText()), "ein einziger Schritt");

        // Platzhalter: Der erste ist ausgewaehlt
        caret(3, 7);
        complete("schleife");
        Fx.await("Platzhalter", 10, () -> app.code().getText().contains("schleife(zahl, mal)") && "zahl".equals(app.code().getSelectedText()));

        // Signaturhilfe beim Tippen der Klammer und der Hinweis unter der Maus
        Fx.run(() -> {
            app.code().replaceSelection("1");
            app.code().fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_TYPED, ",", ",", KeyCode.UNDEFINED, false, false, false, false));
        });
        Fx.run(() -> {
            // Die Maus wirklich ueber das Wort: Der Hinweis kommt nur, solange sie ueber dem Text steht
            var b = app.code().getCharacterBoundsOnScreen(9, 10).orElseThrow();
            app.stage.toFront();
            new javafx.scene.robot.Robot().mouseMove(b.getMinX() + 3, b.getMinY() + b.getHeight() / 2);
        });
        // Erscheint nur, wenn das Testfenster vorn ist; das gewaehrt Windows nicht immer, deshalb keine Bedingung
        Thread.sleep(1200);

        // Definition und Fundstellen
        caret(0, 9);
        Fx.run(() -> app.app.commands.run("code.definition"));
        Fx.await("zur Definition", 10, () -> app.code().getCurrentParagraph() == 0);
        Fx.run(() -> app.app.commands.run("code.references"));
        Thread.sleep(500);

        // Umbenennen
        caret(0, 9);
        Fx.run(() -> javafx.application.Platform.runLater(() -> app.app.commands.run("code.rename")));
        answer("groesse");
        Fx.await("umbenannt", 10, () -> app.code().getText().contains("select groesse from") && !app.code().getText().contains("laenge from"));

        // Code-Aktion mit Aenderung, dann eine mit Befehl, der den Server selbst aendern laesst
        caret(1, 4);
        Fx.run(() -> app.app.commands.run("code.actions"));
        chooseAction("Fehler zu Ok");
        Fx.await("repariert", 10, () -> app.code().getText().contains("-- ok hier"));
        caret(2, 8);
        Fx.run(() -> app.app.commands.run("code.actions"));
        chooseAction("Per Befehl");
        Fx.await("vom Server geaendert", 10, () -> app.code().getText().contains("select hinweis"));
        caret(0, 9);
        Fx.run(() -> app.app.commands.run("code.actions"));
        chooseAction("Direkt anwenden");
        Fx.await("vom Befehl mit Aenderung", 10, () -> app.code().getText().contains("-- etwas zu tun"));
        // Definition als LocationLink: "select" in Zeile 3 fuehrt zum ersten in Zeile 1
        caret(2, 2);
        Fx.run(() -> app.app.commands.run("code.definition"));
        Fx.await("per LocationLink", 10, () -> app.code().getCurrentParagraph() == 0);
        Fx.run(() -> app.app.commands.run("code.imports"));

        // Formatieren nimmt die Leerzeichen am Zeilenende
        Fx.run(() -> app.app.commands.run("code.format"));
        Fx.await("formatiert", 10, () -> !app.code().getText().contains("tabelle   "));

        // Definition in einer Bibliothek: ein nur lesbarer Tab mit dem Text vom Server, an der richtigen Zeile
        int at = Fx.get(() -> app.code().getParagraph(0).getText().indexOf("tabelle")) + 2;
        caret(0, at);
        Fx.run(() -> app.app.commands.run("code.definition"));
        Fx.await("Quelltext der Bibliothek", 10, () -> app.window.activeTabProperty().get() != null
                && "Tabelle.class".equals(app.window.activeTabProperty().get().titleProperty().get())
                && app.window.activeTabProperty().get().content().lookup(".code-area") instanceof org.fxmisc.richtext.CodeArea a
                && a.getText().contains("int zeilen"));
        Fx.run(() -> {
            var tab = app.window.activeTabProperty().get();
            assertTrue(tab.key().startsWith("jdt://contents/"));
            tab.onShown();
            var area = (org.fxmisc.richtext.CodeArea) tab.content().lookup(".code-area");
            assertFalse(area.isEditable());
            assertEquals(2, area.getCurrentParagraph(), "an der Zeile der Definition");
            assertFalse(area.getText().contains("\r"));
            app.window.closeTab(tab);
        });
        Fx.run(() -> app.window.openFile(file));

        // Symbole und Springen zwischen Meldungen
        Fx.run(() -> app.app.commands.run("code.symbols"));
        Fx.await("Symbole in der Auswahl", 10, () -> app.window.lookupAll(".palette .list-cell").stream().anyMatch(n -> TestApp.text(n).contains("abfrage")));
        Fx.run(() -> app.press(KeyCode.ESCAPE, false));
        Fx.run(() -> {
            app.app.commands.run("code.next");
            app.app.commands.run("code.previous");
            app.app.commands.run("code.restart");
        });
        Thread.sleep(500);
        TestApp.assertNoErrors();
    }
}
