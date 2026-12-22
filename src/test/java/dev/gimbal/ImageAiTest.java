package dev.gimbal;

import dev.gimbal.media.ImageEditor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.*;

/** Die Seite "AI" im Bildeditor mit den echten Modellen. Ohne Modelle wird das uebersprungen. */
@EnabledIf("dev.gimbal.ai.Vision#available")
class ImageAiTest extends ImageEditing {
    private static final int LONG = 120;

    /** Eine rote Kugel vor blauem Himmel, auf Wunsch aus Kloetzchen. */
    private static void openBall(int block) throws Exception {
        BufferedImage img = new BufferedImage(320, 240, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setPaint(new GradientPaint(0, 0, new Color(90, 140, 210), 0, 240, new Color(200, 220, 240)));
        g.fillRect(0, 0, 320, 240);
        g.setPaint(new GradientPaint(0, 80, new Color(240, 70, 50), 0, 160, new Color(120, 10, 10)));
        g.fillOval(120, 80, 80, 80);
        g.dispose();
        for (int y = 0; y < 240; y++) for (int x = 0; x < 320; x++) img.setRGB(x, y, img.getRGB(x - x % block, y - y % block));
        Path p = Files.createTempFile(dir, "kugel", ".png");
        ImageIO.write(img, "png", p.toFile());
        open(p);
        // Der Editor merkt sich die offene Seite, derselbe Befehl schloesse sie wieder
        if (Fx.get(() -> editor().lookupAll(".ai-button").stream().noneMatch(ImageEditing::shown))) command("ai");
    }

    private static void think(String button) throws Exception {
        Fx.run(() -> button(button).fire());
        done();
    }

    private static void done() throws Exception {
        Fx.await("KI fertig", LONG, () -> !editor().rendering());
        settle();
    }

    /** Wie rot der Punkt ist; der Himmel liegt unter 0. */
    private static int red(int x, int y) throws Exception {
        int p = rgb(x, y);
        return (p >> 16 & 0xFF) - (p & 0xFF);
    }

    private static boolean selecting() throws Exception {
        return Fx.get(() -> editor().lookup(".selection-bar").isVisible());
    }

    /** Der Regler auf der Seite, die offen ist; dieselben Namen gibt es auf mehreren Seiten. */
    private static javafx.scene.control.Slider visibleSlider(String name) {
        return editor().lookupAll(".slider").stream().map(javafx.scene.control.Slider.class::cast)
                .filter(s -> name.equals(s.getAccessibleText()) && shown(s)).findFirst().orElseThrow();
    }

    @Test
    void selectsTheBackgroundThenEverySliderWorks() throws Exception {
        openBall(1);
        think("Select the background");
        assertTrue(selecting(), "erst zeigen, was gefunden wurde");
        assertTrue(Fx.get(() -> button("Undo").isDisabled()), "noch nichts geaendert");
        assertFalse(Fx.get(() -> button("Select").isDisabled()));
        command("apply");
        assertFalse(selecting());
        assertTrue(Fx.get(() -> button("Delete area").isVisible() && button("Show the area in red").isVisible()), "jetzt mit allen Reglern");
        Fx.run(() -> visibleSlider("Saturation").setValue(-1));
        settle();
        assertTrue(red(160, 120) > 60, "die Kugel bleibt rot");
        assertEquals(0, red(20, 20), 6, "der Himmel ist grau");
        shape("Flip horizontally");
        assertTrue(red(160, 120) > 60);
        command("undo");
        command("undo");
        command("undo");
        assertTrue(red(20, 20) < -30, "einmal Regler, einmal Bereich");
    }

    @Test
    void paintsAwayWhatIsPaintedOver() throws Exception {
        openBall(1);
        click("Paint over something");
        assertTrue(selecting());
        assertTrue(Fx.get(() -> button("Remove").isDisabled()), "noch nichts uebermalt");
        Fx.run(() -> slider("Thickness").setValue(17));
        drag(20, 200, 20, 200);
        assertFalse(Fx.get(() -> button("Remove").isDisabled()), "ein Klick setzt einen Tupfer");
        command("undo");
        assertTrue(Fx.get(() -> button("Remove").isDisabled()));
        drag(145, 120, 175, 120);
        assertTrue(red(160, 120) > 60, "erst nur rot markiert");
        drag(100, 20, 110, 20);
        command("undo");
        assertTrue(selecting(), "Rueckgaengig nimmt erst den Strich zurueck");
        command("apply");
        done();
        assertTrue(red(160, 120) < 0, "jetzt ist dort Himmel");
        assertFalse(selecting());
    }

    @Test
    void showsTheSubjectBeforeRemovingIt() throws Exception {
        openBall(1);
        think("Remove the subject");
        assertTrue(selecting());
        assertTrue(red(160, 120) > 60, "noch da");
        command("cancel");
        assertFalse(selecting(), "Esc verwirft die Auswahl");
        think("Remove the subject");
        command("apply");
        done();
        assertTrue(red(160, 120) < 0, "weg");
    }

    @Test
    void repairsAPixelatedPicture() throws Exception {
        openBall(8);
        assertEquals(rgb(160, 120), rgb(167, 127), "ein Kloetzchen");
        think("Repair a pixelated picture");
        assertSize(320, 240);
        assertTrue(red(160, 120) > 60);
        int steps = 0;
        for (int y = 1; y < 60; y++) if (rgb(10, y) != rgb(10, y - 1)) steps++;
        assertTrue(steps > 12, "der Verlauf hat keine Stufen von acht Zeilen mehr: " + steps);
    }

    @Test
    void enlargesWithNewDetails() throws Exception {
        openBall(1);
        command("enhance");
        think("2× larger");
        assertSize(640, 480);
        assertTrue(red(320, 240) > 60 && red(20, 20) < 0);
    }

    @Test
    void saysWhenThereIsNoFace() throws Exception {
        openBall(1);
        think("Bright eyes");
        Fx.await("Hinweis", 5, () -> TestApp.text(test.stage.getScene().getRoot()).contains("No face found"));
        assertTrue(Fx.get(() -> button("Undo").isDisabled()));
    }

    @Test
    void canBeStopped() throws Exception {
        openBall(1);
        ImageEditor editor = Fx.get(ImageEditing::editor);
        Fx.run(() -> button("Remove the subject").fire());
        assertTrue(Fx.get(() -> editor.lookup(".busy-pane").isVisible() && button("Looks").isDisabled()), "so lange geht nur Abbrechen");
        Fx.run(() -> test.app.commands.run("media.undo"));
        Fx.run(() -> ((javafx.scene.control.Button) editor.lookup(".busy-box .button")).fire());
        done();
        assertFalse(Fx.get(() -> editor.lookup(".busy-pane").isVisible()));
        assertTrue(Fx.get(() -> button("Undo").isDisabled()), "nichts geaendert");
        assertTrue(red(160, 120) > 60);
    }
}
