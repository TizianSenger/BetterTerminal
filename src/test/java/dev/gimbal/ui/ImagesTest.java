package dev.gimbal.ui;

import dev.gimbal.Fx;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Handyfotos richtig herum und SVG als Bild. */
class ImagesTest {
    @TempDir
    Path dir;

    /** Ein JPEG-Anfang mit EXIF-Block, wie ihn eine Kamera schreibt; byte order "II" oder "MM". */
    static byte[] exif(int orientation, boolean little) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(0xFF);
        b.write(0xD8);
        // ein APP0-Block davor, wie bei vielen Kameras
        b.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xE0, 0, 4, 1, 2});
        byte[] tiff = tiff(orientation, little);
        int length = 2 + 6 + tiff.length;
        b.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xE1, (byte) (length >> 8), (byte) length});
        b.writeBytes(new byte[]{'E', 'x', 'i', 'f', 0, 0});
        b.writeBytes(tiff);
        b.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xDA, 0, 2});
        return b.toByteArray();
    }

    private static byte[] tiff(int orientation, boolean little) {
        ByteArrayOutputStream t = new ByteArrayOutputStream();
        t.writeBytes(little ? new byte[]{'I', 'I', 42, 0, 8, 0, 0, 0} : new byte[]{'M', 'M', 0, 42, 0, 0, 0, 8});
        short16(t, 2, little); // zwei Eintraege
        entry(t, 0x010F, 2, 1, 0, little); // Hersteller, egal
        entry(t, 0x0112, 3, 1, orientation, little);
        t.writeBytes(new byte[4]); // kein weiteres IFD
        return t.toByteArray();
    }

    private static void entry(ByteArrayOutputStream t, int tag, int type, int count, int value, boolean little) {
        short16(t, tag, little);
        short16(t, type, little);
        int32(t, count, little);
        short16(t, value, little);
        short16(t, 0, little);
    }

    private static void short16(ByteArrayOutputStream t, int v, boolean little) {
        if (little) t.writeBytes(new byte[]{(byte) v, (byte) (v >> 8)});
        else t.writeBytes(new byte[]{(byte) (v >> 8), (byte) v});
    }

    private static void int32(ByteArrayOutputStream t, int v, boolean little) {
        if (little) { short16(t, v & 0xFFFF, true); short16(t, v >>> 16, true); }
        else { short16(t, v >>> 16, false); short16(t, v & 0xFFFF, false); }
    }

    @Test
    void readsTheOrientationInBothByteOrders() {
        for (int o = 1; o <= 8; o++) {
            assertEquals(o, Images.orientation(exif(o, true)), "II " + o);
            assertEquals(o, Images.orientation(exif(o, false)), "MM " + o);
        }
        assertEquals(1, Images.orientation(new byte[]{1, 2, 3}), "kein JPEG");
        assertEquals(1, Images.orientation(exif(99, true)), "Unsinn");
        byte[] cut = exif(6, true);
        assertEquals(1, Images.orientation(java.util.Arrays.copyOf(cut, 20)), "abgeschnitten");
    }

    /** 2 x 1 Pixel: links rot, rechts blau. */
    private static Image redBlue() {
        WritableImage i = new WritableImage(2, 1);
        i.getPixelWriter().setColor(0, 0, Color.RED);
        i.getPixelWriter().setColor(1, 0, Color.BLUE);
        return i;
    }

    @Test
    void turnsThePixels() throws Exception {
        Fx.start();
        Fx.run(() -> {
            Image six = Images.orient(redBlue(), 6); // 90 Grad im Uhrzeigersinn: rot oben, blau unten
            assertEquals(1, (int) six.getWidth());
            assertEquals(2, (int) six.getHeight());
            assertEquals(Color.RED, six.getPixelReader().getColor(0, 0));
            assertEquals(Color.BLUE, six.getPixelReader().getColor(0, 1));
            Image eight = Images.orient(redBlue(), 8); // gegen den Uhrzeigersinn: blau oben
            assertEquals(Color.BLUE, eight.getPixelReader().getColor(0, 0));
            Image three = Images.orient(redBlue(), 3);
            assertEquals(Color.BLUE, three.getPixelReader().getColor(0, 0));
            Image two = Images.orient(redBlue(), 2); // nur gespiegelt
            assertEquals(Color.BLUE, two.getPixelReader().getColor(0, 0));
            assertSame(redBlue().getClass(), Images.orient(redBlue(), 1).getClass());
        });
    }

    @Test
    void photoFromAPhoneStandsUpright() throws Exception {
        Fx.start();
        // Echtes JPEG, quer gespeichert (40 x 20), mit Ausrichtung 6 davor gesetzt
        BufferedImage wide = new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        ImageIO.write(wide, "jpg", jpeg);
        byte[] plain = jpeg.toByteArray();
        byte[] head = exif(6, true);
        // EXIF-Block hinter das SOI des echten Bildes setzen
        ByteArrayOutputStream withExif = new ByteArrayOutputStream();
        withExif.writeBytes(java.util.Arrays.copyOf(head, head.length - 4)); // ohne das SOS am Ende
        withExif.write(plain, 2, plain.length - 2);
        Path photo = Files.write(dir.resolve("handy.jpg"), withExif.toByteArray());
        Image upright = Images.read(photo);
        assertEquals(20, (int) upright.getWidth());
        assertEquals(40, (int) upright.getHeight());
    }

    @Test
    void svgBecomesAPicture() throws Exception {
        Fx.start();
        Path svg = Files.writeString(dir.resolve("icon.svg"), """
                <svg xmlns="http://www.w3.org/2000/svg" width="24" height="12" viewBox="0 0 24 12">
                  <rect x="0" y="0" width="12" height="12" fill="#ff0000"/>
                  <image href="https://example.com/x.png" width="1" height="1"/>
                </svg>
                """);
        Image i = Images.read(svg);
        // Klein angegeben, gross gezeichnet, damit es beim Zoomen scharf bleibt
        assertEquals(Svg.MIN_SIDE, (int) i.getWidth());
        assertEquals(Svg.MIN_SIDE / 2, (int) i.getHeight());
        PixelReader r = i.getPixelReader();
        Color left = r.getColor(10, 10);
        assertTrue(left.getRed() > 0.9 && left.getBlue() < 0.1, "links rot: " + left);
        assertEquals(0, r.getColor(Svg.MIN_SIDE - 10, 10).getOpacity(), 0.01, "rechts leer");
        assertThrows(java.io.IOException.class, () -> Images.read(Files.writeString(dir.resolve("kaputt.svg"), "<svg")));
    }

    @Test
    void svgScaleStaysWithinBounds() {
        assertEquals(Svg.MIN_SIDE / 24.0, Svg.scale(24, 12), 1e-9);
        assertEquals(1, Svg.scale(2000, 1000), 1e-9);
        assertEquals(Svg.MAX_SIDE / 10_000.0, Svg.scale(10_000, 50), 1e-9);
    }
}
