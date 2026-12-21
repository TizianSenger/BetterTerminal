package dev.gimbal.media;

import dev.gimbal.media.CropBox.Grip;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Der Rahmen zum Zuschneiden. */
class CropBoxTest {
    private static void assertBox(double x, double y, double w, double h, CropBox b) {
        assertEquals(x, b.x(), 0.001, b.toString());
        assertEquals(y, b.y(), 0.001, b.toString());
        assertEquals(w, b.width(), 0.001, b.toString());
        assertEquals(h, b.height(), 0.001, b.toString());
    }

    @Test
    void dragsEdgesAndCorners() {
        CropBox b = new CropBox(20, 20, 40, 40);
        assertBox(10, 20, 50, 40, b.drag(Grip.W, -10, 99, 0, 100, 100));
        assertBox(20, 20, 50, 45, b.drag(Grip.SE, 10, 5, 0, 100, 100));
        assertBox(20, 25, 40, 35, b.drag(Grip.N, 0, 5, 0, 100, 100));
        assertBox(20, 20, 80, 40, b.drag(Grip.E, 500, 0, 0, 100, 100));
        assertBox(52, 20, 8, 40, b.drag(Grip.W, 500, 0, 0, 100, 100));
        assertBox(60, 0, 40, 40, b.drag(Grip.MOVE, 500, -500, 0, 100, 100));
    }

    @Test
    void newFramesGoInEveryDirection() {
        assertBox(10, 20, 30, 20, CropBox.between(40, 40, 10, 20, 0, 100, 100));
        assertBox(40, 40, 60, 60, CropBox.between(40, 40, 500, 500, 0, 100, 100));
        assertBox(40, 20, 20, 20, CropBox.between(40, 40, 60, 20, 0, 100, 100));
        assertBox(20, 40, 20, 20, CropBox.between(40, 40, 20, 60, 1, 100, 100));
    }

    @Test
    void ratioIsKeptInsideTheImage() {
        assertBox(0, 25, 100, 50, CropBox.centered(100, 100, 2));
        assertBox(0, 0, 100, 60, CropBox.centered(100, 60, 0));
        Random random = new Random(7);
        for (int i = 0; i < 5000; i++) {
            double w = 100 + random.nextInt(300);
            double h = 100 + random.nextInt(300);
            double ratio = new double[]{1, 4 / 3.0, 16 / 9.0, 9 / 16.0}[random.nextInt(4)];
            CropBox b = CropBox.centered(w, h, ratio);
            for (int k = 0; k < 6; k++) {
                Grip g = Grip.values()[random.nextInt(Grip.values().length)];
                b = b.drag(g, random.nextInt(400) - 200, random.nextInt(400) - 200, ratio, w, h);
                assertEquals(ratio, b.width() / b.height(), 0.01, g + " " + b);
                assertTrue(b.x() >= -0.001 && b.y() >= -0.001 && b.x() + b.width() <= w + 0.001 && b.y() + b.height() <= h + 0.001,
                        g + " verlaesst das Bild " + w + " x " + h + ": " + b);
            }
        }
    }

    @Test
    void knowsWhatTheMouseGrabs() {
        CropBox b = new CropBox(20, 20, 40, 40);
        assertEquals(Grip.NW, b.gripAt(21, 19, 3));
        assertEquals(Grip.E, b.gripAt(60, 40, 3));
        assertEquals(Grip.S, b.gripAt(40, 62, 3));
        assertEquals(Grip.MOVE, b.gripAt(40, 40, 3));
        assertNull(b.gripAt(10, 40, 3));
        assertNull(b.gripAt(40, 90, 3));
        assertEquals(new ImageOps.Box(20, 20, 40, 40), b.toBox());
    }
}
