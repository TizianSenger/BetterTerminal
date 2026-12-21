package dev.gimbal.media;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;

/**
 * Bildbearbeitung ohne Oberflaeche: jede Funktion nimmt ein Bild und gibt ein neues zurueck, das alte bleibt
 * unveraendert. Alles mit Java2D, laeuft also auch im Hintergrund und auf jedem System. Bilder sind immer
 * {@link BufferedImage#TYPE_INT_ARGB}.
 */
public final class ImageOps {
    private ImageOps() {}

    /** Ein Rechteck in Bildpunkten; wird beim Anwenden auf das Bild beschraenkt. */
    public record Box(int x, int y, int width, int height) {
        public static Box of(double x1, double y1, double x2, double y2) {
            int x = (int) Math.floor(Math.min(x1, x2));
            int y = (int) Math.floor(Math.min(y1, y2));
            return new Box(x, y, (int) Math.ceil(Math.max(x1, x2)) - x, (int) Math.ceil(Math.max(y1, y2)) - y);
        }

        /** Auf das Bild beschnitten; null, wenn nichts uebrig bleibt. */
        Box within(int w, int h) {
            int x1 = Math.max(0, x);
            int y1 = Math.max(0, y);
            int x2 = Math.min(w, x + width);
            int y2 = Math.min(h, y + height);
            return x2 <= x1 || y2 <= y1 ? null : new Box(x1, y1, x2 - x1, y2 - y1);
        }
    }

    public static BufferedImage argb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_ARGB) return src;
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    public static BufferedImage copy(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    // ---------------------------------------------------------------- Form

    public static BufferedImage crop(BufferedImage src, Box box) {
        Box b = box.within(src.getWidth(), src.getHeight());
        if (b == null) return copy(src);
        return copy(src.getSubimage(b.x(), b.y(), b.width(), b.height()));
    }

    /** @param quarterTurns im Uhrzeigersinn, negativ dagegen */
    public static BufferedImage rotate(BufferedImage src, int quarterTurns) {
        int q = Math.floorMod(quarterTurns, 4);
        if (q == 0) return copy(src);
        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = q != 2; // 0 ist schon erledigt
        BufferedImage out = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        AffineTransform t = new AffineTransform();
        switch (q) {
            case 1 -> { t.translate(h, 0); t.rotate(Math.PI / 2); }
            case 2 -> { t.translate(w, h); t.rotate(Math.PI); }
            default -> { t.translate(0, w); t.rotate(-Math.PI / 2); }
        }
        g.drawImage(src, t, null);
        g.dispose();
        return out;
    }

    public static BufferedImage flip(BufferedImage src, boolean horizontal) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        if (horizontal) g.drawImage(src, w, 0, -w, h, null);
        else g.drawImage(src, 0, h, w, -h, null);
        g.dispose();
        return out;
    }

    /** Verkleinert in Halbschritten, damit es nicht krisselt; vergroessert bikubisch. */
    public static BufferedImage resize(BufferedImage src, int width, int height) {
        int w = Math.max(1, width);
        int h = Math.max(1, height);
        BufferedImage current = src;
        int cw = src.getWidth();
        int ch = src.getHeight();
        while (cw / 2 >= w && ch / 2 >= h) {
            cw /= 2;
            ch /= 2;
            current = scale(current, cw, ch);
        }
        return cw == w && ch == h && current != src ? current : scale(current, w, h);
    }

    private static BufferedImage scale(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    /** Rand um das Bild, etwa fuer Screenshots in einer Doku. @param radius abgerundete Ecken des Bildes */
    public static BufferedImage frame(BufferedImage src, int padding, Color background, int radius, boolean shadow) {
        int p = Math.max(0, padding);
        BufferedImage out = new BufferedImage(src.getWidth() + 2 * p, src.getHeight() + 2 * p, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        quality(g);
        if (background != null) {
            g.setColor(background);
            g.fillRect(0, 0, out.getWidth(), out.getHeight());
        }
        if (shadow && p > 0) {
            // Weicher Schatten aus mehreren durchscheinenden Lagen, ohne eigenen Weichzeichner
            int steps = Math.min(p, 12);
            for (int i = steps; i > 0; i--) {
                g.setColor(new Color(0, 0, 0, Math.max(1, 40 / steps)));
                g.fill(new RoundRectangle2D.Double(p - i, p - i + steps / 3.0, src.getWidth() + 2.0 * i, src.getHeight() + 2.0 * i, radius + i, radius + i));
            }
        }
        BufferedImage rounded = src;
        if (radius > 0) {
            rounded = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D r = rounded.createGraphics();
            quality(r);
            r.fill(new RoundRectangle2D.Double(0, 0, src.getWidth(), src.getHeight(), radius * 2.0, radius * 2.0));
            r.setComposite(AlphaComposite.SrcIn);
            r.drawImage(src, 0, 0, null);
            r.dispose();
        }
        g.drawImage(rounded, p, p, null);
        g.dispose();
        return out;
    }

    // ---------------------------------------------------------------- Farben

    /**
     * Werte von -1 bis 1, 0 = unveraendert; exposure in Blendenstufen von -2 bis 2.
     *
     * @param temperature negativ kuehler (blauer), positiv waermer (gelber)
     */
    public record Adjust(double brightness, double contrast, double saturation, double exposure, double temperature) {
        public static final Adjust NONE = new Adjust(0, 0, 0, 0, 0);

        public boolean none() {
            return equals(NONE);
        }
    }

    public static BufferedImage adjust(BufferedImage src, Adjust a) {
        if (a.none()) return copy(src);
        // Helligkeit, Belichtung und Kontrast je Kanal vorab als Tabelle, das ist bei grossen Fotos viel schneller
        double gain = Math.pow(2, a.exposure());
        double contrast = a.contrast() >= 0 ? 1 + a.contrast() * 2 : 1 + a.contrast();
        int[] lut = new int[256];
        for (int i = 0; i < 256; i++) {
            double v = i / 255.0 * gain;
            v += a.brightness() * 0.5;
            v = (v - 0.5) * contrast + 0.5;
            lut[i] = clamp((int) Math.round(v * 255));
        }
        double warm = a.temperature() * 30;
        double sat = 1 + a.saturation();
        int w = src.getWidth();
        int h = src.getHeight();
        int[] px = argb(src).getRGB(0, 0, w, h, null, 0, w);
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int r = lut[p >> 16 & 0xFF];
            int g = lut[p >> 8 & 0xFF];
            int b = lut[p & 0xFF];
            if (sat != 1) {
                double grey = 0.299 * r + 0.587 * g + 0.114 * b;
                r = clamp((int) Math.round(grey + (r - grey) * sat));
                g = clamp((int) Math.round(grey + (g - grey) * sat));
                b = clamp((int) Math.round(grey + (b - grey) * sat));
            }
            if (warm != 0) {
                r = clamp((int) Math.round(r + warm));
                b = clamp((int) Math.round(b - warm));
            }
            px[i] = p & 0xFF000000 | r << 16 | g << 8 | b;
        }
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, h, px, 0, w);
        return out;
    }

    public enum Look { GRAYSCALE, SEPIA, INVERT }

    public static BufferedImage look(BufferedImage src, Look look) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] px = argb(src).getRGB(0, 0, w, h, null, 0, w);
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int r = p >> 16 & 0xFF;
            int g = p >> 8 & 0xFF;
            int b = p & 0xFF;
            switch (look) {
                case GRAYSCALE -> r = g = b = (int) Math.round(0.299 * r + 0.587 * g + 0.114 * b);
                case SEPIA -> {
                    int nr = clamp((int) (0.393 * r + 0.769 * g + 0.189 * b));
                    int ng = clamp((int) (0.349 * r + 0.686 * g + 0.168 * b));
                    int nb = clamp((int) (0.272 * r + 0.534 * g + 0.131 * b));
                    r = nr;
                    g = ng;
                    b = nb;
                }
                case INVERT -> {
                    r = 255 - r;
                    g = 255 - g;
                    b = 255 - b;
                }
            }
            px[i] = p & 0xFF000000 | r << 16 | g << 8 | b;
        }
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, h, px, 0, w);
        return out;
    }

    /** Schaerfen (Unscharf maskieren). @param amount 0 bis 2 */
    public static BufferedImage sharpen(BufferedImage src, double amount) {
        if (amount <= 0) return copy(src);
        BufferedImage soft = blurAll(src, 1);
        int w = src.getWidth();
        int h = src.getHeight();
        int[] a = argb(src).getRGB(0, 0, w, h, null, 0, w);
        int[] b = soft.getRGB(0, 0, w, h, null, 0, w);
        for (int i = 0; i < a.length; i++) {
            int p = a[i];
            int q = b[i];
            int r = clamp((int) Math.round((p >> 16 & 0xFF) + amount * ((p >> 16 & 0xFF) - (q >> 16 & 0xFF))));
            int g = clamp((int) Math.round((p >> 8 & 0xFF) + amount * ((p >> 8 & 0xFF) - (q >> 8 & 0xFF))));
            int bl = clamp((int) Math.round((p & 0xFF) + amount * ((p & 0xFF) - (q & 0xFF))));
            a[i] = p & 0xFF000000 | r << 16 | g << 8 | bl;
        }
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, h, a, 0, w);
        return out;
    }

    // ---------------------------------------------------------------- Schwaerzen

    public enum Redaction { BLACK, PIXELATE, BLUR }

    /** Macht einen Bereich unkenntlich, etwa ein Passwort in einem Screenshot. */
    public static BufferedImage redact(BufferedImage src, Box box, Redaction how) {
        BufferedImage out = copy(src);
        Box b = box.within(out.getWidth(), out.getHeight());
        if (b == null) return out;
        Graphics2D g = out.createGraphics();
        // Ersetzen statt darueberlegen: Bei durchsichtigen Bildern schimmerte das Original sonst durch
        g.setComposite(AlphaComposite.Src);
        switch (how) {
            case BLACK -> {
                g.setColor(Color.BLACK);
                g.fillRect(b.x(), b.y(), b.width(), b.height());
            }
            case PIXELATE -> {
                // Grob genug, dass Text nicht mehr lesbar ist, auch bei kleinen Bereichen
                int cell = Math.max(6, Math.min(b.width(), b.height()) / 6);
                for (int y = b.y(); y < b.y() + b.height(); y += cell) {
                    for (int x = b.x(); x < b.x() + b.width(); x += cell) {
                        int cw = Math.min(cell, b.x() + b.width() - x);
                        int ch = Math.min(cell, b.y() + b.height() - y);
                        g.setColor(new Color(average(out, x, y, cw, ch), true));
                        g.fillRect(x, y, cw, ch);
                    }
                }
            }
            case BLUR -> {
                BufferedImage part = copy(out.getSubimage(b.x(), b.y(), b.width(), b.height()));
                g.drawImage(blurAll(part, Math.max(6, Math.min(b.width(), b.height()) / 5)), b.x(), b.y(), null);
            }
        }
        g.dispose();
        return out;
    }

    private static int average(BufferedImage img, int x, int y, int w, int h) {
        long a = 0;
        long r = 0;
        long g = 0;
        long b = 0;
        int n = w * h;
        int[] px = img.getRGB(x, y, w, h, null, 0, w);
        for (int p : px) {
            a += p >>> 24;
            r += p >> 16 & 0xFF;
            g += p >> 8 & 0xFF;
            b += p & 0xFF;
        }
        return (int) (a / n) << 24 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
    }

    /** Dreimal Kastenfilter, das kommt einem weichen Weichzeichner nahe. */
    static BufferedImage blurAll(BufferedImage src, int radius) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] px = argb(src).getRGB(0, 0, w, h, null, 0, w);
        int[] tmp = new int[px.length];
        for (int pass = 0; pass < 3; pass++) {
            box(px, tmp, w, h, radius, true);
            box(tmp, px, w, h, radius, false);
        }
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, h, px, 0, w);
        return out;
    }

    private static void box(int[] in, int[] out, int w, int h, int r, boolean horizontal) {
        int lines = horizontal ? h : w;
        int length = horizontal ? w : h;
        for (int line = 0; line < lines; line++) {
            long sa = 0;
            long sr = 0;
            long sg = 0;
            long sb = 0;
            for (int i = -r; i <= r; i++) {
                int p = in[index(line, Math.max(0, Math.min(length - 1, i)), w, horizontal)];
                sa += p >>> 24;
                sr += p >> 16 & 0xFF;
                sg += p >> 8 & 0xFF;
                sb += p & 0xFF;
            }
            int n = 2 * r + 1;
            for (int i = 0; i < length; i++) {
                out[index(line, i, w, horizontal)] = (int) (sa / n) << 24 | (int) (sr / n) << 16 | (int) (sg / n) << 8 | (int) (sb / n);
                int add = in[index(line, Math.min(length - 1, i + r + 1), w, horizontal)];
                int drop = in[index(line, Math.max(0, i - r), w, horizontal)];
                sa += (add >>> 24) - (drop >>> 24);
                sr += (add >> 16 & 0xFF) - (drop >> 16 & 0xFF);
                sg += (add >> 8 & 0xFF) - (drop >> 8 & 0xFF);
                sb += (add & 0xFF) - (drop & 0xFF);
            }
        }
    }

    private static int index(int line, int i, int w, boolean horizontal) {
        return horizontal ? line * w + i : i * w + line;
    }

    // ---------------------------------------------------------------- Markieren

    public enum Shape { ARROW, LINE, RECT, ELLIPSE, HIGHLIGHT, PEN, TEXT, STEP }

    /**
     * Eine Markierung in Bildpunkten. Bei Linien, Pfeilen und Rahmen zaehlen erster und letzter Punkt, beim Stift
     * alle. Text und Schritt-Nummer stehen am ersten Punkt.
     *
     * @param argb  Farbe samt Deckkraft
     * @param width Strichstaerke; bei Text und Nummer die Schriftgroesse
     */
    public record Mark(Shape shape, List<double[]> points, int argb, double width, String text) {
        public Mark {
            points = List.copyOf(points);
        }
    }

    public static BufferedImage draw(BufferedImage src, Mark m) {
        BufferedImage out = copy(src);
        Graphics2D g = out.createGraphics();
        quality(g);
        Color color = new Color(m.argb(), true);
        g.setColor(color);
        float w = (float) Math.max(1, m.width());
        g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        double[] a = m.points().get(0);
        double[] b = m.points().get(m.points().size() - 1);
        switch (m.shape()) {
            case LINE -> g.draw(new Line2D.Double(a[0], a[1], b[0], b[1]));
            case ARROW -> arrow(g, a, b, w);
            case RECT -> g.draw(rect(a, b));
            case ELLIPSE -> {
                Rectangle2D r = rect(a, b);
                g.draw(new Ellipse2D.Double(r.getX(), r.getY(), r.getWidth(), r.getHeight()));
            }
            case HIGHLIGHT -> {
                // Wie ein Textmarker: durchscheinend und auf den Inhalt gelegt
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.35f));
                g.setColor(new Color(m.argb() & 0xFFFFFF));
                g.fill(rect(a, b));
            }
            case PEN -> {
                Path2D path = new Path2D.Double();
                path.moveTo(a[0], a[1]);
                for (double[] p : m.points()) path.lineTo(p[0], p[1]);
                g.draw(path);
            }
            case TEXT -> text(g, m.text() == null ? "" : m.text(), a, (int) Math.max(8, m.width()), color);
            case STEP -> step(g, m.text() == null ? "1" : m.text(), a, Math.max(10, m.width()), color);
        }
        g.dispose();
        return out;
    }

    /** Der Platz einer Markierung ohne Strichstaerke: links, oben, rechts, unten. */
    static double[] bounds(Mark m) {
        double[] p = m.points().get(0);
        if (m.shape() == Shape.STEP) {
            double r = Math.max(10, m.width()) * 0.8;
            return new double[]{p[0] - r, p[1] - r, p[0] + r, p[1] + r};
        }
        if (m.shape() == Shape.TEXT) {
            Font font = textFont(Math.max(8, (int) m.width()));
            FontRenderContext context = new FontRenderContext(null, true, false);
            String[] lines = m.text() == null ? new String[]{""} : m.text().split("\n", -1);
            double width = 0;
            for (String line : lines) width = Math.max(width, font.getStringBounds(line, context).getWidth());
            return new double[]{p[0], p[1], p[0] + width, p[1] + lines.length * font.getLineMetrics("Ag", context).getHeight()};
        }
        double[] out = {p[0], p[1], p[0], p[1]};
        for (double[] q : m.points()) {
            out[0] = Math.min(out[0], q[0]);
            out[1] = Math.min(out[1], q[1]);
            out[2] = Math.max(out[2], q[0]);
            out[3] = Math.max(out[3], q[1]);
        }
        return out;
    }

    private static Font textFont(int size) {
        return new Font(Font.SANS_SERIF, Font.BOLD, size);
    }

    private static Rectangle2D rect(double[] a, double[] b) {
        return new Rectangle2D.Double(Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.abs(b[0] - a[0]), Math.abs(b[1] - a[1]));
    }

    private static void arrow(Graphics2D g, double[] a, double[] b, float w) {
        double angle = Math.atan2(b[1] - a[1], b[0] - a[0]);
        double head = Math.max(10, w * 4);
        // Die Linie endet vor der Spitze, sonst ragt sie bei dicken Strichen heraus
        double ex = b[0] - Math.cos(angle) * head * 0.6;
        double ey = b[1] - Math.sin(angle) * head * 0.6;
        g.draw(new Line2D.Double(a[0], a[1], ex, ey));
        Path2D tip = new Path2D.Double();
        tip.moveTo(b[0], b[1]);
        tip.lineTo(b[0] - head * Math.cos(angle - Math.PI / 7), b[1] - head * Math.sin(angle - Math.PI / 7));
        tip.lineTo(b[0] - head * Math.cos(angle + Math.PI / 7), b[1] - head * Math.sin(angle + Math.PI / 7));
        tip.closePath();
        g.fill(tip);
    }

    private static void text(Graphics2D g, String text, double[] at, int size, Color color) {
        g.setFont(textFont(size));
        FontMetrics fm = g.getFontMetrics();
        int y = (int) at[1] + fm.getAscent();
        for (String line : text.split("\n", -1)) {
            // Dunkler oder heller Rand, damit der Text auf jedem Hintergrund lesbar ist
            g.setColor(luminance(color) > 0.6 ? new Color(0, 0, 0, 160) : new Color(255, 255, 255, 200));
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) g.drawString(line, (int) at[0] + dx, y + dy);
            g.setColor(color);
            g.drawString(line, (int) at[0], y);
            y += fm.getHeight();
        }
    }

    private static void step(Graphics2D g, String label, double[] at, double size, Color color) {
        double d = size * 1.6;
        g.setColor(color);
        g.fill(new Ellipse2D.Double(at[0] - d / 2, at[1] - d / 2, d, d));
        g.setColor(luminance(color) > 0.6 ? Color.BLACK : Color.WHITE);
        g.setFont(textFont((int) Math.round(size)));
        FontMetrics fm = g.getFontMetrics();
        g.drawString(label, (float) (at[0] - fm.stringWidth(label) / 2.0), (float) (at[1] + (fm.getAscent() - fm.getDescent()) / 2.0));
    }

    static double luminance(Color c) {
        return (0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue()) / 255;
    }

    private static void quality(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : Math.min(255, v);
    }

    /** Farbe an einer Stelle als "#RRGGBB". */
    public static String hex(BufferedImage img, int x, int y) {
        int p = img.getRGB(Math.max(0, Math.min(img.getWidth() - 1, x)), Math.max(0, Math.min(img.getHeight() - 1, y)));
        return String.format("#%06X", p & 0xFFFFFF);
    }
}
