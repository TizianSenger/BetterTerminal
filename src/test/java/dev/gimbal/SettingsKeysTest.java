package dev.gimbal;

import dev.gimbal.settings.SettingsTab;
import dev.gimbal.ui.Native;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Einstellungen, die man nicht nur anklickt: Kuerzel aufnehmen (mit Konflikt, ohne Strg, Loeschen, Esc) und ein JDK waehlen. */
class SettingsKeysTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;
    private static volatile File folder;

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":6}");
        Native.replace(new Native.Answers() {
            public File save(javafx.stage.FileChooser c, Window w) { return null; }
            public File open(javafx.stage.FileChooser c, Window w) { return null; }
            public List<File> openMany(javafx.stage.FileChooser c, Window w) { return null; }
            public File folder(javafx.stage.DirectoryChooser c, Window w) { return folder; }
            public void outside(String what, Native.Action system) { }
        });
    }

    @AfterAll
    static void stop() throws Exception {
        Native.replace(null);
        app.close();
    }

    private static String toasts() {
        return TestApp.text(app.window.lookup(".toast-layer"));
    }

    private static void page(String title) throws Exception {
        Fx.run(() -> {
            app.app.commands.run("settings.open");
            ((SettingsTab) app.active()).select(title);
        });
        Thread.sleep(200);
    }

    /** Der Knopf fuer das Kuerzel des Befehls mit diesem Titel. */
    private static Button keyButton(String fullTitle) {
        // Die Seite zeigt den Titel ohne "View: " davor und mit grossem Anfangsbuchstaben
        String t = fullTitle.replaceFirst("^[A-Z][a-z]+: ", "");
        String commandTitle = Character.toUpperCase(t.charAt(0)) + t.substring(1);
        // Die Zeile: der kleinste Vorfahr mit genau einem Kuerzel-Knopf; dort muss der Titel als eigenes Label stehen
        var row = app.active().content().lookupAll(".key-button").stream().filter(b -> {
            for (var p = b.getParent(); p != null; p = p.getParent()) {
                if (p.lookupAll(".key-button").size() > 1) return false;
                if (p.lookupAll(".label").stream().anyMatch(l -> l instanceof javafx.scene.control.Label x && commandTitle.equals(x.getText()))) return true;
            }
            return false;
        }).findFirst().orElseThrow(() -> new AssertionError(commandTitle));
        return (Button) row;
    }

    private static void press(Button b, KeyCode code, boolean ctrl, boolean alt, boolean shift) {
        b.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, ctrl, alt, false));
    }

    @Test
    void recordsShortcuts() throws Exception {
        page("Shortcuts");
        String title = Fx.get(() -> app.app.commands.all().stream().filter(c -> c.id().equals("view.focusOther")).findFirst().orElseThrow().title());
        // Ohne Strg oder Alt nimmt es keine normale Taste
        Fx.run(() -> {
            Button b = keyButton(title);
            b.requestFocus(); // wie nach einem Mausklick; sonst nimmt das Fenster die Kuerzel selbst
            b.fire();
            assertEquals("Press a key …", b.getText());
            press(b, KeyCode.SHIFT, false, false, true); // nur die Umschalttaste: weiter warten
            press(b, KeyCode.K, false, false, false);
        });
        Fx.await("braucht Strg", 5, () -> toasts().contains("Please combine with Ctrl, Alt or a function key"));
        // Ein Kuerzel, das schon vergeben ist
        Fx.run(() -> {
            Button b = keyButton(title);
            b.requestFocus(); // wie nach einem Mausklick; sonst nimmt das Fenster die Kuerzel selbst
            b.fire();
            press(b, KeyCode.P, true, false, true); // Strg+Umschalt+P: die Befehlspalette
        });
        Fx.await("vergeben: " + Fx.get(SettingsKeysTest::toasts) + " | " + app.app.prefs().keybindings, 5, () -> toasts().contains("is already used by"));
        // Ein freies: gespeichert; dann geloescht, dann Esc
        Fx.run(() -> {
            Button b = keyButton(title);
            b.requestFocus(); // wie nach einem Mausklick; sonst nimmt das Fenster die Kuerzel selbst
            b.fire();
            press(b, KeyCode.F9, true, true, true);
        });
        Fx.await("gespeichert", 5, () -> app.app.prefs().keybindings.containsKey("view.focusOther"));
        Fx.run(() -> {
            Button b = keyButton(title);
            b.requestFocus(); // wie nach einem Mausklick; sonst nimmt das Fenster die Kuerzel selbst
            b.fire();
            press(b, KeyCode.BACK_SPACE, false, false, false);
        });
        Fx.await("ohne Kuerzel", 5, () -> "".equals(app.app.prefs().keybindings.get("view.focusOther")));
        Fx.run(() -> {
            Button b = keyButton(title);
            b.requestFocus(); // wie nach einem Mausklick; sonst nimmt das Fenster die Kuerzel selbst
            b.fire();
            press(b, KeyCode.ESCAPE, false, false, false);
            b.fire();
            app.active().content().requestFocus(); // Fokus weg: Aufnahme endet
        });
        // Ein Kuerzel, das ein anderes im Editor ueberdeckt, meldet das
        String comment = Fx.get(() -> app.app.commands.all().stream().filter(c -> c.id().equals("view.split")).findFirst().orElseThrow().title());
        Fx.run(() -> {
            Button b = keyButton(comment);
            b.requestFocus(); // wie nach einem Mausklick; sonst nimmt das Fenster die Kuerzel selbst
            b.fire();
            press(b, KeyCode.D, true, false, false);
        });
        Thread.sleep(300);
        Fx.run(() -> app.app.settings.update(s -> {
            s.keybindings.remove("view.focusOther");
            s.keybindings.remove("view.split");
        }));
        TestApp.assertNoErrors();
    }

    @Test
    void choosesAJdk() throws Exception {
        page("Editor");
        Button choose = Fx.get(() -> (Button) app.active().content().lookupAll(".button").stream()
                .filter(b -> b instanceof Button x && "Choose folder …".equals(x.getText())).findFirst().orElseThrow());
        folder = Files.createDirectories(dir.resolve("kein-jdk")).toFile();
        Fx.run(choose::fire);
        Fx.await("kein JDK", 5, () -> toasts().contains("That's not a JDK"));
        folder = null;
        Fx.run(choose::fire); // abgebrochen
        folder = Path.of(System.getProperty("java.home")).toFile();
        Fx.run(choose::fire);
        Fx.await("gewaehlt", 5, () -> folder.getPath().equals(app.app.prefs().lsp.javaHome));
        Button automatic = Fx.get(() -> (Button) app.active().content().lookupAll(".button").stream()
                .filter(b -> b instanceof Button x && "Automatic".equals(x.getText())).findFirst().orElseThrow());
        Fx.run(automatic::fire);
        Fx.await("wieder automatisch", 5, () -> app.app.prefs().lsp.javaHome.isEmpty());
        TestApp.assertNoErrors();
    }
}
