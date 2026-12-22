package dev.gimbal;

import dev.gimbal.editor.EditorTab;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Der Vim-Modus im echten Editor, mit Tasten wie von der Tastatur: Makro mit Enter, Rueckschritt und Pfeilen,
 * Scrollen, Einruecken, Kommentar, Zwischenablage, Blockauswahl, Befehle wie ":e", ":w" und "ZZ".
 */
class VimEditorTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":6,\"editor\":{\"vim\":true}}");
    }

    @AfterAll
    static void stop() throws Exception {
        Fx.run(() -> app.app.settings.update(s -> s.editor.vim = false));
        app.close();
    }

    private static void type(String keys) throws Exception {
        Fx.run(() -> {
            for (char c : keys.toCharArray()) {
                app.code().fireEvent(new KeyEvent(KeyEvent.KEY_TYPED, String.valueOf(c), "", KeyCode.UNDEFINED, false, false, false, false));
            }
        });
    }

    private static void press(KeyCode code) throws Exception {
        Fx.run(() -> app.code().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)));
    }

    /** Eine Taste mit Strg direkt an Vim; Strg-Kuerzel nimmt der Editor nur mit Fokus im Fenster an. */
    private static void vimKey(String key) throws Exception {
        Fx.run(() -> {
            Field f = EditorTab.class.getDeclaredField("vim");
            f.setAccessible(true);
            Object keys = f.get(app.active());
            Field v = keys.getClass().getDeclaredField("vim");
            v.setAccessible(true);
            Object vim = v.get(keys);
            Method m = vim.getClass().getDeclaredMethod("key", String.class);
            m.setAccessible(true);
            m.invoke(vim, key);
        });
    }

    private static String text() throws Exception {
        return Fx.get(() -> app.code().getText());
    }

    @Test
    void keysThroughTheEditor() throws Exception {
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 80; i++) many.append("    zeile ").append(i).append('\n');
        Path file = Files.writeString(dir.resolve("Vim.java"), "class Vim {\n" + many + "}\n");
        Path other = Files.writeString(dir.resolve("anders.txt"), "anders\n");
        Fx.run(() -> app.window.openFile(file));
        Fx.await("offen", 10, () -> app.active() instanceof EditorTab && app.code().getLength() > 0);
        Fx.run(() -> {
            app.code().requestFocus();
            app.code().moveTo(1, 0);
        });

        // Makro: am Zeilenende tippen, Enter, Rueckschritt, Pfeile, Entfernen; dann abspielen
        type("qaA");
        type("XY");
        press(KeyCode.ENTER);
        type("z");
        press(KeyCode.BACK_SPACE);
        press(KeyCode.LEFT);
        press(KeyCode.RIGHT);
        press(KeyCode.DELETE);
        press(KeyCode.ESCAPE);
        type("q");
        assertTrue(text().contains("zeile 0XY"), text().substring(0, 60));
        type("j@a");
        Fx.await("abgespielt: " + text().substring(0, 120), 5, () -> app.code().getText().split("XY", -1).length >= 3);

        // Scrollen, Tab, Einruecken und zurueck, Kommentar
        type("50Gzt");
        type("zz");
        type("zb");
        vimKey("<C-e>");
        vimKey("<C-y>");
        press(KeyCode.TAB);
        type(">>");
        type("<<");
        type("gcc");
        Fx.await("auskommentiert", 5, () -> app.code().getText().contains("//"));
        type("gcc");

        // Zwischenablage ueber das Register +
        type("gg\"+yy");
        Fx.await("kopiert", 5, () -> "class Vim {\n".equals(javafx.scene.input.Clipboard.getSystemClipboard().getString()));
        type("G\"+p");

        // Blockauswahl: zwei Zeilen, drei Spalten, loeschen
        type("3G0");
        vimKey("<C-v>");
        type("jll");
        Thread.sleep(200);
        type("d");
        press(KeyCode.ESCAPE);

        // Befehle: eine andere Datei oeffnen, eine ungueltige, speichern, speichern und schliessen
        type(":e anders.txt");
        press(KeyCode.ENTER);
        Fx.await("andere Datei", 10, () -> app.active() instanceof EditorTab e && e.file().equals(other));
        Fx.run(() -> app.window.openFile(file));
        Fx.await("zurueck", 10, () -> app.active() instanceof EditorTab e && e.file().equals(file));
        Fx.run(() -> app.code().requestFocus());
        type(":e a\u0000b");
        press(KeyCode.ENTER);
        type(":w");
        press(KeyCode.ENTER);
        Fx.await("gespeichert", 10, () -> {
            try {
                return Files.readString(file).contains("XY");
            } catch (java.io.IOException e) {
                return false;
            }
        });
        type("ZZ");
        Fx.await("geschlossen", 10, () -> app.window.tabs().stream().noneMatch(t -> t instanceof EditorTab e && e.file().equals(file)));
        app.reset();
        TestApp.assertNoErrors();
    }
}
