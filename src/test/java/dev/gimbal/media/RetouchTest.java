package dev.gimbal.media;

import dev.gimbal.ai.Vision.Face;
import dev.gimbal.media.ImageEdit.Step;
import dev.gimbal.media.ImageOps.Box;
import dev.gimbal.media.ImageOps.Mark;
import dev.gimbal.media.ImageOps.Shape;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Was um die KI herum gerechnet wird: Masken, Bereiche und wo ihre Ergebnisse in der Bearbeitung landen. Ohne Modelle. */
class RetouchTest {
    private static final Grade GRAY = Grade.NONE.with(Grade.Param.SATURATION, -1);

    private static BufferedImage filled(int w, int h, Color color) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, w, h);
        g.dispose();
        return out;
    }

    /** Schwarz mit einem weissen Kaestchen. */
    private static BufferedImage box(int w, int h, int x, int y, int size) {
        BufferedImage out = filled(w, h, Color.BLACK);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(x, y, size, size);
        g.dispose();
        return out;
    }

    private static boolean gray(BufferedImage image, int x, int y) {
        Color c = new Color(image.getRGB(x, y));
        return Math.abs(c.getRed() - c.getBlue()) < 12;
    }

    // ---------------------------------------------------------------- Masken

    @Test
    void masksAreMeasuredInShares() {
        Mask m = Mask.of(box(100, 50, 0, 0, 25));
        assertEquals(1, m.at(0.1, 0.2), 1e-9);
        assertEquals(0, m.at(0.9, 0.9), 1e-9);
        assertEquals(0.5, m.at(0.25, 0.2), 0.01, "dazwischen gemittelt");
        assertEquals(1, m.at(-3, -3), 1e-9, "daneben zaehlt der Rand");
        Mask part = m.part(0, 0, 0.25, 0.5);
        assertEquals(1, part.at(0.95, 0.95), 1e-9);
        Mask wide = m.part(-0.5, -0.5, 2, 2);
        assertEquals(0, wide.at(0.1, 0.1), 1e-9, "ein Rand ums Bild gehoert nicht zum Motiv");
        assertEquals(1, wide.at(0.3, 0.35), 1e-9);
        assertEquals(0, m.part(2, 2, 0.5, 0.5).at(0.5, 0.5), 1e-9);
    }

    @Test
    void paintedMasksGrowSoftly() {
        BufferedImage dot = Mask.painted(100, 100, List.of(new double[]{50, 50}), 20);
        assertEquals(0xFF, dot.getRGB(50, 50) & 0xFF, "auch ein einzelner Klick malt");
        assertEquals(0, dot.getRGB(50, 63) & 0xFF);
        BufferedImage grown = Mask.grown(dot, 6);
        assertTrue((grown.getRGB(50, 63) & 0xFF) > 100, "reicht jetzt weiter");
        assertEquals(0, grown.getRGB(5, 5) & 0xFF);
        BufferedImage cut = Mask.cutOut(filled(100, 100, Color.RED), dot);
        assertEquals(0xFFFF0000, cut.getRGB(50, 50));
        assertEquals(0, cut.getRGB(5, 5) >>> 24);
    }

    @Test
    void recognisesBlocks() {
        Random random = new Random(7);
        BufferedImage small = new BufferedImage(30, 20, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 20; y++) for (int x = 0; x < 30; x++) small.setRGB(x, y, 0xFF000000 | random.nextInt(0x1000000));
        assertEquals(1, Mask.blockSize(small), "jeder Punkt anders");
        assertEquals(1, Mask.blockSize(filled(60, 60, Color.GRAY)), "einfarbig");
        for (int size : new int[]{2, 5, 12}) {
            BufferedImage blocky = new BufferedImage(30 * size, 20 * size, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < blocky.getHeight(); y++) for (int x = 0; x < blocky.getWidth(); x++) blocky.setRGB(x, y, small.getRGB(x / size, y / size));
            assertEquals(size, Mask.blockSize(blocky));
        }
    }

    // ---------------------------------------------------------------- Gesichter

    @Test
    void placesAreasOnTheFace() {
        Face face = new Face(100, 50, 80, 100, 120, 90, 160, 90);
        List<Area> eyes = Retouch.brightEyes(List.of(face, face), 400, 200);
        assertEquals(4, eyes.size());
        assertEquals(1, eyes.get(0).at(120, 90, 400, 200), 1e-9);
        assertEquals(1, eyes.get(1).at(160, 90, 400, 200), 1e-9);
        assertEquals(0, eyes.get(0).at(140, 90, 400, 200), 1e-9, "die Nase bleibt, wie sie ist");
        Area skin = Retouch.softSkin(List.of(face), 400, 200).get(0);
        assertEquals(1, skin.at(140, 100, 400, 200), 1e-9);
        assertEquals(0, skin.at(300, 100, 400, 200), 1e-9);
        assertEquals(List.of(), Retouch.brightEyes(List.of(), 10, 10));
    }

    // ---------------------------------------------------------------- Bereiche wandern mit

    /** Rot, das Motiv sitzt links oben; alles andere ist grau. */
    private static ImageEdit grayBackground() {
        ImageEdit edit = new ImageEdit(filled(200, 100, Color.RED));
        edit.style(Style.NONE.with(List.of(Area.of(Mask.of(box(200, 100, 20, 10, 30)), true, GRAY))), false);
        return edit;
    }

    private static void assertSubject(ImageEdit edit, int x, int y, String why) {
        BufferedImage image = edit.render();
        assertFalse(gray(image, x, y), why + ": Motiv in Farbe");
        assertTrue(gray(image, image.getWidth() - 1 - x, image.getHeight() - 1 - y), why + ": gegenueber grau");
    }

    @Test
    void theMaskStaysOnTheSubject() {
        ImageEdit edit = grayBackground();
        assertSubject(edit, 35, 25, "davor");
        edit.add(Step.reshape(img -> ImageOps.rotate(img, 1), a -> a.rotated(true)));
        assertSubject(edit, 75, 35, "nach rechts gedreht");
        edit.add(Step.reshape(img -> ImageOps.rotate(img, -1), a -> a.rotated(false)));
        assertSubject(edit, 35, 25, "und zurueck");
        edit.add(Step.reshape(img -> ImageOps.flip(img, true), a -> a.flipped(true)));
        assertSubject(edit, 165, 25, "gespiegelt");
        edit.add(Step.reshape(img -> ImageOps.flip(img, false), a -> a.flipped(false)));
        assertSubject(edit, 165, 75, "auf den Kopf");
        Box right = new Box(120, 40, 80, 60);
        edit.add(Step.reshape(img -> ImageOps.crop(img, right), a -> a.cropped(right, 200, 100)));
        assertFalse(gray(edit.render(), 45, 35), "zugeschnitten");
        assertTrue(gray(edit.render(), 75, 5));
        edit.undo();
        assertSubject(edit, 165, 75, "rueckgaengig");
    }

    private static Step straight(double angle) {
        return Step.reshape(img -> ImageOps.straighten(img, angle), a -> a.straightened(angle, 200, 100), a -> a.upright(angle, 200, 100));
    }

    @Test
    void straighteningAlwaysStartsFromTheUprightMask() {
        ImageEdit edit = grayBackground();
        Step slider = straight(1);
        edit.add(slider);
        for (int angle = 2; angle <= 10; angle++) {
            Step next = straight(angle);
            edit.amend(slider, next);
            slider = next;
        }
        ImageEdit once = grayBackground();
        once.add(straight(10));
        BufferedImage a = edit.render();
        BufferedImage b = once.render();
        for (int x = 0; x < a.getWidth(); x += 7) for (int y = 0; y < a.getHeight(); y += 7) assertEquals(b.getRGB(x, y), a.getRGB(x, y), x + "," + y);
        edit.undo();
        assertSubject(edit, 35, 25, "einmal rueckgaengig");
    }

    @Test
    void circlesAndGradientsFollowToo() {
        Area circle = new Area(Area.Kind.RADIAL, 0.2, 0.3, 0.3, 0.5, false, GRAY);
        Area sky = new Area(Area.Kind.LINEAR, 0.5, 0.1, 0.5, 0.6, false, GRAY);
        assertArea(0.7, 0.2, 0.9, 0.3, circle.rotated(true));
        assertArea(0.3, 0.8, 0.5, 0.9, circle.rotated(false));
        assertArea(0.8, 0.3, 0.9, 0.5, circle.flipped(true));
        assertArea(0.2, 0.7, 0.3, 0.9, circle.flipped(false));
        assertArea(0.9, 0.5, 0.4, 0.5, sky.rotated(true));
        assertArea(0.1, 0.5, 0.6, 0.5, sky.rotated(false));
        assertArea(0.5, 0.9, 0.5, 0.4, sky.flipped(false));
        assertArea(0.5, 0.1, 0.5, 0.6, sky.flipped(true));
        for (Area a : List.of(circle, sky)) {
            Area turned = a.straightened(7, 300, 200);
            assertNotEquals(a, turned);
            assertArea(a.x(), a.y(), a.x2(), a.y2(), turned.upright(7, 300, 200));
        }
        // Dieselbe Stelle wie im gedrehten Bild
        BufferedImage spot = ImageOps.straighten(box(300, 200, 50, 50, 20), 7);
        Area eye = new Area(Area.Kind.RADIAL, 60 / 300.0, 60 / 200.0, 0.3, 0.4, false, GRAY).straightened(7, 300, 200);
        assertEquals(0xFF, spot.getRGB((int) (eye.x() * spot.getWidth()), (int) (eye.y() * spot.getHeight())) & 0xFF);
        assertEquals(1, new Area(Area.Kind.RADIAL, 0.5, 0.5, 1, 1, false, GRAY).upright(0, 3, 2).x2(), 1e-9);
    }

    private static void assertArea(double x, double y, double x2, double y2, Area a) {
        assertArrayEquals(new double[]{x, y, x2, y2}, new double[]{a.x(), a.y(), a.x2(), a.y2()}, 1e-9);
    }

    // ---------------------------------------------------------------- Ergebnisse in der Bearbeitung

    private static Mark line() {
        return new Mark(Shape.LINE, List.of(new double[]{0, 5}, new double[]{40, 5}), 0xFF00FF00, 4, null);
    }

    @Test
    void resultsGoBelowColorsAndMarks() {
        ImageEdit edit = new ImageEdit(filled(40, 20, Color.RED));
        edit.style(Style.NONE.with(GRAY), false);
        edit.add(Step.mark(line()));
        BufferedImage base = edit.base();
        assertEquals(0xFFFF0000, base.getRGB(10, 5), "die KI sieht weder Farben noch Markierungen");
        AtomicInteger again = new AtomicInteger();
        edit.insertBelow(Step.ready(base, filled(40, 20, Color.BLUE), false, img -> {
            again.incrementAndGet();
            return img;
        }), 1);
        assertTrue(gray(edit.render(), 10, 15));
        assertEquals(0xFF00FF00, edit.render().getRGB(10, 5));
        assertEquals(0, again.get(), "das Ergebnis liegt schon vor");
        BufferedImage before = edit.renderAside(edit.unedited());
        assertEquals(0xFFFF0000, before.getRGB(10, 15), "vorher heisst: ohne KI und ohne Farben");
        assertEquals(0xFF00FF00, before.getRGB(10, 5));
    }

    @Test
    void aResultIsRecomputedOnlyForAnotherPicture() {
        BufferedImage in = filled(10, 10, Color.RED);
        AtomicInteger again = new AtomicInteger();
        Step step = Step.ready(in, filled(10, 10, Color.BLUE), false, img -> {
            again.incrementAndGet();
            return img;
        });
        ImageEdit same = new ImageEdit(ImageOps.copy(in));
        same.add(step);
        assertEquals(0xFF0000FF, same.render().getRGB(0, 0));
        ImageEdit other = new ImageEdit(filled(10, 10, Color.GREEN));
        other.add(step);
        assertEquals(0xFF00FF00, other.render().getRGB(0, 0));
        ImageEdit larger = new ImageEdit(filled(12, 10, Color.RED));
        larger.add(step);
        larger.render();
        assertEquals(2, again.get());
    }

    @Test
    void marksGrowWithTheEnlargedPicture() {
        ImageEdit edit = new ImageEdit(filled(40, 20, Color.RED));
        edit.add(Step.mark(line()));
        assertTrue(edit.canScale());
        edit.insertBelow(Step.ready(edit.base(), filled(160, 80, Color.BLUE), true, img -> img), 4);
        BufferedImage large = edit.render();
        assertEquals("160x80", large.getWidth() + "x" + large.getHeight());
        assertEquals(0xFF00FF00, large.getRGB(150, 20));
        assertEquals(16, edit.markAt(100, 20, 0).mark().width());
        BufferedImage before = edit.renderAside(edit.unedited());
        assertEquals(160, before.getWidth(), "gleich gross, damit der Schieber passt");
        assertEquals(0xFFFF0000, before.getRGB(100, 60));
    }

    @Test
    void redactedPicturesAreEnlargedAsTheyAre() {
        ImageEdit edit = new ImageEdit(filled(40, 20, Color.RED));
        edit.add(Step.paint(img -> ImageOps.redact(img, new Box(0, 0, 10, 10), ImageOps.Redaction.BLACK)));
        assertFalse(edit.canScale());
        edit.insertBelow(Step.ready(edit.render(), filled(160, 80, Color.BLUE), true, img -> img), 4);
        assertEquals(0xFF0000FF, edit.render().getRGB(5, 5), "zuletzt, nicht unter dem Geschwaerzten");
    }
}
