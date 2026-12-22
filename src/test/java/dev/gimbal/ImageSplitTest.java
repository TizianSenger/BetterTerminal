package dev.gimbal;

import dev.gimbal.ui.GimbalTab;
import dev.gimbal.viewer.ImageTab;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Zwei Bilder nebeneinander, wie mit "Open to the side" im Menue des Tabs, und das rechte wieder schliessen. */
class ImageSplitTest extends ImageEditing {
    private static Path second() throws Exception {
        Path p = Files.createTempFile(dir, "zweites", ".png");
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "png", p.toFile());
        return p;
    }

    private static Node header(GimbalTab tab) {
        String title = tab.titleProperty().get();
        return test.window.lookupAll(".tab").stream()
                .filter(n -> n.lookupAll(".label").stream().anyMatch(l -> l instanceof javafx.scene.control.Label x && title.equals(x.getText())))
                .findFirst().orElseThrow(() -> new AssertionError("kein Tab " + title));
    }

    /** Waehlt im Kontextmenue des Tabs einen Eintrag. */
    private static void menu(GimbalTab tab, String item) throws Exception {
        Fx.run(() -> {
            Node h = header(tab);
            var at = h.localToScreen(5, 5);
            h.fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 5, 5, at.getX(), at.getY(), false, null));
            ContextMenu m = Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast)
                    .filter(Window::isShowing).findFirst().orElseThrow();
            MenuItem i = m.getItems().stream().filter(x -> item.equals(x.getText())).findFirst().orElseThrow();
            m.hide();
            i.fire();
        });
        settle();
    }

    private static void closeByItsCross(GimbalTab tab) throws Exception {
        Fx.run(() -> {
            ButtonBase cross = header(tab).lookupAll("*").stream().filter(ButtonBase.class::isInstance).map(ButtonBase.class::cast)
                    .filter(b -> b.getAccessibleText() != null && b.getAccessibleText().contains("Close")).findFirst().orElseThrow();
            cross.fire();
        });
    }

    @Test
    void theRightPictureCloses() throws Exception {
        GimbalTab left = Fx.get(() -> test.active());
        Path p = second();
        Fx.run(() -> test.window.openFile(p));
        Fx.await("zweites Bild", 10, () -> test.active() instanceof ImageTab t && p.equals(t.file()));
        GimbalTab right = Fx.get(() -> test.active());
        menu(right, "Open to the side");
        assertTrue(Fx.get(() -> test.window.isSplit()));
        closeByItsCross(right);
        Fx.await("rechts zu", 5, () -> !test.window.tabs().contains(right));
        assertFalse(Fx.get(() -> test.window.isSplit()));
        assertEquals(left, Fx.get(() -> test.active()));
    }

    @Test
    void theRightPictureClosesWhileTheLeftIsFocused() throws Exception {
        Path p = second();
        Fx.run(() -> test.window.openFile(p));
        Fx.await("zweites Bild", 10, () -> test.active() instanceof ImageTab t && p.equals(t.file()));
        GimbalTab right = Fx.get(() -> test.active());
        menu(right, "Open to the side");
        Fx.run(() -> test.app.commands.run("view.focusOther"));
        closeByItsCross(right);
        Fx.await("rechts zu", 5, () -> !test.window.tabs().contains(right));
        // und ueber das Kuerzel
        Fx.run(() -> test.window.openFile(p));
        Fx.await("wieder offen", 10, () -> test.active() instanceof ImageTab t && p.equals(t.file()));
        GimbalTab again = Fx.get(() -> test.active());
        menu(again, "Open to the side");
        Fx.run(() -> test.app.commands.run("tab.close"));
        Fx.await("per Kuerzel zu", 5, () -> !test.window.tabs().contains(again));
    }

    /** Bei vielen Tabs zeigt nur der aktive sein Kreuz; der Tab der anderen Haelfte ist aber auch zu sehen und braucht seins. */
    @Test
    void theTabBesideKeepsItsCrossWhenTabsAreNarrow() throws Exception {
        for (int i = 0; i < 14; i++) {
            Path p = second();
            Fx.run(() -> test.window.openFile(p));
            Fx.await("Bild " + i, 10, () -> test.active() instanceof ImageTab t && p.equals(t.file()));
        }
        GimbalTab right = Fx.get(() -> test.active());
        menu(right, "Open to the side");
        Fx.run(() -> test.app.commands.run("view.focusOther"));
        assertNotEquals(right, Fx.get(() -> test.active()));
        Fx.run(() -> test.window.layout());
        assertTrue(Fx.get(() -> header(right).lookupAll("*").stream().filter(ButtonBase.class::isInstance).map(ButtonBase.class::cast)
                .filter(b -> b.getAccessibleText() != null && b.getAccessibleText().contains("Close")).findFirst().orElseThrow().isVisible()));
        closeByItsCross(right);
        Fx.await("rechts zu", 5, () -> !test.window.tabs().contains(right));
    }
}
