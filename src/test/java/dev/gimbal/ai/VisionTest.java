package dev.gimbal.ai;

import dev.gimbal.ai.Vision.Face;
import dev.gimbal.ai.Vision.Job;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;

/** Die mitgelieferten Modelle an einfachen, gezeichneten Bildern. Ohne Modelle werden diese Tests uebersprungen. */
@EnabledIf("dev.gimbal.ai.Vision#available")
class VisionTest {
    /** Ein Himmel mit Verlauf, davor eine rote Kugel. */
    private static BufferedImage ball(int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, new Color(90, 140, 210), 0, h, new Color(200, 220, 240)));
        g.fillRect(0, 0, w, h);
        g.setPaint(new GradientPaint(0, h * 0.3f, new Color(240, 70, 50), 0, h * 0.7f, new Color(120, 10, 10)));
        g.fillOval(w * 3 / 8, h * 3 / 8, w / 4, h / 4);
        g.dispose();
        return out;
    }

    private static int red(BufferedImage image, double x, double y) {
        int p = image.getRGB((int) (x * image.getWidth()), (int) (y * image.getHeight()));
        return (p >> 16 & 0xFF) - (p & 0xFF);
    }

    @Test
    void enlargesInTilesWithoutSeams() throws Exception {
        List<Double> seen = new ArrayList<>();
        BufferedImage large = Vision.enlarge(ball(280, 60), new Job(), seen::add);
        assertEquals("1120x240", large.getWidth() + "x" + large.getHeight());
        assertTrue(seen.get(seen.size() - 1) >= 0.99);
        // Bei 256 beginnt eine neue Kachel; der Himmel laeuft trotzdem glatt durch
        for (int y = 10; y < 240; y += 30) {
            assertEquals(large.getRGB(1020, y) >> 8 & 0xFF, large.getRGB(1027, y) >> 8 & 0xFF, 6);
        }
        assertTrue(red(large, 0.5, 0.5) > 60 && red(large, 0.05, 0.5) < 0);
    }

    @Test
    void enlargesOnTheProcessorToo(@TempDir Path dir) throws Exception {
        BufferedImage half = ball(40, 40);
        for (int y = 0; y < 40; y++) half.setRGB(0, y, 0);
        ImageIO.write(half, "png", dir.resolve("in.png").toFile());
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        Worker.work("enlarge", dir, null, new PrintStream(said, true, StandardCharsets.UTF_8));
        BufferedImage out = ImageIO.read(dir.resolve("out.png").toFile());
        assertEquals(160, out.getWidth());
        assertEquals(0, out.getRGB(0, 80) >>> 24, "Durchsichtiges bleibt es");
        assertEquals(255, out.getRGB(80, 80) >>> 24);
        assertTrue(said.toString(StandardCharsets.UTF_8).contains("progress 100"));
        assertThrows(IllegalArgumentException.class, () -> Worker.work("quatsch", dir, null, new PrintStream(said, true, StandardCharsets.UTF_8)));
    }

    @Test
    void removesThings() throws Exception {
        BufferedImage picture = ball(600, 400);
        BufferedImage mask = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = mask.createGraphics();
        g.setColor(Color.WHITE);
        g.fillOval(600 * 3 / 8 - 12, 400 * 3 / 8 - 12, 150 + 24, 100 + 24);
        g.dispose();
        assertTrue(red(picture, 0.5, 0.5) > 60);
        BufferedImage out = Vision.remove(picture, mask, new Job(), p -> { });
        assertTrue(red(out, 0.5, 0.5) < 0, "jetzt ist dort Himmel");
        assertEquals(picture.getRGB(20, 20), out.getRGB(20, 20), "ausserhalb Punkt fuer Punkt dasselbe");
        BufferedImage nothing = Vision.remove(picture, new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB), new Job(), p -> { });
        assertEquals(picture.getRGB(300, 200), nothing.getRGB(300, 200));
    }

    @Test
    void findsTheSubject() throws Exception {
        BufferedImage mask = Vision.subject(ball(500, 400), new Job(), p -> { });
        assertEquals(500, mask.getWidth());
        assertTrue((mask.getRGB(250, 200) & 0xFF) > 220, "die Kugel");
        assertTrue((mask.getRGB(20, 20) & 0xFF) < 30, "der Himmel nicht");
    }

    @Test
    void findsNoFaceInTheSky() throws Exception {
        assertEquals(List.of(), Vision.faces(ball(300, 200), new Job()));
        Face f = new Face(1, 2, 10, 10, 3.5, 4, 5, 6);
        assertEquals(f, Worker.readFace(Worker.write(f)));
        assertEquals(1, Tasks.overlap(f, f), 1e-9);
        assertEquals(0, Tasks.overlap(f, new Face(50, 50, 10, 10, 0, 0, 0, 0)));
        assertEquals(1 / 3.0, Tasks.overlap(f, new Face(6, 2, 10, 10, 0, 0, 0, 0)), 1e-9);
    }

    @Test
    void canBeCancelled() {
        Job job = new Job();
        assertThrows(CancellationException.class, () -> Vision.subject(ball(200, 200), job, p -> job.cancel()));
        assertTrue(job.cancelled());
        assertThrows(CancellationException.class, () -> Vision.faces(ball(20, 20), job), "auch schon vor dem Start");
    }
}
