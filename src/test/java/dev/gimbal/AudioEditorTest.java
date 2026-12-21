package dev.gimbal;

import dev.gimbal.media.AudioEditor;
import dev.gimbal.media.Wavs;
import dev.gimbal.viewer.MediaTab;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Slider;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioSystem;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Ton bearbeiten in der echten App. Die Aufnahme ist 4 s lang und fast unhoerbar leise. */
class AudioEditorTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp test;
    private Path file;

    @BeforeAll
    static void launch() throws Exception {
        test = TestApp.start(dir, "{\"lsp\":{\"enabled\":false},\"appearance\":{\"animations\":false}}");
    }

    @AfterAll
    static void close() throws Exception {
        test.close();
    }

    @BeforeEach
    void openEditor() throws Exception {
        file = Wavs.write(Files.createTempFile(dir, "ton", ".wav"), 8000, 16, 1, 4, t -> t > 1.5 && t < 3 ? 0 : 0.01 * Wavs.sine(300, t));
        Fx.run(() -> test.window.openFile(file));
        Fx.await("Ton offen", 10, () -> test.active() instanceof MediaTab);
        Fx.run(() -> button("Edit").fire());
        Fx.await("Editor", 10, () -> test.active() instanceof MediaTab t && t.editing());
        Fx.run(() -> {
            test.window.applyCss();
            test.window.layout();
        });
    }

    @AfterEach
    void leave() throws Exception {
        if (Fx.get(() -> test.active() instanceof MediaTab t && t.editing())) {
            while (!Fx.get(() -> button("Undo").isDisabled())) command("undo");
        }
        test.reset();
    }

    private static Button button(String name) {
        return test.active().content().lookupAll(".button").stream().map(Button.class::cast)
                .filter(b -> name.equals(b.getText()) || b.getAccessibleText() != null && b.getAccessibleText().startsWith(name))
                .findFirst().orElseThrow(() -> new AssertionError("kein Knopf " + name));
    }

    private static void click(String name) throws Exception {
        Fx.run(() -> button(name).fire());
    }

    private static void command(String name) throws Exception {
        Fx.run(() -> test.app.commands.run("media." + name));
    }

    private static Node wave() {
        return test.active().content().lookup(".wave-view");
    }

    private static void press(KeyCode code) throws Exception {
        Fx.run(() -> wave().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)));
    }

    /** Zieht ueber die Wellenform, Angaben als Anteil der Breite. */
    private static void drag(double from, double to) throws Exception {
        Fx.run(() -> {
            var b = wave().localToScene(wave().getLayoutBounds());
            double y = b.getCenterY();
            TestApp.mouse(wave(), MouseEvent.MOUSE_PRESSED, b.getMinX() + from * b.getWidth(), y);
            if (from != to) TestApp.mouse(wave(), MouseEvent.MOUSE_DRAGGED, b.getMinX() + to * b.getWidth(), y);
            TestApp.mouse(wave(), MouseEvent.MOUSE_RELEASED, b.getMinX() + to * b.getWidth(), y);
        });
    }

    private static void assertShows(String text) throws Exception {
        Fx.await(text, 5, () -> TestApp.text(test.active().content()).contains(text));
    }

    private static Button dialogButton(String text) {
        return Window.getWindows().stream().filter(w -> w.getScene() != null && w.getScene().getRoot() instanceof DialogPane)
                .flatMap(w -> w.getScene().getRoot().lookupAll(".button").stream()).map(Button.class::cast)
                .filter(b -> text.equals(b.getText())).findFirst().orElse(null);
    }

    private static void answer(Runnable action, String button) throws Exception {
        javafx.application.Platform.runLater(action);
        Fx.await("Rueckfrage " + button, 5, () -> dialogButton(button) != null);
        Fx.run(() -> dialogButton(button).fire());
    }

    private static double seconds(Path wav) throws Exception {
        AudioFileFormat f = AudioSystem.getAudioFileFormat(wav.toFile());
        return f.getFrameLength() / f.getFormat().getFrameRate();
    }

    @Test
    void cutsWithMouseAndKeysAndSaves() throws Exception {
        drag(0.25, 0.5);
        assertShows("selected 0:01.0");
        press(KeyCode.DELETE);
        assertShows("/ 0:03.0");
        press(KeyCode.DELETE); // nichts mehr ausgewaehlt
        command("undo");
        assertShows("/ 0:04.0");
        command("redo");
        assertTrue(Fx.get(() -> test.active().modifiedProperty().get()));
        answer(() -> test.app.commands.run("media.save"), "Overwrite");
        Fx.await("wieder im Betrachter", 10, () -> test.active() instanceof MediaTab t && !t.editing());
        assertEquals(3, seconds(file), 0.05);
    }

    @Test
    void selectsWithKeysAndKeepsOnlyThat() throws Exception {
        drag(0.5, 0.5);
        press(KeyCode.I);
        assertShows("selected 0:02.0");
        drag(0.75, 0.75);
        press(KeyCode.O);
        assertShows("selected 0:03.0");
        click("Keep only");
        assertShows("/ 0:03.0");
        drag(0, 1);
        press(KeyCode.DELETE);
        assertShows("/ 0:03.0"); // alles loeschen geht nicht
        press(KeyCode.ESCAPE);
        Fx.run(() -> assertTrue(button("Keep only").isDisabled()));
    }

    @Test
    void zoomsAndScrolls() throws Exception {
        Fx.run(() -> {
            for (double delta : new double[]{40, 40, 40, -40}) Event.fireEvent(wave(), scroll(delta, false));
            Event.fireEvent(wave(), scroll(-40, true));
        });
        drag(0, 1);
        Fx.run(() -> assertFalse(TestApp.text(test.active().content()).contains("selected 0:04.0"), "gezoomt: nur ein Ausschnitt"));
        drag(0.5, 0.5);
        press(KeyCode.L);
        press(KeyCode.L);
        assertShows("0:04.0 / 0:04.0");
        press(KeyCode.J);
        assertShows("0:00.0 / 0:04.0");
    }

    private static ScrollEvent scroll(double delta, boolean shift) {
        return new ScrollEvent(ScrollEvent.SCROLL, 100, 50, 100, 50, shift, false, false, false, false, false, 0, delta, 0, delta,
                ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null);
    }

    @Test
    void changesTheSound() throws Exception {
        click("Fade in");
        click("Fade out");
        Fx.run(() -> ((Slider) test.active().content().lookup(".slider")).setValue(-6));
        assertShows("-6.0 dB");
        click("Normalize");
        Fx.await("lauter", 10, () -> ((Slider) test.active().content().lookup(".slider")).getValue() > 10);
        click("Shorten pauses");
        assertShows("/ 0:03.2");
        for (int i = 0; i < 5; i++) command("undo");
        Fx.run(() -> assertTrue(button("Undo").isDisabled(), "fuenf Schritte"));
        assertShows("+0.0 dB");
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIf("dev.gimbal.media.Films#available")
    void changesSoundAndSpeed() throws Exception {
        drag(0.5, 0.75);
        press(KeyCode.DELETE);
        assertShows("/ 0:03.0");
        command("sound");
        layout();
        Fx.run(() -> slider("Bass").setValue(0.5));
        settle();
        Fx.run(() -> assertEquals(0.5, slider("Bass").getValue()));
        Fx.run(() -> slider("Speed").setValue(2));
        settle();
        assertShows("/ 0:01.5");
        command("undo");
        settle();
        assertShows("/ 0:03.0");
        Fx.run(() -> assertEquals(1, slider("Speed").getValue()));
        command("redo");
        settle();
        answer(() -> test.app.commands.run("media.save"), "Overwrite");
        Fx.await("gespeichert", 10, () -> test.active() instanceof MediaTab t && !t.editing());
        assertEquals(1.5, seconds(file), 0.01);
    }

    private static void layout() throws Exception {
        Fx.run(() -> {
            test.window.applyCss();
            test.window.layout();
        });
    }

    private static void settle() throws Exception {
        Fx.await("gerechnet", 15, () -> !test.active().content().lookup(".audio-editor").isDisabled());
    }

    private static Slider slider(String name) {
        return test.active().content().lookupAll(".slider").stream().map(Slider.class::cast)
                .filter(s -> name.equals(s.getAccessibleText())).findFirst().orElseThrow(() -> new AssertionError("kein Regler " + name));
    }

    @Test
    void savesParts() throws Exception {
        drag(0.25, 0.25);
        press(KeyCode.S);
        click("Save parts …");
        String name = file.getFileName().toString().replace(".wav", "");
        Path second = file.resolveSibling(name + "-2.wav");
        Fx.await("zwei Teile", 10, () -> Files.exists(second));
        assertEquals(1, seconds(file.resolveSibling(name + "-1.wav")), 0.05);
        assertEquals(3, seconds(second), 0.05);
        answer(() -> button("Save parts …").fire(), "Overwrite");
    }

    @Test
    void savesACopyAndAsksBeforeClosing() throws Exception {
        click("Fade in");
        answer(() -> test.window.closeTab(test.active()), "Cancel");
        assertTrue(Fx.get(() -> ((MediaTab) test.active()).editing()));
        answer(() -> button("Cancel").fire(), "Discard");
        Fx.await("Betrachter", 5, () -> !((MediaTab) test.active()).editing());
        Fx.run(() -> test.app.commands.run("media.edit"));
        Fx.await("Editor", 10, () -> ((MediaTab) test.active()).editing());
        click("Fade in");
        Path copy = dir.resolve("kopie.wav");
        Fx.run(() -> ((AudioEditor) test.active().content().lookup(".audio-editor")).write(copy));
        Fx.await("Kopie offen", 10, () -> test.active() instanceof MediaTab t && t.file().equals(copy));
        Fx.run(() -> test.window.openFile(file));
        Fx.run(() -> test.app.commands.run("media.edit"));
        Fx.await("Editor", 10, () -> ((MediaTab) test.active()).editing());
        click("Fade in");
        answer(() -> test.window.closeTab(test.active()), "Save");
        Fx.await("Tab zu", 5, () -> !(test.active() instanceof MediaTab t && t.file().equals(file)));
        assertEquals(4, seconds(file), 0.01);
    }

    @Test
    void playsTheSelection() throws Exception {
        drag(0.1, 0.2);
        press(KeyCode.SPACE);
        // Ohne Lautsprecher, etwa auf einem Server, meldet Gimbal das und bleibt bedienbar
        Fx.await("fertig", 15, () -> ((org.kordamp.ikonli.javafx.FontIcon) button("Play").getGraphic()).getIconLiteral().equals("fth-play"));
        press(KeyCode.SPACE);
        press(KeyCode.L);
        press(KeyCode.K);
        press(KeyCode.SPACE);
        Fx.run(() -> test.app.commands.run("home.open"));
    }

    @Test
    void brokenFilesSayWhyNot() throws Exception {
        Path mp3 = Files.writeString(dir.resolve("lied.mp3"), "kein Ton");
        Fx.run(() -> {
            test.window.openFile(mp3);
            test.app.commands.run("media.edit");
        });
        // Ohne FFmpeg heisst es, dass es fehlt, mit FFmpeg, dass die Datei kaputt ist
        Fx.await("Meldung", 10, () -> TestApp.text(test.stage.getScene().getRoot()).matches("(?s).*(FFmpeg is missing|Can't edit lied.mp3).*"));
        assertFalse(Fx.get(() -> ((MediaTab) test.active()).editing()));
        Path broken = Files.writeString(dir.resolve("kaputt.wav"), "kein Ton");
        Fx.run(() -> {
            test.window.openFile(broken);
            test.app.commands.run("media.edit");
        });
        Fx.await("Meldung", 5, () -> TestApp.text(test.stage.getScene().getRoot()).contains("Can't edit kaputt.wav"));
        Fx.run(() -> test.window.openFile(file));
    }
}
