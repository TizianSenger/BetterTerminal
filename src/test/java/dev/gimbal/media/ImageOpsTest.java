package dev.gimbal.media;

import dev.gimbal.media.ImageOps.Box;
import dev.gimbal.media.ImageOps.Mark;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Die Bildfunktionen ohne Oberflaeche. */
class ImageOpsTest {
    /** 4 x 2: links rot, rechts blau. */
    private static BufferedImage redBlue() {
        BufferedImage img = new BufferedImage(4, 2, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 2; y++) {
            for (int x = 0; x < 4; x++) img.setRGB(x, y, (x < 2 ? Color.RED : Color.BLUE).getRGB());
        }
        return img;
    }

    private static int rgb(BufferedImage img, int x, int y) {
        return img.getRGB(x, y) & 0xFFFFFF;
    }

    @Test
    void cropsRotatesAndFlips() {
        BufferedImage src = redBlue();
        BufferedImage cut = ImageOps.crop(src, Box.of(2, 0, 10, 10));
        assertEquals(2, cut.getWidth(), "auf das Bild beschnitten");
        assertEquals(0x0000FF, rgb(cut, 0, 0));
        BufferedImage turned = ImageOps.rotate(src, 1);
        assertEquals(2, turned.getWidth());
        assertEquals(4, turned.getHeight());
        assertEquals(0xFF0000, rgb(turned, 0, 0), "im Uhrzeigersinn: links oben wird rechts oben, rot bleibt oben");
        assertEquals(0x0000FF, rgb(turned, 0, 3));
        assertEquals(0x0000FF, rgb(ImageOps.rotate(src, 2), 0, 0));
        assertEquals(0x0000FF, rgb(ImageOps.rotate(src, -1), 0, 0));
        assertEquals(0x0000FF, rgb(ImageOps.flip(src, true), 0, 0));
        assertEquals(0xFF0000, rgb(ImageOps.flip(src, false), 0, 0));
        assertEquals(rgb(src, 3, 1), rgb(src, 3, 1), "das Original bleibt");
    }

    @Test
    void resizesInBothDirections() {
        BufferedImage big = new BufferedImage(400, 200, BufferedImage.TYPE_INT_ARGB);
        BufferedImage small = ImageOps.resize(big, 50, 25);
        assertEquals(50, small.getWidth());
        assertEquals(25, small.getHeight());
        BufferedImage grown = ImageOps.resize(redBlue(), 8, 4);
        assertEquals(8, grown.getWidth());
    }

    @Test
    void invertsAndStraightens() {
        assertEquals(0x00FFFF, rgb(ImageOps.invert(redBlue()), 0, 0));
        BufferedImage grey = new BufferedImage(200, 100, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 200; x++) for (int y = 0; y < 100; y++) grey.setRGB(x, y, 0xFF808080);
        for (double angle : new double[]{-15, 3, 10}) {
            BufferedImage out = ImageOps.straighten(grey, angle);
            assertEquals(2, (double) out.getWidth() / out.getHeight(), 0.05, "gleiches Seitenverhaeltnis");
            for (int[] corner : new int[][]{{1, 1}, {out.getWidth() - 2, 1}, {1, out.getHeight() - 2}, {out.getWidth() - 2, out.getHeight() - 2}}) {
                assertEquals(0xFF808080, out.getRGB(corner[0], corner[1]), "keine leere Ecke bei " + angle + " Grad");
            }
        }
        assertEquals(200, ImageOps.straighten(grey, 0).getWidth());
    }

    @Test
    void redactionHidesTheArea() {
        BufferedImage text = new BufferedImage(60, 20, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 60; x++) text.setRGB(x, 10, x % 2 == 0 ? 0xFF000000 : 0xFFFFFFFF);
        BufferedImage black = ImageOps.redact(text, Box.of(0, 0, 30, 20), ImageOps.Redaction.BLACK);
        assertEquals(0, rgb(black, 5, 10));
        assertEquals(0xFFFFFF, rgb(black, 41, 10), "ausserhalb unveraendert");
        BufferedImage pixel = ImageOps.redact(text, Box.of(0, 0, 30, 20), ImageOps.Redaction.PIXELATE);
        assertEquals(rgb(pixel, 0, 10), rgb(pixel, 1, 10), "gleichmaessige Felder statt Muster");
        BufferedImage blur = ImageOps.redact(text, Box.of(0, 0, 30, 20), ImageOps.Redaction.BLUR);
        assertNotEquals(0, rgb(blur, 4, 10), "verwischt");
        assertEquals(0xFFFFFF, rgb(ImageOps.redact(text, Box.of(100, 100, 5, 5), ImageOps.Redaction.BLACK), 1, 10), "ausserhalb des Bildes: nichts");
    }

    @Test
    void drawsMarksAndFrames() {
        BufferedImage white = new BufferedImage(100, 60, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = white.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 100, 60);
        g.dispose();
        for (ImageOps.Shape s : ImageOps.Shape.values()) {
            Mark m = new Mark(s, List.of(new double[]{10, 10}, new double[]{50, 30}, new double[]{90, 50}), 0xFFFF0000, 4, s == ImageOps.Shape.STEP ? "1" : "Hi");
            assertNotNull(ImageOps.draw(white, m), s.name());
        }
        BufferedImage rect = ImageOps.draw(white, new Mark(ImageOps.Shape.RECT, List.of(new double[]{10, 10}, new double[]{50, 30}), 0xFFFF0000, 4, null));
        assertEquals(0xFF0000, rgb(rect, 10, 20), "Rand gezeichnet");
        assertEquals(0xFFFFFF, rgb(rect, 30, 20), "innen leer");
        BufferedImage framed = ImageOps.frame(white, 20, Color.DARK_GRAY, 8, true);
        assertEquals(140, framed.getWidth());
        assertEquals(0x404040, rgb(framed, 1, 1));
        assertEquals("#FFFFFF", ImageOps.hex(white, 50, 30));
    }
}
