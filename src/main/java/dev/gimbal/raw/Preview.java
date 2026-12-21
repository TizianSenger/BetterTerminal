package dev.gimbal.raw;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * Das fertige JPEG, das fast jede Kamera in ihre Rohdaten legt. Gesucht wird nach den Marken von JPEG, das geht bei allen
 * Herstellern gleich.
 */
final class Preview {
    private Preview() {}

    /** @return null = keins dabei */
    static BufferedImage largest(byte[] data) {
        int best = -1;
        long most = 0;
        for (int i = 0; i + 3 < data.length; i++) {
            if (data[i] != (byte) 0xFF || data[i + 1] != (byte) 0xD8 || data[i + 2] != (byte) 0xFF) continue;
            long size = pixels(data, i);
            if (size > most) {
                most = size;
                best = i;
            }
        }
        if (best < 0) return null;
        try {
            return ImageIO.read(new ByteArrayInputStream(data, best, data.length - best));
        } catch (IOException | RuntimeException e) {
            return null; // kaputt oder in Farben, die Java nicht kennt; es geht auch ohne
        }
    }

    /** Bildpunkte eines gewoehnlichen JPEG an dieser Stelle; 0 = es ist keins. */
    private static long pixels(byte[] data, int start) {
        int at = start + 2;
        while (at + 9 < data.length && data[at] == (byte) 0xFF) {
            int marker = data[at + 1] & 0xFF;
            int length = big(data, at + 2);
            if (marker >= 0xC0 && marker <= 0xC2) return data[at + 4] == 8 ? (long) big(data, at + 5) * big(data, at + 7) : 0;
            if (marker < 0xC0 || marker == 0xDA || length < 2) return 0;
            at += 2 + length;
        }
        return 0;
    }

    private static int big(byte[] data, int at) {
        return (data[at] & 0xFF) << 8 | data[at + 1] & 0xFF;
    }
}
