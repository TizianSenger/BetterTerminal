package dev.gimbal;

import dev.gimbal.media.Films;
import dev.gimbal.viewer.ImageTab;
import dev.gimbal.viewer.MediaTab;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Videos bearbeiten in der echten App. Das Video ist 4 s lang, 320 x 240, links rot, rechts blau. Braucht FFmpeg. */
@EnabledIf("dev.gimbal.media.Films#available")
class VideoEditorTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp test;
    private static Path master;
    private Path file;

    @BeforeAll
    static void launch() throws Exception {
        master = Films.film(dir.resolve("master.mp4"));
        test = TestApp.start(dir, "{\"lsp\":{\"enabled\":false},\"appearance\":{\"animations\":false}}");
    }

    @AfterAll
    static void close() throws Exception {
        test.close();
    }

    @BeforeEach
    void openEditor() throws Exception {
        file = Files.createTempDirectory(dir, "v").resolve("film.mp4");
        Files.copy(master, file);
        edit(file);
    }

    @AfterEach
    void leave() throws Exception {
        if (Fx.get(() -> test.active() instanceof MediaTab t && t.editing())) {
            while (!Fx.get(() -> button("Undo").isDisabled())) command("undo");
        }
        test.reset();
    }

    private static void edit(Path p) throws Exception {
        Fx.run(() -> test.window.openFile(p));
        Fx.await("offen", 10, () -> test.active() instanceof MediaTab t && t.file().equals(p));
        Fx.run(() -> test.app.commands.run("media.edit"));
        Fx.await("Editor", 20, () -> test.active() instanceof MediaTab t && t.editing());
        layout();
    }

    private static void layout() throws Exception {
        Fx.run(() -> {
            test.window.applyCss();
            test.window.layout();
        });
    }

    private static ButtonBase button(String name) {
        var all = test.active().content().lookupAll("*").stream().filter(ButtonBase.class::isInstance).map(ButtonBase.class::cast).toList();
        return all.stream().filter(b -> name.equals(b.getText())).findFirst()
                .or(() -> all.stream().filter(b -> b.getAccessibleText() != null && b.getAccessibleText().startsWith(name)).findFirst())
                .orElseThrow(() -> new AssertionError("kein Knopf " + name));
    }

    private static void click(String name) throws Exception {
        Fx.run(() -> button(name).fire());
        layout();
    }

    private static void command(String name) throws Exception {
        Fx.run(() -> test.app.commands.run("media." + name));
        layout();
    }

    private static Node find(String style) {
        return test.active().content().lookup(style);
    }

    private static void press(KeyCode code) throws Exception {
        Fx.run(() -> find(".wave-view").fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)));
    }

    /** Zieht ueber ein Element, Angaben als Anteil seiner Groesse. */
    private static void drag(String style, double x1, double y1, double x2, double y2) throws Exception {
        Fx.run(() -> {
            Node n = find(style);
            var b = n.localToScene(n.getLayoutBounds());
            TestApp.mouse(n, MouseEvent.MOUSE_PRESSED, b.getMinX() + x1 * b.getWidth(), b.getMinY() + y1 * b.getHeight());
            if (x1 != x2 || y1 != y2) TestApp.mouse(n, MouseEvent.MOUSE_DRAGGED, b.getMinX() + x2 * b.getWidth(), b.getMinY() + y2 * b.getHeight());
            TestApp.mouse(n, MouseEvent.MOUSE_RELEASED, b.getMinX() + x2 * b.getWidth(), b.getMinY() + y2 * b.getHeight());
        });
    }

    private static void select(double from, double to) throws Exception {
        drag(".wave-view", from, 0.5, to, 0.5);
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

    @Test
    void cutsAndOverwrites() throws Exception {
        select(0.25, 0.5);
        assertShows("selected 0:01.0");
        press(KeyCode.DELETE);
        assertShows("/ 0:03.0");
        answer(() -> test.app.commands.run("media.save"), "Overwrite");
        Fx.await("wieder im Betrachter", 30, () -> test.active() instanceof MediaTab t && !t.editing());
        assertEquals("320x240, 3 s, sound", Films.describe(file));
        try (var left = Files.list(file.getParent())) {
            assertEquals(1, left.count(), "keine Zwischendateien");
        }
    }

    @Test
    void cropsTurnsAndChangesSpeed() throws Exception {
        click("Crop");
        drag(".video-stage", 0.5, 0.5, 0.9, 0.9);
        assertFalse(Fx.get(() -> button("Undo").isDisabled()));
        click("Remove crop");
        Fx.run(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<Object> ratio = (ComboBox<Object>) find(".combo-box");
            ratio.setValue(ratio.getItems().get(1)); // 1:1
        });
        drag(".video-stage", 0.5, 0.5, 0.52, 0.5); // den Rahmen verschieben
        press(KeyCode.ESCAPE);
        Fx.run(() -> assertFalse(((ToggleButton) button("Crop")).isSelected()));
        click("Rotate");
        Fx.run(() -> test.active().content().lookupAll(".combo-box").stream().map(ComboBox.class::cast)
                .filter(c -> "Speed".equals(c.getAccessibleText())).forEach(c -> speed(c, 2.0)));
        click("Mute");
        answer(() -> test.app.commands.run("media.save"), "Overwrite");
        Fx.await("wieder im Betrachter", 30, () -> test.active() instanceof MediaTab t && !t.editing());
        assertEquals("240x240, 2 s, silent", Films.describe(file));
    }

    @SuppressWarnings("unchecked")
    private static void speed(ComboBox<?> box, double value) {
        ((ComboBox<Double>) box).setValue(value);
    }

    @Test
    void playsOverTheCut() throws Exception {
        select(0.2, 0.8);
        press(KeyCode.DELETE);
        assertShows("/ 0:01.6");
        select(0, 0);
        press(KeyCode.SPACE);
        Fx.await("bis zum Ende", 20, () -> TestApp.text(find(".media-bar")).contains("0:01.6 / 0:01.6"));
        press(KeyCode.J);
        assertShows("0:00.0 / 0:01.6");
        press(KeyCode.L);
        press(KeyCode.I);
        press(KeyCode.O);
        press(KeyCode.ESCAPE);
        press(KeyCode.K);
    }

    @Test
    void savesAFrameAndOpensItAsImage() throws Exception {
        select(0.5, 0.5);
        click("Save this frame");
        Fx.await("als Bild", 15, () -> test.active() instanceof ImageTab t && t.file().getFileName().toString().equals("film-frame.png"));
        Fx.run(() -> test.window.openFile(file));
        select(1, 1); // auch ganz am Ende gibt es ein Bild
        click("Save this frame");
        Fx.await("zweites Bild", 15, () -> test.active() instanceof ImageTab t && t.file().getFileName().toString().equals("film-frame-2.png"));
        Fx.run(() -> test.window.openFile(file));
    }

    @Test
    void showsTheExportCommand() throws Exception {
        command("saveAs");
        assertShows("Quick and without loss");
        click("Copy command");
        Fx.run(() -> assertTrue(javafx.scene.input.Clipboard.getSystemClipboard().getString().startsWith("ffmpeg -ss 0.000 -i ")));
        click("Rotate");
        assertShows("encoded again");
        command("saveAs");
        Fx.run(() -> assertNull(find(".media-panel")));
    }

    @Test
    void savesWhileClosing() throws Exception {
        click("Rotate");
        answer(() -> test.window.closeTab(test.active()), "Cancel");
        answer(() -> button("Cancel").fire(), "Discard");
        Fx.await("Betrachter", 5, () -> !((MediaTab) test.active()).editing());
        edit(file);
        click("Rotate");
        answer(() -> test.window.closeTab(test.active()), "Save");
        Fx.await("Tab schliesst sich", 30, () -> !(test.active() instanceof MediaTab));
        assertEquals("240x320, 4 s, sound", Films.describe(file));
    }

    @Test
    void convertsWhatJavaFxCannotPlay() throws Exception {
        test.reset();
        Path mkv = Films.convert(master, dir.resolve("aufnahme.mkv"));
        Fx.run(() -> test.window.openFile(mkv));
        Fx.await("spielt", 20, () -> test.active() instanceof MediaTab t && "PLAYING".equals(t.status()));
        edit(mkv);
        click("Rotate");
        command("save"); // MKV wird nie ueberschrieben
        assertShows("Choose name");
    }

    @Test
    void editsOtherSoundFormats() throws Exception {
        test.reset();
        Path mp3 = Films.convert(master, dir.resolve("lied.mp3"));
        edit(mp3);
        select(0, 0.5);
        press(KeyCode.DELETE);
        assertShows("/ 0:02.0");
        answer(() -> test.app.commands.run("media.save"), "Overwrite");
        Fx.await("gespeichert", 20, () -> test.active() instanceof MediaTab t && !t.editing());
        assertEquals("2 s, sound", Films.describe(mp3));
        for (String name : new String[]{"lied.ogg", "lied.flac", "lied.m4a"}) {
            Path other = Films.convert(master, dir.resolve(name));
            edit(other);
            click("Fade in");
            answer(() -> test.app.commands.run("media.save"), "Overwrite");
            Fx.await("gespeichert", 20, () -> test.active() instanceof MediaTab t && !t.editing());
            assertEquals("4 s, sound", Films.describe(other), name);
        }
    }
}
