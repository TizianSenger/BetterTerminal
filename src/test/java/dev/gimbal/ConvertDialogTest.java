package dev.gimbal;

import dev.gimbal.media.ConvertDialog;
import dev.gimbal.media.Films;
import dev.gimbal.viewer.ImageTab;
import dev.gimbal.viewer.MediaTab;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.ListView;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Umwandeln in der echten App: Dialog ausfuellen, bestaetigen, die neue Datei pruefen. Braucht FFmpeg. */
@EnabledIf("dev.gimbal.media.Films#available")
class ConvertDialogTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp test;
    private static Path film;

    @BeforeAll
    static void launch() throws Exception {
        film = Films.film(dir.resolve("film.mp4"));
        test = TestApp.start(dir, "{\"lsp\":{\"enabled\":false},\"appearance\":{\"animations\":false}}");
    }

    @AfterAll
    static void close() throws Exception {
        test.close();
    }

    @AfterEach
    void leave() throws Exception {
        test.reset();
    }

    private static Parent dialog() {
        return Window.getWindows().stream().filter(w -> w.getScene() != null && w.getScene().getRoot() instanceof DialogPane)
                .map(w -> w.getScene().getRoot()).findFirst().orElse(null);
    }

    private static Button button(String text) {
        return dialog().lookupAll(".button").stream().map(Button.class::cast).filter(b -> text.equals(b.getText())).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<Object> box(String name) {
        return (ComboBox<Object>) dialog().lookupAll(".combo-box").stream().filter(c -> name.equals(c.getAccessibleText())).findFirst().orElseThrow();
    }

    private static void choose(String box, String value) {
        ComboBox<Object> b = box(box);
        b.setValue(b.getItems().stream().filter(v -> v.toString().contains(value)).findFirst().orElseThrow());
    }

    /** Oeffnet den Dialog, laesst fill ihn ausfuellen und druckt auf den Knopf. */
    private static void convert(Runnable open, Consumer<Parent> fill, String button) throws Exception {
        javafx.application.Platform.runLater(open);
        Fx.await("Dialog", 5, () -> dialog() != null);
        Fx.run(() -> {
            fill.accept(dialog());
            button(button).fire();
        });
    }

    @Test
    void convertsTheOpenVideo() throws Exception {
        Fx.run(() -> test.window.openFile(film));
        convert(() -> test.app.commands.run("media.convert"), d -> {
            assertTrue(TestApp.text(d).contains("without any loss"));
            assertTrue(box("Format").getValue().toString().startsWith("MOV"), "das erste andere Format ist vorgewaehlt");
        }, "Convert");
        Path mov = dir.resolve("film.mov");
        Fx.await("umgewandelt und offen", 30, () -> test.active() instanceof MediaTab t && t.file().equals(mov));
        assertEquals("320x240, 4 s, sound", Films.describe(mov));
    }

    @Test
    void joinsVideos() throws Exception {
        Path other = Films.convert(film, dir.resolve("zweiter.mkv"));
        convert(() -> ConvertDialog.open(test.app, List.of(film, other, dir.resolve("text.txt"))), d -> {
            ListView<?> files = (ListView<?>) d.lookup(".list-view");
            assertEquals(2, files.getItems().size(), "der Text zaehlt nicht");
            files.getSelectionModel().clearAndSelect(1);
            button("Up").fire();
            assertEquals(other, files.getItems().get(0));
            choose("Format", "WebM");
            ((CheckBox) d.lookupAll(".check-box").stream().filter(c -> ((CheckBox) c).getText().startsWith("Join")).findFirst().orElseThrow()).fire();
            choose("Resolution", "480");
            assertFalse(box("Look").isVisible());
            assertTrue(d.lookupAll(".check-box").stream().noneMatch(c -> ((CheckBox) c).getText().contains("4K") && c.isVisible()), "beim Zusammenfuegen nicht");
            assertTrue(box("Transition").isVisible(), "beim Zusammenfuegen ein Uebergang zur Wahl");
            box("Transition").setValue(1.0);
            assertEquals("Crossfade, 1 s", box("Transition").getConverter().toString(1.0));
        }, "Convert");
        Path joined = dir.resolve("zweiter-joined.webm");
        Fx.await("ein Video", 60, () -> test.active() instanceof MediaTab t && t.file().equals(joined));
        assertEquals("320x240, 7 s, sound", Films.describe(joined), "zwei mal 4 s, 1 s Ueberblendung");
    }

    @Test
    void convertsPicturesWithALook() throws Exception {
        Path a = dir.resolve("a.png");
        Path b = dir.resolve("b.png");
        BufferedImage red = new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < 400; i++) red.setRGB(i % 20, i / 20, 0xC03020);
        ImageIO.write(red, "png", a.toFile());
        Files.writeString(b, "kein Bild");
        convert(() -> ConvertDialog.open(test.app, List.of(a, b)), d -> {
            choose("Format", "JPEG");
            choose("Look", "name=Black & white");
        }, "Convert");
        Path made = dir.resolve("a.jpg");
        Fx.await("offen", 20, () -> test.active() instanceof ImageTab t && t.file().equals(made));
        int p = ImageIO.read(made.toFile()).getRGB(10, 10);
        assertEquals(p >> 16 & 0xFF, p & 0xFF, 3, "schwarzweiss");
        Fx.await("die kaputte wird genannt", 5, () -> TestApp.text(test.stage.getScene().getRoot()).contains("b.png"));
    }

    @Test
    void canBeCancelledAndSaysWhatItNeeds() throws Exception {
        convert(() -> ConvertDialog.open(test.app, List.of(film, film.resolveSibling("zwei.mp4"))), d -> button("Remove").fire(), "Cancel");
        Fx.run(() -> test.app.commands.run("media.convert"));
        Fx.await("Hinweis", 5, () -> TestApp.text(test.stage.getScene().getRoot()).contains("Choose an image, a video or a sound file."));
        Fx.run(() -> test.app.commands.run("media.stopConverting"));
        Fx.await("Hinweis", 5, () -> TestApp.text(test.stage.getScene().getRoot()).contains("Nothing is being converted"));
        Path big = dir.resolve("lang.mp4");
        Films.longFilm(big);
        convert(() -> ConvertDialog.open(test.app, List.of(big)), d -> choose("Format", "WebM"), "Convert");
        Thread.sleep(500);
        Fx.run(() -> test.app.commands.run("media.stopConverting"));
        Fx.await("angehalten", 10, () -> test.app.activity.recent().stream().anyMatch(e -> e.text().equals("Stopped converting")));
        assertFalse(Files.exists(dir.resolve("lang.webm")));
    }
}
