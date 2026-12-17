import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Zeichnet das App-Icon: der Kopf des Gimbal-Roboters mit einem Prompt als Gesicht. Jede Groesse wird eigens gezeichnet;
 * ganz klein faellt die Antenne weg, damit das Gesicht lesbar bleibt.
 *
 * <p>Aufruf im Hauptordner des Projekts: {@code java scripts/icon/GimbalIcon.java}
 */
public final class GimbalIcon {
    private static final Color IVORY = new Color(0xfff1dc);
    private static final Color SCREEN = new Color(0x0b1a1c);
    private static final Color MINT = new Color(0x7dffd2);
    private static final Color BULB = new Color(0x2fcf9f);

    private GimbalIcon() {}

    private static Shape box(double x, double y, double w, double h, double radius) {
        return new RoundRectangle2D.Double(x, y, w, h, 2 * radius, 2 * radius);
    }

    private static void head(Graphics2D g, double x, double y, double w, double h, double radius) {
        g.setPaint(new GradientPaint(0, (float) y, new Color(0xff6a3a), 0, (float) (y + h), new Color(0xe2431a)));
        g.fill(box(x, y, w, h, radius));
    }

    private static void prompt(Graphics2D g, double cx, double cy, double size, double weight) {
        g.setColor(MINT);
        g.setStroke(new BasicStroke((float) (weight * size), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        Path2D arrow = new Path2D.Double();
        arrow.moveTo(cx - 1.25 * size, cy - 0.85 * size);
        arrow.lineTo(cx - 0.4 * size, cy);
        arrow.lineTo(cx - 1.25 * size, cy + 0.85 * size);
        g.draw(arrow);
        g.draw(new Line2D.Double(cx + 0.25 * size, cy + 0.85 * size, cx + 1.3 * size, cy + 0.85 * size));
    }

    /** Zeichenflaeche 1024 x 1024. */
    private static void draw(Graphics2D g, int px) {
        if (px <= 24) {
            head(g, 16, 16, 992, 992, 230);
            g.setColor(SCREEN);
            g.fill(box(128, 160, 768, 704, 140));
            prompt(g, 512, 512, 222, 0.62);
            return;
        }
        boolean small = px <= 48;
        g.setColor(new Color(0xc9361a));
        g.setStroke(new BasicStroke(small ? 60 : 44, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(512, 100, 512, 240));
        double r = small ? 80 : 64;
        g.setColor(BULB);
        g.fill(new Ellipse2D.Double(512 - r, 20, 2 * r, 2 * r));
        head(g, 64, 170, 896, 834, 224);
        g.setColor(IVORY);
        g.fill(box(164, 288, 696, 598, 166));
        g.setColor(SCREEN);
        g.fill(box(198, 322, 628, 530, 136));
        prompt(g, 512, 587, 156, small ? 0.6 : 0.47);
    }

    private static BufferedImage render(int px) {
        int fine = px < 64 ? 8 : 4; // groesser zeichnen und mitteln gibt saubere Kanten
        BufferedImage big = new BufferedImage(px * fine, px * fine, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = big.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.scale(px * fine / 1024.0, px * fine / 1024.0);
        draw(g, px);
        g.dispose();
        BufferedImage out = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < px; y++) {
            for (int x = 0; x < px; x++) out.setRGB(x, y, average(big, x * fine, y * fine, fine));
        }
        return out;
    }

    private static int average(BufferedImage image, int left, int top, int n) {
        long a = 0, r = 0, g = 0, b = 0;
        for (int y = top; y < top + n; y++) {
            for (int x = left; x < left + n; x++) {
                int c = image.getRGB(x, y);
                int alpha = c >>> 24;
                a += alpha;
                r += (long) alpha * (c >> 16 & 255);
                g += (long) alpha * (c >> 8 & 255);
                b += (long) alpha * (c & 255);
            }
        }
        return a == 0 ? 0 : (int) (a / (n * n)) << 24 | (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a);
    }

    /** ICO mit PNG-Bildern, wie Windows es seit Vista liest. */
    private static void writeIco(Path file, int... sizes) throws IOException {
        List<byte[]> images = new ArrayList<>();
        for (int px : sizes) {
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(render(px), "png", png);
            images.add(png.toByteArray());
        }
        int offset = 6 + 16 * sizes.length;
        ByteBuffer out = ByteBuffer.allocate(offset + images.stream().mapToInt(i -> i.length).sum()).order(ByteOrder.LITTLE_ENDIAN);
        out.putShort((short) 0).putShort((short) 1).putShort((short) sizes.length);
        for (int i = 0; i < sizes.length; i++) {
            byte side = (byte) (sizes[i] >= 256 ? 0 : sizes[i]);
            out.put(side).put(side).put((byte) 0).put((byte) 0).putShort((short) 1).putShort((short) 32);
            out.putInt(images.get(i).length).putInt(offset);
            offset += images.get(i).length;
        }
        images.forEach(out::put);
        Files.write(file, out.array());
    }

    public static void main(String[] args) throws IOException {
        Path icons = Path.of("src/main/resources/dev/gimbal/icon");
        for (int px : new int[]{16, 24, 32, 48, 64, 256}) {
            ImageIO.write(render(px), "png", new File(icons.toFile(), "gimbal-" + px + ".png"));
        }
        writeIco(Path.of("scripts/gimbal.ico"), 16, 20, 24, 32, 40, 48, 64, 128, 256);
    }
}
