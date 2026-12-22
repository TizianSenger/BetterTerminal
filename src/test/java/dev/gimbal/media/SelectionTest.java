package dev.gimbal.media;

import dev.gimbal.Fx;
import javafx.scene.image.Image;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Die rote Auswahl vor einer KI-Aufgabe: Pinsel, Rueckgaengig und wie sie aussieht. Ohne Modelle. */
class SelectionTest {
    /** Schwarz mit einem weissen Kaestchen von 40 bis 60, wie eine gefundene Kugel. */
    private static BufferedImage ball() {
        BufferedImage out = new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.BLACK);
        g.fillRect(0, 0, 100, 100);
        g.setColor(Color.WHITE);
        g.fillRect(40, 40, 20, 20);
        g.dispose();
        return out;
    }

    private static int level(BufferedImage mask, int x, int y) {
        return mask.getRGB(x, y) & 0xFF;
    }

    private static List<double[]> line(double x1, double y1, double x2, double y2) {
        return List.of(new double[]{x1, y1}, new double[]{x2, y2});
    }

    @Test
    void theSubjectIsRedOrEverythingElse() {
        Selection subject = Selection.found(ball(), Selection.Purpose.REMOVE, false);
        assertEquals(255, level(subject.mask(), 50, 50));
        assertEquals(0, level(subject.mask(), 5, 5));
        assertTrue(subject.found);
        assertFalse(subject.empty());
        assertTrue(subject.hint().startsWith("Red is removed."));

        Selection behind = Selection.found(ball(), Selection.Purpose.AREA, true);
        assertEquals(0, level(behind.mask(), 50, 50), "rot ist der Hintergrund");
        assertEquals(255, level(behind.mask(), 5, 5));
        assertEquals(255, level(behind.subject(), 50, 50), "das Motiv bleibt das Motiv");
        assertEquals("Select", behind.purpose.action);
    }

    @Test
    void theBrushAddsTakesAwayAndGoesBack() {
        Selection s = Selection.painted(100, 100);
        assertTrue(s.empty());
        assertFalse(s.found);
        s.paint(line(10, 10, 30, 10), 6, 100, 100, true);
        assertFalse(s.empty());
        assertEquals(255, level(s.mask(), 20, 10));
        s.paint(line(20, 0, 20, 20), 4, 100, 100, false);
        assertEquals(0, level(s.mask(), 20, 10), "Alt nimmt weg");
        assertEquals(255, level(s.mask(), 12, 10), "der Rest bleibt");
        assertTrue(s.undo());
        assertEquals(255, level(s.mask(), 20, 10));
        assertTrue(s.undo());
        assertTrue(s.empty());
        assertFalse(s.undo(), "nichts mehr zurueckzunehmen");
    }

    @Test
    void theBrushCountsInThePictureOnScreen() {
        // Gesucht wurde auf 100 × 100, gezeigt wird es doppelt so gross
        Selection s = Selection.found(ball(), Selection.Purpose.REMOVE, false);
        s.paint(line(20, 20, 40, 20), 4, 200, 200, true);
        assertEquals(255, level(s.mask(), 15, 10));
        assertEquals(0, level(s.mask(), 15, 30));
    }

    @Test
    void redInsideWithAnOutline() throws Exception {
        Image tint = Fx.get(() -> Selection.found(ball(), Selection.Purpose.REMOVE, false).tint());
        assertEquals(100, (int) tint.getWidth());
        int inside = tint.getPixelReader().getArgb(50, 50);
        int edge = tint.getPixelReader().getArgb(40, 50);
        int rim = tint.getPixelReader().getArgb(39, 50);
        int outside = tint.getPixelReader().getArgb(5, 5);
        assertTrue((inside >>> 24) > 60 && (inside >>> 24) < 200 && (inside >> 16 & 0xFF) == 0xFF, "halb durchsichtig rot");
        assertEquals(0xFF, edge >>> 24, "der Umriss ist deckend");
        assertEquals(0xFFFFFF, rim & 0xFFFFFF, "aussen weiss");
        assertEquals(0, outside >>> 24, "sonst nichts");
    }

    @Test
    void largePicturesAreShownSmaller() throws Exception {
        Image tint = Fx.get(() -> Selection.painted(4000, 1000).tint());
        assertEquals(1600, (int) tint.getWidth());
        assertEquals(400, (int) tint.getHeight());
    }

    @Test
    void aFoundAreaShowsItsMaskOnce() throws Exception {
        Mask mask = Mask.of(ball());
        Image normal = Fx.get(() -> mask.tint(false));
        assertSame(normal, Fx.get(() -> mask.tint(false)), "nur einmal gerechnet");
        Image inverted = Fx.get(() -> mask.tint(true));
        assertEquals(0, normal.getPixelReader().getArgb(5, 5) >>> 24);
        assertTrue((inverted.getPixelReader().getArgb(5, 5) >>> 24) > 0, "umgekehrt ist aussen rot");
    }
}
