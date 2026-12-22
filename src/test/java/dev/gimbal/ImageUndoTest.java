package dev.gimbal;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Slider;
import javafx.scene.image.Image;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Rueckgaengig und Wiederholen im Bildeditor ueber viele verschiedene Schritte, so wie man sie mit der Tastatur ausloest. */
@Disabled("Zeigt die offenen Fehler beim Rueckgaengig, siehe UMBAU.md, Abschnitt Offen")
class ImageUndoTest extends ImageEditing {
    /** Groesse und einige Bildpunkte: woran man einen Stand wiedererkennt. */
    private static String look() throws Exception {
        return Fx.get(() -> {
            Image img = stage().image();
            StringBuilder out = new StringBuilder((int) img.getWidth() + "x" + (int) img.getHeight());
            for (double fy : new double[]{0.1, 0.5, 0.9}) {
                for (double fx : new double[]{0.1, 0.4, 0.6, 0.9}) {
                    out.append(' ').append(Integer.toHexString(img.getPixelReader().getArgb((int) (img.getWidth() * fx), (int) (img.getHeight() * fy))));
                }
            }
            return out.toString();
        });
    }

    /** Ein Tastendruck dort, wo gerade der Fokus steht, wie von der echten Tastatur. */
    private static void key(KeyCode code, boolean shift) throws Exception {
        Fx.run(() -> {
            Scene scene = test.stage.getScene();
            Node target = scene.getFocusOwner() == null ? scene.getRoot() : scene.getFocusOwner();
            target.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, true, false, false));
        });
        settle();
    }

    /** Der Regler auf der offenen Seite. */
    private static Slider visible(String name) {
        return editor().lookupAll(".slider").stream().map(Slider.class::cast)
                .filter(s -> name.equals(s.getAccessibleText()) && shown(s)).findFirst().orElseThrow();
    }

    /** Ein Ziehen am Regler, mit Anfang und Ende wie mit der Maus. */
    private static void drag(Slider s, double to) throws Exception {
        Fx.run(() -> {
            s.setValueChanging(true);
            s.setValue((s.getValue() + to) / 2);
            s.setValue(to);
            s.setValueChanging(false);
        });
        settle();
    }

    /** Der Fokus steht woanders, etwa im Explorer, und dann wird irgendwo in den Editor geklickt. */
    private static void clickBesideTheImage() throws Exception {
        Fx.run(() -> {
            test.window.lookupAll(".tree-view").stream().filter(n -> !isInside(n, editor())).findFirst().orElseThrow().requestFocus();
            Node sheet = editor().lookupAll(".section-title").stream().filter(ImageEditing::shown).findFirst().orElseThrow();
            TestApp.mouse(sheet, MouseEvent.MOUSE_PRESSED, 0, 0);
            TestApp.mouse(sheet, MouseEvent.MOUSE_RELEASED, 0, 0);
        });
        settle();
    }

    private static boolean isInside(Node n, Node parent) {
        for (Node at = n; at != null; at = at.getParent()) if (at == parent) return true;
        return false;
    }

    @Test
    void everyStepGoesBackAndForthByKeyboard() throws Exception {
        List<String> states = new ArrayList<>(List.of(look()));
        command("light");
        drag(visible("Exposure"), 0.6);
        states.add(look());
        shape("Rotate right");
        states.add(look());
        click("Crop: drag a frame, Enter applies it");
        drag(visible("Straighten"), 4);
        states.add(look());
        command("cancel");
        command("areas");
        click("Gradient");
        states.add(look());
        command("light");
        drag(visible("Contrast"), 0.5);
        states.add(look());
        for (int i = 1; i < states.size(); i++) assertNotEquals(states.get(i - 1), states.get(i), "Schritt " + i + " aendert etwas");

        clickBesideTheImage();
        for (int i = states.size() - 2; i >= 0; i--) {
            key(KeyCode.Z, false);
            assertEquals(states.get(i), look(), "Ctrl+Z zurueck zu Stand " + i);
        }
        assertTrue(Fx.get(() -> button("Undo (Ctrl+Z)").isDisabled()));
        for (int i = 1; i < states.size(); i++) {
            key(i % 2 == 0 ? KeyCode.Y : KeyCode.Z, i % 2 != 0);
            assertEquals(states.get(i), look(), "wieder vor zu Stand " + i);
        }
        assertEquals(4, Fx.get(() -> ((Slider) editor().lookupAll(".slider").stream().filter(s -> "Straighten".equals(((Slider) s).getAccessibleText())).findFirst().orElseThrow()).getValue()), 0.05,
                "der Regler zeigt den wiederhergestellten Winkel");
    }

    @Test
    void aStepRightAfterUndoIsItsOwn() throws Exception {
        String start = look();
        command("light");
        Slider exposure = visible("Exposure");
        drag(exposure, 0.5);
        String exposed = look();
        drag(visible("Contrast"), 0.6);
        command("undo");
        assertEquals(exposed, look());
        // Gleich danach mit der Pfeiltaste weiter: ein neuer Schritt, nicht der alte geaendert
        Fx.run(() -> {
            visible("Exposure").requestFocus();
            visible("Exposure").fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.RIGHT, false, false, false, false));
            visible("Exposure").setValue(0.55);
        });
        settle();
        command("undo");
        assertEquals(exposed, look(), "nur der Tastendruck ist zurueck");
        command("undo");
        assertEquals(start, look());
    }

    @Test
    void straightenFollowsUndo() throws Exception {
        click("Crop: drag a frame, Enter applies it");
        drag(visible("Straighten"), 5);
        command("undo");
        assertEquals(0, Fx.get(() -> visible("Straighten").getValue()), 0.05);
        command("redo");
        assertEquals(5, Fx.get(() -> visible("Straighten").getValue()), 0.05);
        String once = look();
        drag(visible("Straighten"), 6);
        command("undo");
        assertEquals(5, Fx.get(() -> visible("Straighten").getValue()), 0.05, "weiter ziehen ist ein eigener Schritt");
        assertEquals(once, look());
    }
}
