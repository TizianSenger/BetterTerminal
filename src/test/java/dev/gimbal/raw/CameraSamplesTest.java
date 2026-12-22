package dev.gimbal.raw;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Echte Fotos von raw.pixls.us (frei, CC0) in .cache/raw-samples: Das entwickelte Bild muss dem gleichen, das die
 * Kamera selbst hineingeschrieben hat. Fehlt eine Datei, wird sie uebersprungen; laden: siehe docs/entwickeln.md.
 */
class CameraSamplesTest {
    private static final Path SAMPLES = Path.of(".cache/raw-samples");

    @ParameterizedTest
    @CsvSource({
        "gh4.rw2, 0.90", // Panasonic, Packung Version 4
        "g9.rw2, 0.60", // Panasonic, Version 5; feines Laub, deshalb weniger
        "em10.orf, 0.75", // Olympus, komprimiert
        "em5.orf, 0.75",
        "xa1.raf, 0.70", // Fujifilm Bayer, 12 Bit gepackt
        "xe1.raf, 0.85", // Fujifilm X-Trans, 12 Bit gepackt
        "xt2.raf, 0.95", // Fujifilm X-Trans, 16 Bit
        "m50.cr3, 0.90"}) // Canon CR3, verlustfrei mit CRX
    void developsLikeTheCamera(String name, double least) throws Exception {
        Path file = SAMPLES.resolve(name);
        Assumptions.assumeTrue(Files.isRegularFile(file), "Beispiel fehlt: " + name);
        byte[] data = Files.readAllBytes(file);
        RawPhoto photo = RawPhoto.read(data);
        assertTrue(photo.developed(), name + ": " + photo.problem());
        BufferedImage developed = photo.develop(RawPhoto.Settings.NONE);
        BufferedImage camera = Preview.largest(data);
        assertNotNull(camera);
        double r = correlation(small(developed), small(camera));
        assertTrue(r >= least, name + ": Uebereinstimmung mit dem Bild der Kamera nur " + r);
    }

    /** C-RAW mit Wavelets liest Gimbal noch nicht selbst; dann bleibt das Bild der Kamera und ein Hinweis, warum. */
    @Test
    void canonCRawStillShowsTheCameraPicture() throws Exception {
        Path file = SAMPLES.resolve("eosr-craw.cr3");
        Assumptions.assumeTrue(Files.isRegularFile(file));
        RawPhoto photo = RawPhoto.read(Files.readAllBytes(file));
        assertFalse(photo.developed());
        assertTrue(photo.problem().contains("C-RAW"), photo.problem());
        assertNotNull(photo.develop(RawPhoto.Settings.NONE), "das Bild der Kamera");
    }

    private static BufferedImage small(BufferedImage s) {
        int w = 64;
        int h = Math.max(1, s.getHeight() * w / s.getWidth());
        BufferedImage o = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        var g = o.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(s, 0, 0, w, h, null);
        g.dispose();
        return o;
    }

    private static double luma(int p) {
        return 0.3 * (p >> 16 & 255) + 0.59 * (p >> 8 & 255) + 0.11 * (p & 255);
    }

    /** Wie gleich die Helligkeiten beider Bilder verlaufen, 1 = genau gleich. */
    static double correlation(BufferedImage a, BufferedImage b) {
        int h = Math.min(a.getHeight(), b.getHeight());
        double sa = 0, sb = 0, sab = 0, saa = 0, sbb = 0;
        int n = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                double la = luma(a.getRGB(x, y));
                double lb = luma(b.getRGB(x, y));
                sa += la;
                sb += lb;
                sab += la * lb;
                saa += la * la;
                sbb += lb * lb;
                n++;
            }
        }
        double cov = sab / n - sa / n * sb / n;
        return cov / Math.sqrt((saa / n - sa / n * sa / n) * (sbb / n - sb / n * sb / n));
    }
}
