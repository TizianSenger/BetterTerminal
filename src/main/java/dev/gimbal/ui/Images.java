package dev.gimbal.ui;

import java.util.Locale;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Liest Bilddateien, auch WebP, das JavaFX selbst nicht kennt, und SVG. Fotos vom Handy stehen richtig herum: Die
 * Kamera speichert oft quer und vermerkt die Drehung nur in den EXIF-Daten. Blockiert, also im Hintergrund aufrufen.
 */
public final class Images {
    /** So viel vom Anfang einer JPEG-Datei reicht fuer die EXIF-Daten. */
    private static final int HEAD = 128 * 1024;

    private Images() {}

    public static Image read(Path f) throws IOException {
        String name = f.toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".svg")) return Svg.render(f);
        if (name.endsWith(".webp") || name.endsWith(".tif") || name.endsWith(".tiff")) {
            BufferedImage b = ImageIO.read(f.toFile());
            if (b == null) throw new IOException("Unknown image format");
            return SwingFXUtils.toFXImage(b, null);
        }
        byte[] bytes = Files.readAllBytes(f);
        Image i;
        try (InputStream in = new ByteArrayInputStream(bytes)) {
            i = new Image(in);
        }
        if (i.isError()) throw new IOException(i.getException());
        return orient(i, orientation(bytes));
    }

    /**
     * EXIF-Ausrichtung einer JPEG-Datei: 1 = richtig herum, 6 = um 90 Grad im Uhrzeigersinn zu drehen, 8 = gegen
     * den Uhrzeigersinn, 3 = auf dem Kopf, 2, 4, 5, 7 = zusaetzlich gespiegelt. Ohne Angabe 1.
     */
    static int orientation(byte[] jpeg) {
        int end = Math.min(jpeg.length, HEAD);
        if (end < 4 || u8(jpeg, 0) != 0xFF || u8(jpeg, 1) != 0xD8) return 1;
        int at = 2;
        while (at + 4 <= end && u8(jpeg, at) == 0xFF) {
            int marker = u8(jpeg, at + 1);
            int length = (u8(jpeg, at + 2) << 8) | u8(jpeg, at + 3);
            if (marker == 0xDA || length < 2) return 1; // Bilddaten beginnen, kein EXIF davor
            int body = at + 4;
            if (marker == 0xE1 && body + 6 <= end && "Exif".equals(new String(jpeg, body, 4, java.nio.charset.StandardCharsets.US_ASCII))) {
                return tiffOrientation(jpeg, body + 6, Math.min(end, at + 2 + length));
            }
            at += 2 + length;
        }
        return 1;
    }

    private static int tiffOrientation(byte[] b, int tiff, int end) {
        if (tiff + 8 > end) return 1;
        boolean little = b[tiff] == 'I' && b[tiff + 1] == 'I';
        if (!little && !(b[tiff] == 'M' && b[tiff + 1] == 'M')) return 1;
        long ifd = u32(b, tiff + 4, little);
        int entries = tiff + (int) ifd;
        if (ifd < 8 || entries + 2 > end) return 1;
        int count = u16(b, entries, little);
        for (int i = 0; i < count; i++) {
            int e = entries + 2 + i * 12;
            if (e + 12 > end) return 1;
            if (u16(b, e, little) == 0x0112) {
                int value = u16(b, e + 8, little);
                return value >= 1 && value <= 8 ? value : 1;
            }
        }
        return 1;
    }

    private static int u8(byte[] b, int i) {
        return b[i] & 0xFF;
    }

    private static int u16(byte[] b, int i, boolean little) {
        return little ? u8(b, i) | u8(b, i + 1) << 8 : u8(b, i) << 8 | u8(b, i + 1);
    }

    private static long u32(byte[] b, int i, boolean little) {
        return little ? (u16(b, i, true) | (long) u16(b, i + 2, true) << 16) : ((long) u16(b, i, false) << 16 | u16(b, i + 2, false));
    }

    /** Dreht und spiegelt die Pixel, wie es die EXIF-Ausrichtung verlangt. */
    static Image orient(Image src, int orientation) {
        if (orientation <= 1 || orientation > 8) return src;
        int w = (int) src.getWidth();
        int h = (int) src.getHeight();
        boolean swap = orientation >= 5;
        int ow = swap ? h : w;
        int oh = swap ? w : h;
        int[] in = new int[w * h];
        src.getPixelReader().getPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(), in, 0, w);
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int ox;
                int oy;
                switch (orientation) {
                    case 2 -> { ox = w - 1 - x; oy = y; }
                    case 3 -> { ox = w - 1 - x; oy = h - 1 - y; }
                    case 4 -> { ox = x; oy = h - 1 - y; }
                    case 5 -> { ox = y; oy = x; }
                    case 6 -> { ox = h - 1 - y; oy = x; }
                    case 7 -> { ox = h - 1 - y; oy = w - 1 - x; }
                    default -> { ox = y; oy = w - 1 - x; } // 8
                }
                out[oy * ow + ox] = in[y * w + x];
            }
        }
        WritableImage result = new WritableImage(ow, oh);
        result.getPixelWriter().setPixels(0, 0, ow, oh, PixelFormat.getIntArgbInstance(), out, 0, ow);
        return result;
    }
}
