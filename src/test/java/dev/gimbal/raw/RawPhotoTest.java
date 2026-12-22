package dev.gimbal.raw;

import dev.gimbal.raw.RawPhoto.Settings;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Rohdaten lesen und entwickeln: an kuenstlichen Dateien und, wenn sie da sind, an echten Fotos. */
class RawPhotoTest {
    /** Freie Fotos von raw.pixls.us (CC0); zu gross fuer das Repository. */
    private static final Path SAMPLES = Path.of(".cache/raw-samples");

    private static int[] rgb(BufferedImage i, double x, double y) {
        Color c = new Color(i.getRGB((int) (x * i.getWidth()), (int) (y * i.getHeight())));
        return new int[]{c.getRed(), c.getGreen(), c.getBlue()};
    }

    /** Links oben rot, rechts oben gruen, links unten blau, rechts unten grau. */
    private static void assertScene(BufferedImage i) {
        for (int patch = 0; patch < 3; patch++) {
            int[] c = rgb(i, patch == 1 ? 0.75 : 0.25, patch == 2 ? 0.75 : 0.25);
            for (int other = 0; other < 3; other++) if (other != patch) assertTrue(c[patch] > c[other] + 40, patch + ": " + Arrays.toString(c));
        }
        assertGray(rgb(i, 0.75, 0.75));
    }

    private static void assertGray(int[] c) {
        assertTrue(Math.abs(c[0] - c[1]) < 6 && Math.abs(c[1] - c[2]) < 6 && c[1] > 60 && c[1] < 250, "grau: " + Arrays.toString(c));
    }

    private static BufferedImage develop(byte[] file) throws IOException {
        RawPhoto photo = RawPhoto.read(file);
        assertTrue(photo.developed(), photo.problem());
        assertEquals("", photo.problem());
        return photo.develop(Settings.NONE);
    }

    private static byte[] jpeg(int w, int h, Color... halves) throws IOException {
        BufferedImage i = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = i.createGraphics();
        for (int k = 0; k < halves.length; k++) {
            g.setColor(halves[k]);
            g.fillRect(k * w / halves.length, 0, w, h);
        }
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(i, "jpg", out);
        return out.toByteArray();
    }

    // ---------------------------------------------------------------- Formate

    @Test
    void readsPlainDng() throws Exception {
        BufferedImage i = develop(RawFiles.dng(1, Map.of(), null));
        assertEquals("96x64", i.getWidth() + "x" + i.getHeight());
        assertScene(i);
    }

    @Test
    void readsEveryWayOfPacking() throws Exception {
        short[] scene = RawFiles.scene(2, 1.5, 256, 4095 - 256);
        for (int parts = 1; parts <= 2; parts++) {
            byte[] packed = RawFiles.losslessJpeg(scene, RawFiles.WIDTH / parts, RawFiles.HEIGHT, parts, 12);
            assertScene(develop(RawFiles.dng(1, 7, 16, packed, Map.of(), null)));
        }
        // 12 Bit dicht an dicht
        byte[] tight = new byte[scene.length * 3 / 2];
        for (int i = 0, k = 0; i < scene.length; i += 2) {
            int two = scene[i] << 12 | scene[i + 1];
            for (int b = 16; b >= 0; b -= 8) tight[k++] = (byte) (two >> b);
        }
        assertScene(develop(RawFiles.dng(1, 1, 12, tight, Map.of(), null)));
        // Zwei Kacheln, die ueber den Rand hinausstehen
        byte[] tile = RawFiles.losslessJpeg(tile(scene, 0), 64, 64, 1, 12);
        byte[] next = RawFiles.losslessJpeg(tile(scene, 64), 64, 64, 1, 12);
        byte[] both = Arrays.copyOf(tile, tile.length + next.length);
        System.arraycopy(next, 0, both, tile.length, next.length);
        assertScene(develop(RawFiles.dng(1, 7, 16, both, Map.of(0x142, RawFiles.longs(64), 0x143, RawFiles.longs(64),
                0x144, RawFiles.longs(8, 8 + tile.length), 0x145, RawFiles.longs(tile.length, next.length)), null)));
    }

    private static short[] tile(short[] scene, int left) {
        short[] out = new short[64 * 64];
        for (int i = 0; i < out.length; i++) out[i] = scene[i / 64 * RawFiles.WIDTH + Math.min(RawFiles.WIDTH - 1, left + i % 64)];
        return out;
    }

    @Test
    void readsCanonNikonAndSony() throws Exception {
        BufferedImage nikon = develop(RawFiles.nef());
        assertEquals("92x60", nikon.getWidth() + "x" + nikon.getHeight(), "nur der belichtete Teil");
        // Die Kamera sieht Farben anders als ein Bildschirm; Grau bleibt bei jeder grau
        for (byte[] file : List.of(RawFiles.nef(), RawFiles.arw())) assertScene(develop(file));
        BufferedImage canon = develop(RawFiles.cr2());
        int[] red = rgb(canon, 0.25, 0.25);
        int[] blue = rgb(canon, 0.25, 0.75);
        assertTrue(red[0] > red[2] && blue[2] > blue[0], Arrays.toString(red) + Arrays.toString(blue));
    }

    @Test
    void usesLinearizationCropAndActiveArea() throws Exception {
        long[] twice = new long[2048];
        for (int i = 0; i < twice.length; i++) twice[i] = 2L * i;
        long[] half = RawFiles.wide(RawFiles.scene(2, 1.5, 256, 4095 - 256));
        for (int i = 0; i < half.length; i++) half[i] /= 2;
        BufferedImage i = develop(RawFiles.dng(1, 1, 16, RawFiles.little(2, half), Map.of(50712, RawFiles.shorts(twice),
                // Die Flaeche beginnt eine Zeile und eine Spalte weiter innen, dort faengt das Muster mit Blau an
                50829, RawFiles.longs(1, 1, 63, 95), 33422, RawFiles.bytes(1, (byte) 2, (byte) 1, (byte) 1, (byte) 0),
                50714, RawFiles.shorts(256, 256, 256, 256), 50713, RawFiles.shorts(2, 2),
                50719, RawFiles.fractions(5, 1, 1), 50720, RawFiles.fractions(5, 90, 60)), null));
        assertEquals("90x60", i.getWidth() + "x" + i.getHeight());
        assertScene(i);
    }

    /** Eine Flaeche, deren Ende vor dem Anfang liegt: Das ist ein Fehler in der Datei, entwickelt wird dann alles. */
    @Test
    void survivesAnActiveAreaTheWrongWayRound() throws Exception {
        BufferedImage i = develop(RawFiles.dng(1, Map.of(50829, RawFiles.longs(10, 10, 5, 5)), null));
        assertTrue(i.getWidth() > 2 && i.getHeight() > 2, i.getWidth() + "x" + i.getHeight());
    }

    @Test
    void readsFinishedColors() throws Exception {
        long[] values = new long[RawFiles.WIDTH * RawFiles.HEIGHT * 3];
        for (int i = 0; i < values.length; i++) values[i] = 256 + new int[]{800, 1600, 1067}[i % 3];
        BufferedImage i = develop(RawFiles.dng(1, 1, 16, RawFiles.little(2, values),
                Map.of(0x115, RawFiles.shorts(3), 0x102, RawFiles.shorts(16, 16, 16), 0x106, RawFiles.shorts(34892)), null));
        assertGray(rgb(i, 0.5, 0.5));
    }

    // ---------------------------------------------------------------- Entwickeln

    @Test
    void developsBrighterDarkerWarmerAndCooler() throws Exception {
        RawPhoto photo = RawPhoto.read(RawFiles.dng(1, Map.of(), null));
        int normal = rgb(photo.develop(Settings.NONE), 0.75, 0.75)[1];
        assertTrue(rgb(photo.develop(new Settings(1, 0, 0)), 0.75, 0.75)[1] > normal + 15);
        assertTrue(rgb(photo.develop(new Settings(-1, 0, 0)), 0.75, 0.75)[1] < normal - 15);
        int[] warm = rgb(photo.develop(new Settings(0, 0.5, 0)), 0.75, 0.75);
        assertTrue(warm[0] > warm[1] && warm[1] > warm[2], Arrays.toString(warm));
        int[] cool = rgb(photo.develop(new Settings(0, -0.5, 0)), 0.75, 0.75);
        assertTrue(cool[0] < cool[2], Arrays.toString(cool));
        int[] pink = rgb(photo.develop(new Settings(0, 0, 0.5)), 0.75, 0.75);
        assertTrue(pink[1] < pink[0] && pink[1] < pink[2], Arrays.toString(pink));
    }

    @Test
    void followsTheBrightnessOfTheCamera() throws Exception {
        Color dark = new Color(40, 40, 40);
        int[] seen = rgb(develop(RawFiles.dng(1, Map.of(), jpeg(96, 64, dark))), 0.75, 0.75);
        assertTrue(Math.abs(seen[1] - 40) < 8, "wie im Bild der Kamera: " + Arrays.toString(seen));
    }

    @Test
    void brightLightsStayNeutralAndComeBack() throws Exception {
        long[] values = new long[RawFiles.WIDTH * RawFiles.HEIGHT];
        // Gruen ist gesaettigt, Rot und Blau noch nicht: ohne Vorsicht wuerde das rosa
        for (int i = 0; i < values.length; i++) values[i] = (i / RawFiles.WIDTH & 1) + (i & 1) == 1 ? 4095 : 3000;
        RawPhoto photo = RawPhoto.read(RawFiles.dng(1, 1, 16, RawFiles.little(2, values), Map.of(), null));
        int[] c = rgb(photo.develop(Settings.NONE), 0.5, 0.5);
        assertTrue(c[0] > 245 && c[1] > 245 && c[2] > 245, Arrays.toString(c));
        int[] darker = rgb(photo.develop(new Settings(-2, 0, 0)), 0.5, 0.5);
        assertTrue(darker[1] < 250 && Math.abs(darker[0] - darker[1]) < 40, Arrays.toString(darker));
    }

    @Test
    void turnsLikeTheCameraWasHeld() throws Exception {
        BufferedImage right = develop(RawFiles.dng(6, Map.of(), null));
        assertEquals("64x96", right.getWidth() + "x" + right.getHeight());
        assertTrue(rgb(right, 0.75, 0.25)[0] > rgb(right, 0.75, 0.25)[1] + 40, "Rot ist jetzt rechts oben");
        BufferedImage one = new BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB);
        one.setRGB(0, 0, -1);
        int[][] corners = {{0, 0}, {2, 0}, {2, 1}, {0, 1}, {0, 0}, {1, 0}, {1, 2}, {0, 2}};
        for (int how = 1; how <= 8; how++) assertEquals(-1, Turn.apply(one, how).getRGB(corners[how - 1][0], corners[how - 1][1]), "Lage " + how);
    }

    // ---------------------------------------------------------------- Was nicht geht

    @Test
    void fallsBackToThePictureOfTheCamera() throws Exception {
        byte[] preview = jpeg(120, 80, Color.RED, Color.BLUE);
        RawPhoto photo = RawPhoto.read(RawFiles.dng(6, 9999, 16, new byte[RawFiles.WIDTH * RawFiles.HEIGHT], Map.of(), preview));
        assertFalse(photo.developed());
        assertFalse(photo.problem().isEmpty());
        BufferedImage i = photo.develop(new Settings(1, 0, 0));
        assertEquals("80x120", i.getWidth() + "x" + i.getHeight(), "auch das steht richtig herum");
        byte[] other = new byte[preview.length + 40]; // etwa CR3: kein TIFF, aber mit JPEG darin
        System.arraycopy(preview, 0, other, 40, preview.length);
        assertEquals(120, RawPhoto.read(other).develop(Settings.NONE).getWidth());
    }

    @Test
    void saysWhenAFileIsBroken() {
        assertThrows(IOException.class, () -> RawPhoto.read("kein Foto".getBytes()));
        byte[] whole = RawFiles.nef();
        for (int length : new int[]{4, 100, whole.length / 2}) assertThrows(IOException.class, () -> RawPhoto.read(Arrays.copyOf(whole, length)));
        assertThrows(IOException.class, () -> RawPhoto.read(RawFiles.dng(1, Map.of(33422, RawFiles.bytes(1, new byte[36])), null)), "X-Trans");
        assertTrue(RawPhoto.handles(Path.of("a.CR2")) && RawPhoto.handles(Path.of("b.dng")) && !RawPhoto.handles(Path.of("c.jpg")));
    }

    @Test
    void knowsCamerasByName() {
        assertNotSame(Cameras.find("NIKON CORPORATION", "NIKON D750"), Cameras.find("NIKON CORPORATION", "NIKON D7500"));
        assertEquals("eos 350d", Cameras.find("Canon", "Canon EOS DIGITAL REBEL XT").model());
        assertEquals("sony", Cameras.find("SONY", "ILCE-99M9").maker(), "ganz neu: die aehnlichste");
        assertNull(Cameras.find("Unbekannt", "X"));
    }

    // ---------------------------------------------------------------- Echte Fotos

    /** Das entwickelte Foto soll aussehen wie das, das die Kamera selbst gemacht hat. */
    @TestFactory
    Stream<DynamicTest> realPhotosLookLikeTheCameraMadeThem() throws IOException {
        if (!Files.isDirectory(SAMPLES)) return Stream.empty();
        try (Stream<Path> files = Files.list(SAMPLES)) {
            return files.filter(RawPhoto::handles).toList().stream().map(f -> DynamicTest.dynamicTest(f.getFileName().toString(), () -> {
                RawPhoto photo = RawPhoto.open(f);
                BufferedImage mine = photo.develop(Settings.NONE);
                BufferedImage theirs = RawPhoto.preview(f);
                assertTrue(difference(mine, theirs) < 18, "Abstand " + difference(mine, theirs));
            }));
        }
    }

    /** Mittlerer Abstand der Farben, grob gerastert: Kameras gleichen Verzeichnung aus und schaerfen, das zaehlt nicht. */
    private static double difference(BufferedImage a, BufferedImage b) {
        double sum = 0;
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 24; x++) {
                double[] p = field(a, x, y);
                double[] q = field(b, x, y);
                for (int c = 0; c < 3; c++) sum += Math.abs(p[c] - q[c]);
            }
        }
        return sum / (16 * 24 * 3);
    }

    private static double[] field(BufferedImage i, int x, int y) {
        double[] out = new double[3];
        int n = 12;
        for (int k = 0; k < n * n; k++) {
            int[] c = rgb(i, (x + (k % n + 0.5) / n) / 24, (y + (k / n + 0.5) / n) / 16);
            for (int j = 0; j < 3; j++) out[j] += c[j] / (double) (n * n);
        }
        return out;
    }
}
