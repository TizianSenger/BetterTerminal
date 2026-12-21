package dev.gimbal;

import dev.gimbal.media.ImageEditor;
import dev.gimbal.media.ImageFiles;
import dev.gimbal.ui.ClipboardImage;
import dev.gimbal.ui.ImageStage;
import dev.gimbal.viewer.ImageTab;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.DialogPane;
import javafx.scene.control.MenuButton;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Bilder bearbeiten in der echten App: mit Maus und Tasten, bis zur gespeicherten Datei. */
class ImageEditorTest {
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

    /** 200 x 100, links weiss, rechts blau. */
    @BeforeEach
    void openEditor() throws Exception {
        BufferedImage img = new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 100, 100);
        g.setColor(Color.BLUE);
        g.fillRect(100, 0, 100, 100);
        g.dispose();
        file = Files.createTempFile(dir, "bild", ".png");
        ImageIO.write(img, "png", file.toFile());
        open(file);
    }

    @AfterEach
    void leave() throws Exception {
        if (Fx.get(() -> test.active() instanceof ImageTab t && t.editing())) {
            while (!Fx.get(() -> button("Undo (Ctrl+Z)").isDisabled())) command("undo");
        }
        test.reset();
    }

    private static void open(Path p) throws Exception {
        Fx.run(() -> test.window.openFile(p));
        Fx.await("Bild offen", 10, () -> test.active() instanceof ImageTab && stage().image() != null);
        Fx.run(() -> test.app.commands.run("media.edit"));
        Fx.await("Editor", 10, () -> test.active() instanceof ImageTab t && t.editing());
        settle();
    }

    private static ImageStage stage() {
        return (ImageStage) test.active().content().lookupAll("*").stream().filter(ImageStage.class::isInstance).findFirst().orElseThrow();
    }

    private static ImageEditor editor() {
        return (ImageEditor) test.active().content().lookup(".image-editor");
    }

    private static void settle() throws Exception {
        Fx.await("gerechnet", 10, () -> editor() == null || !editor().rendering());
        Fx.run(() -> {
            test.window.applyCss(); // neu geoeffnete Felder bekommen erst damit ihren Inhalt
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
        settle();
    }

    private static void shape(String item) throws Exception {
        Fx.run(() -> ((MenuButton) button("Shape")).getItems().stream().filter(i -> i.getText().startsWith(item)).findFirst().orElseThrow().fire());
        settle();
    }

    private static void command(String name) throws Exception {
        Fx.run(() -> test.app.commands.run("media." + name));
        settle();
    }

    private static void press(KeyCode code, boolean ctrl) throws Exception {
        Fx.run(() -> stage().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, ctrl, false, false)));
        settle();
    }

    /** Zieht von einem Bildpunkt zum anderen; sind beide gleich, ist es ein Klick. */
    private static void drag(double x1, double y1, double x2, double y2) throws Exception {
        Fx.run(() -> {
            ImageStage s = stage();
            s.applyCss();
            Point2D a = s.localToScene(s.toStage(x1, y1));
            Point2D b = s.localToScene(s.toStage(x2, y2));
            TestApp.mouse(s, MouseEvent.MOUSE_MOVED, a.getX(), a.getY());
            TestApp.mouse(s, MouseEvent.MOUSE_PRESSED, a.getX(), a.getY());
            if (!a.equals(b)) {
                TestApp.mouse(s, MouseEvent.MOUSE_DRAGGED, (a.getX() + b.getX()) / 2, (a.getY() + b.getY()) / 2);
                TestApp.mouse(s, MouseEvent.MOUSE_DRAGGED, b.getX(), b.getY());
            }
            TestApp.mouse(s, MouseEvent.MOUSE_RELEASED, b.getX(), b.getY());
        });
        settle();
    }

    private static int rgb(int x, int y) throws Exception {
        return Fx.get(() -> stage().image().getPixelReader().getArgb(x, y) & 0xFFFFFF);
    }

    private static void assertSize(int w, int h) throws Exception {
        assertEquals(w + " x " + h, Fx.get(() -> (int) stage().image().getWidth() + " x " + (int) stage().image().getHeight()));
    }

    private static Button dialogButton(String text) {
        return Window.getWindows().stream().filter(w -> w.getScene() != null && w.getScene().getRoot() instanceof DialogPane)
                .flatMap(w -> w.getScene().getRoot().lookupAll(".button").stream()).map(Button.class::cast)
                .filter(b -> text.equals(b.getText())).findFirst().orElse(null);
    }

    /** Loest etwas aus, das nachfragt, und antwortet. */
    private static void answer(Runnable action, String button) throws Exception {
        javafx.application.Platform.runLater(action);
        Fx.await("Rueckfrage " + button, 5, () -> dialogButton(button) != null);
        Fx.run(() -> dialogButton(button).fire());
    }

    @Test
    void cropsWithMouseAndKeysAndSaves() throws Exception {
        click("Crop: drag a frame");
        drag(150, 80, 90, 20);
        press(KeyCode.ESCAPE, false);
        press(KeyCode.ENTER, false);
        assertSize(200, 100);
        drag(150, 80, 90, 20);
        drag(120, 50, 130, 50); // Rahmen verschieben
        drag(100, 50, 110, 50); // linke Kante
        press(KeyCode.ENTER, false);
        assertSize(50, 60);
        assertEquals(0x0000FF, rgb(0, 0));
        press(KeyCode.Z, true);
        assertSize(200, 100);
        press(KeyCode.Y, true);
        assertSize(50, 60);
        assertTrue(Fx.get(() -> test.active().modifiedProperty().get()));

        answer(() -> test.app.commands.run("media.save"), "Overwrite");
        Fx.await("wieder im Betrachter", 10, () -> test.active() instanceof ImageTab t && !t.editing() && stage().image().getWidth() == 50);
        assertEquals(50, ImageIO.read(file.toFile()).getWidth());
        assertFalse(Fx.get(() -> test.active().modifiedProperty().get()));
    }

    @Test
    void keepsTheAspectRatio() throws Exception {
        click("Crop: drag a frame");
        Fx.run(() -> {
            @SuppressWarnings("unchecked")
            var box = (javafx.scene.control.ComboBox<Object>) test.active().content().lookup(".combo-box");
            box.setValue(box.getItems().get(1));
        });
        click("Crop");
        assertSize(100, 100);
    }

    @Test
    void drawsMovesAndDeletesMarks() throws Exception {
        click("Frame");
        drag(10, 10, 50, 50);
        assertNotEquals(0xFFFFFF, rgb(10, 30), "Rahmen gezeichnet");
        click("Select and move marks");
        drag(30, 30, 50, 30);
        assertEquals(0xFFFFFF, rgb(10, 30), "am alten Platz weg");
        assertNotEquals(0xFFFFFF, rgb(30, 30));
        press(KeyCode.DELETE, false);
        assertEquals(0xFFFFFF, rgb(30, 30));
        press(KeyCode.DELETE, false); // nichts ausgewaehlt

        for (String tool : new String[]{"Arrow", "Line", "Ellipse", "Highlighter", "Pen", "Blur", "Pixelate", "Black out"}) {
            click(tool);
            int before = Fx.get(() -> stage().image().hashCode());
            drag(20, 20, 160, 80);
            assertNotEquals(before, Fx.get(() -> stage().image().hashCode()), tool);
        }
        assertEquals(0, rgb(100, 50), "geschwaerzt");
        drag(20, 20, 20, 20); // nur geklickt: kein leerer Balken
        click("Numbered steps");
        drag(20, 20, 20, 20);
        drag(20, 60, 20, 60);
        command("undo");
        command("undo");
        assertEquals(0, rgb(100, 50));
    }

    @Test
    void writesText() throws Exception {
        click("Text");
        drag(10, 10, 10, 10);
        TextField field = Fx.get(() -> (TextField) stage().lookup(".media-text"));
        Fx.run(() -> {
            field.setText("Hallo");
            // Buchstaben und Enter gehoeren dem Feld, nicht den Befehlen
            field.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.S, false, false, false, false));
            field.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
        });
        settle();
        assertNull(Fx.get(() -> stage().lookup(".media-text")));
        assertFalse(Fx.get(() -> button("Undo").isDisabled()));
        command("undo");
        drag(30, 30, 30, 30);
        Fx.run(() -> stage().lookup(".media-text").fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false)));
        assertTrue(Fx.get(() -> button("Undo").isDisabled()), "Esc laesst nichts zurueck");
    }

    @Test
    void adjustsColorsAsOneStep() throws Exception {
        click("Adjust");
        Fx.run(() -> {
            Slider brightness = (Slider) test.active().content().lookup(".media-panel .slider");
            for (double v = -0.1; v > -0.9; v -= 0.1) brightness.setValue(v);
        });
        settle();
        assertNotEquals(0xFFFFFF, rgb(10, 10));
        Fx.run(() -> {
            MouseEvent press = new MouseEvent(MouseEvent.MOUSE_PRESSED, 0, 0, 0, 0, javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, false, false, true, null);
            button("Compare").getOnMousePressed().handle(press);
            assertEquals(0xFFFFFF, stage().image().getPixelReader().getArgb(10, 10) & 0xFFFFFF, "gedrueckt: das Original");
            button("Compare").getOnMouseReleased().handle(press);
        });
        settle();
        assertNotEquals(0xFFFFFF, rgb(10, 10));
        command("undo");
        assertEquals(0xFFFFFF, rgb(10, 10), "ein Schritt, egal wie oft gezogen");
        Fx.run(() -> assertEquals(0, ((Slider) test.active().content().lookup(".media-panel .slider")).getValue(), "der Regler geht mit zurueck"));
        click("Invert");
        assertEquals(0, rgb(10, 10));
        click("Black & white");
        click("Sepia");
    }

    @Test
    void turnsResizesAndFrames() throws Exception {
        shape("Rotate right");
        assertSize(100, 200);
        shape("Rotate left");
        shape("Flip horizontally");
        assertEquals(0x0000FF, rgb(10, 10));
        shape("Flip vertically");
        shape("Resize");
        Fx.run(() -> {
            TextField width = (TextField) test.active().content().lookup(".media-panel .text-field");
            width.setText("0");
            width.fireEvent(new javafx.event.ActionEvent());
            assertTrue(width.getPseudoClassStates().stream().anyMatch(p -> "error".equals(p.getPseudoClassName())));
            width.setText("120");
        });
        click("Apply");
        assertSize(120, 60);
        click("50 %");
        assertSize(60, 30);
        shape("Add a border");
        assertSize(92, 62);
    }

    @Test
    void picksColors() throws Exception {
        click("Pick a color");
        drag(150, 50, 150, 50);
        Fx.run(() -> assertEquals("#0000FF", javafx.scene.input.Clipboard.getSystemClipboard().getString()));
        drag(150, 150, 150, 150); // neben dem Bild
        assertTrue(Fx.get(() -> button("Undo").isDisabled()));
    }

    @Test
    void savesCopiesAndIcons() throws Exception {
        shape("Rotate right");
        command("saveAs");
        Fx.await("Groesse", 10, () -> TestApp.text(test.active().content()).contains("without any loss"));
        Path ico = dir.resolve("symbol.ico");
        Fx.run(() -> editor().saveAs(ico, ImageFiles.Format.ICO, 1));
        Fx.await("Symbol", 10, () -> Files.exists(ico));
        assertTrue(Fx.get(() -> test.active().modifiedProperty().get()), "ein Symbol sichert das Bild nicht");
        Path copy = dir.resolve("kopie.jpg");
        Fx.run(() -> editor().saveAs(copy, ImageFiles.Format.JPEG, 0.8));
        Fx.await("Kopie offen", 10, () -> test.active() instanceof ImageTab t && t.file().equals(copy) && stage().image() != null);
        assertEquals(100, ImageIO.read(copy.toFile()).getWidth());
        assertEquals(200, ImageIO.read(file.toFile()).getWidth(), "das Original bleibt");
    }

    @Test
    void asksBeforeLosingChanges() throws Exception {
        shape("Rotate right");
        answer(() -> test.window.closeTab(test.active()), "Cancel");
        assertTrue(Fx.get(() -> ((ImageTab) test.active()).editing()));
        answer(() -> button("Cancel").fire(), "Discard");
        Fx.await("Betrachter", 5, () -> !((ImageTab) test.active()).editing());
        Fx.await("geladen", 5, () -> stage().image() != null && stage().image().getWidth() == 200);
        Fx.run(() -> test.app.commands.run("media.edit"));
        Fx.await("Editor", 10, () -> ((ImageTab) test.active()).editing());
        shape("Rotate right");
        Path mine = file;
        answer(() -> test.window.closeTab(test.active()), "Save");
        Fx.await("Tab zu", 10, () -> !(test.active() instanceof ImageTab t && t.file().equals(mine)));
        assertEquals(100, ImageIO.read(file.toFile()).getWidth());
    }

    @Test
    void readOnlyFormatsAreSavedAsCopy() throws Exception {
        test.reset();
        Path gif = dir.resolve("anim.gif");
        ImageIO.write(new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB), "gif", gif.toFile());
        open(gif);
        shape("Rotate right");
        command("save");
        Fx.await("fragt nach dem Format", 10, () -> TestApp.text(test.active().content()).contains("Choose name"));
        Fx.run(() -> assertFalse(editor().saveNow()));
    }

    @Test
    void pastesAScreenshot() throws Exception {
        Path folder = Files.createDirectories(dir.resolve("ablage"));
        Fx.run(() -> {
            ClipboardContent c = new ClipboardContent();
            c.putImage(SwingFXUtils.toFXImage(new BufferedImage(33, 22, BufferedImage.TYPE_INT_ARGB), null));
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(c);
            ClipboardImage.paste(test.app, folder);
        });
        Fx.await("als Datei offen", 10, () -> test.active() instanceof ImageTab t && t.file().getParent().equals(folder) && stage().image() != null);
        assertSize(33, 22);
        Fx.run(() -> {
            ClipboardContent c = new ClipboardContent();
            c.putString("nur Text");
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(c);
            ClipboardImage.paste(test.app, folder);
        });
        try (Stream<Path> s = Files.list(folder)) {
            assertEquals(1, s.count());
        }
    }

    @Test
    void zoomKeepsThePointUnderTheMouse() throws Exception {
        Fx.run(() -> {
            ImageStage s = stage();
            Point2D before = s.toImage(200, 150);
            s.zoomBy(3, 200, 150);
            Point2D after = s.toImage(200, 150);
            assertEquals(before.getX(), after.getX(), 0.01);
            assertEquals(before.getY(), after.getY(), 0.01);
            s.fitToWindow();
            Node view = s.view();
            assertNotNull(view);
        });
        drag(100, 50, 120, 60); // ohne Markierung darunter: das Bild wandert, es entsteht kein Schritt
        assertTrue(Fx.get(() -> button("Undo").isDisabled()));
    }
}
