package dev.gimbal;

import dev.gimbal.media.ImageEditor;
import dev.gimbal.ui.ImageStage;
import dev.gimbal.viewer.ImageTab;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.DialogPane;
import javafx.scene.control.MenuButton;
import javafx.scene.control.Slider;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Ein offenes Bild in der echten App und die Handgriffe dazu, fuer die Tests des Bildeditors. */
abstract class ImageEditing {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    static TestApp test;
    Path file;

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

    static void open(Path p) throws Exception {
        Fx.run(() -> test.window.openFile(p));
        Fx.await("Bild offen", 10, () -> test.active() instanceof ImageTab t && p.equals(t.file()) && stage().image() != null);
        Fx.run(() -> test.app.commands.run("media.edit"));
        Fx.await("Editor", 10, () -> test.active() instanceof ImageTab t && t.editing());
        settle();
    }

    static ImageStage stage() {
        return (ImageStage) test.active().content().lookupAll("*").stream().filter(ImageStage.class::isInstance).findFirst().orElseThrow();
    }

    static ImageEditor editor() {
        return (ImageEditor) test.active().content().lookup(".image-editor");
    }

    static void settle() throws Exception {
        Fx.await("gerechnet", 60, () -> editor() == null || !editor().rendering());
        Fx.run(() -> {
            test.window.applyCss(); // neu geoeffnete Felder bekommen erst damit ihren Inhalt
            test.window.layout();
        });
    }

    static ButtonBase button(String name) {
        var all = test.active().content().lookupAll("*").stream().filter(ButtonBase.class::isInstance).map(ButtonBase.class::cast)
                .sorted(java.util.Comparator.comparing(b -> !shown(b))).toList(); // was zu sehen ist, geht vor
        return all.stream().filter(b -> name.equals(b.getText())).findFirst()
                .or(() -> all.stream().filter(b -> b.getAccessibleText() != null && b.getAccessibleText().startsWith(name)).findFirst())
                .orElseThrow(() -> new AssertionError("kein Knopf " + name));
    }

    static void click(String name) throws Exception {
        Fx.run(() -> button(name).fire());
        settle();
    }

    static void shape(String item) throws Exception {
        Fx.run(() -> ((MenuButton) button("Shape")).getItems().stream().filter(i -> i.getText().startsWith(item)).findFirst().orElseThrow().fire());
        settle();
    }

    static void command(String name) throws Exception {
        Fx.run(() -> test.app.commands.run("media." + name));
        settle();
    }

    static void press(KeyCode code, boolean ctrl) throws Exception {
        Fx.run(() -> stage().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, ctrl, false, false)));
        settle();
    }

    /** Zieht von einem Bildpunkt zum anderen; sind beide gleich, ist es ein Klick. */
    static void drag(double x1, double y1, double x2, double y2) throws Exception {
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

    static int rgb(int x, int y) throws Exception {
        return Fx.get(() -> stage().image().getPixelReader().getArgb(x, y) & 0xFFFFFF);
    }

    static void assertSize(int w, int h) throws Exception {
        assertEquals(w + " x " + h, Fx.get(() -> (int) stage().image().getWidth() + " x " + (int) stage().image().getHeight()));
    }

    static Button dialogButton(String text) {
        return Window.getWindows().stream().filter(w -> w.getScene() != null && w.getScene().getRoot() instanceof DialogPane)
                .flatMap(w -> w.getScene().getRoot().lookupAll(".button").stream()).map(Button.class::cast)
                .filter(b -> text.equals(b.getText())).findFirst().orElse(null);
    }

    /** Loest etwas aus, das nachfragt, und antwortet. */
    static void answer(Runnable action, String button) throws Exception {
        javafx.application.Platform.runLater(action);
        Fx.await("Rueckfrage " + button, 5, () -> dialogButton(button) != null);
        Fx.run(() -> dialogButton(button).fire());
    }

    static Slider slider(String name) {
        return test.active().content().lookupAll(".slider").stream().map(Slider.class::cast)
                .filter(s -> name.equals(s.getAccessibleText())).findFirst().orElseThrow(() -> new AssertionError("kein Regler " + name));
    }

    /** Auch was weggescrollt ist, zaehlt; nur Ausgeblendetes nicht. */
    static boolean shown(Node n) {
        for (Node at = n; at != null; at = at.getParent()) if (!at.isVisible()) return false;
        return true;
    }
}
