package dev.gimbal.media;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/**
 * Ein eingeblendeter Text im Video. Er haengt an einer Stelle der Quelle: Schneidet man davor etwas heraus, wandert er
 * mit.
 *
 * @param from erste Millisekunde in der Quelle
 * @param to   erste danach
 * @param x    0 = am linken Rand, 1 = am rechten; y ebenso von oben nach unten
 * @param size Schriftgroesse als Anteil der Bildhoehe
 */
record Title(String text, long from, long to, double x, double y, double size, int rgb, Design design, Motion motion) {
    /** Wie der Text aussieht. */
    enum Design {
        PLAIN("Classic"), OUTLINE("Outline"), NEON("Neon"), BOX("Box"), CAPTION("Caption"), LOWER_THIRD("Name tag");

        final String title;

        Design(String title) {
            this.title = title;
        }

        private boolean boxed() {
            return this == BOX || this == CAPTION || this == LOWER_THIRD;
        }
    }

    /** Wie er kommt und geht. */
    enum Motion {
        NONE("Appear"), FADE("Fade"), RISE("Rise"), SLIDE("Slide in");

        private final String title;

        Motion(String title) {
            this.title = title;
        }

        /** So weit entfernt beginnt er, als Anteil der Breite. */
        double left() {
            return this == SLIDE ? -0.12 : 0;
        }

        /** So weit darunter beginnt er, als Anteil der Hoehe. */
        double below() {
            return this == RISE ? 0.07 : 0;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    /** Wo der Text gerade steht. @param left Versatz als Anteil der Breite, down der Hoehe */
    record Pose(double opacity, double left, double down) {}

    static final double DEFAULT_SIZE = 0.08;
    /** Abstand zum Rand, als Anteil der kuerzeren Seite. */
    private static final double MARGIN = 0.05;
    /** So lange kommt und geht ein Text, in Sekunden. */
    private static final double MOVING = 0.45;

    static Title of(String text, long from, long to) {
        return new Title(text, from, to, 0.5, 1, DEFAULT_SIZE, 0xFFFFFF, Design.PLAIN, Motion.FADE);
    }

    Title write(String next) {
        return new Title(next, from, to, x, y, size, rgb, design, motion);
    }

    Title between(long start, long end) {
        return new Title(text, start, end, x, y, size, rgb, design, motion);
    }

    Title at(double nx, double ny) {
        return new Title(text, from, to, Grade.clamp(nx), Grade.clamp(ny), size, rgb, design, motion);
    }

    Title sized(double next) {
        return new Title(text, from, to, x, y, next, rgb, design, motion);
    }

    Title colored(int next) {
        return new Title(text, from, to, x, y, size, next, design, motion);
    }

    Title with(Design next) {
        return new Title(text, from, to, x, y, size, rgb, next, motion);
    }

    Title with(Motion next) {
        return new Title(text, from, to, x, y, size, rgb, design, next);
    }

    /** Mit der Maus verschoben, um einen Anteil des Bildes; in der Mitte rastet er ein. */
    Title dragged(double dx, double dy, int width, int height) {
        Rectangle2D box = bounds(width, height);
        double margin = Math.min(width, height) * MARGIN;
        return at(snapped(x + dx * width / Math.max(1, width - 2 * margin - box.getWidth())), snapped(y + dy * height / Math.max(1, height - 2 * margin - box.getHeight())));
    }

    private static double snapped(double v) {
        return Math.abs(v - 0.5) < 0.03 ? 0.5 : v;
    }

    boolean shows(long source) {
        return source >= from && source < to;
    }

    /** So lange dauert das Kommen und Gehen bei einem Text dieser Laenge. */
    static double moving(double seconds) {
        return Math.min(MOVING, seconds / 3);
    }

    /** @param at Sekunden, seit der Text zu sehen ist. @param seconds so lange steht er insgesamt */
    Pose pose(double at, double seconds) {
        if (motion == Motion.NONE) return new Pose(1, 0, 0);
        double d = moving(seconds);
        double in = Grade.clamp(at / d);
        double out = Grade.clamp((seconds - at) / d);
        double away = Math.pow(1 - in, 3); // schnell los, weich ankommen
        return new Pose(Math.min(in, out), motion.left() * away, motion.below() * away);
    }

    // ---------------------------------------------------------------- Zeichnen

    /** Wie viel Platz der Text im Bild braucht, samt Feld dahinter. */
    private record Block(Font font, FontMetrics metrics, String[] lines, double widest, double pad, Rectangle2D.Double box) {}

    private Block block(Graphics2D g, int width, int height) {
        String[] lines = text.split("\n", -1);
        double margin = Math.min(width, height) * MARGIN;
        Font font = new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont((float) Math.max(6, height * size));
        double widest = widest(g.getFontMetrics(font), lines);
        double room = width - 4 * margin;
        if (widest > room) { // zu breiter Text wird kleiner
            font = font.deriveFont((float) (font.getSize2D() * room / widest));
            widest = widest(g.getFontMetrics(font), lines);
        }
        FontMetrics fm = g.getFontMetrics(font);
        double pad = design.boxed() ? fm.getHeight() * 0.3 : 0;
        double w = widest + 2 * pad;
        double h = fm.getHeight() * lines.length + (design == Design.CAPTION ? pad : 2 * pad);
        return new Block(font, fm, lines, widest, pad, new Rectangle2D.Double(margin + (width - 2 * margin - w) * x, margin + (height - 2 * margin - h) * y, w, h));
    }

    /** Der Platz des Textes in Bildpunkten, zum Anfassen mit der Maus. */
    Rectangle2D bounds(int width, int height) {
        Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
        prepare(g);
        Rectangle2D box = block(g, width, height).box();
        g.dispose();
        return box;
    }

    private static void prepare(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    /** Der Text auf einem durchsichtigen Bild; Vorschau und Export legen dasselbe ueber das Video. */
    BufferedImage layer(int width, int height) {
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        prepare(g);
        Block b = block(g, width, height);
        background(g, b);
        Path2D letters = new Path2D.Double();
        double align = design == Design.LOWER_THIRD ? 0 : x;
        for (int i = 0; i < b.lines().length; i++) {
            if (b.lines()[i].isBlank()) continue;
            double left = b.box().x + b.pad() + (b.widest() - b.metrics().stringWidth(b.lines()[i])) * align;
            double base = b.box().y + (design == Design.CAPTION ? b.pad() / 2 : b.pad()) + b.metrics().getAscent() + i * b.metrics().getHeight();
            letters.append(new TextLayout(b.lines()[i], b.font(), g.getFontRenderContext()).getOutline(AffineTransform.getTranslateInstance(left, base)), false);
        }
        draw(g, letters, b.font().getSize2D());
        g.dispose();
        return out;
    }

    private static double widest(FontMetrics fm, String[] lines) {
        double max = 1;
        for (String line : lines) max = Math.max(max, fm.stringWidth(line));
        return max;
    }

    private void background(Graphics2D g, Block b) {
        Rectangle2D.Double r = b.box();
        double round = b.pad();
        switch (design) {
            case BOX -> {
                g.setColor(new Color(0, 0, 0, 160));
                g.fill(new RoundRectangle2D.Double(r.x, r.y, r.width, r.height, round, round));
            }
            case CAPTION -> {
                g.setColor(new Color(rgb));
                g.fill(new RoundRectangle2D.Double(r.x, r.y, r.width, r.height, round, round));
            }
            case LOWER_THIRD -> {
                g.setColor(new Color(12, 14, 20, 200));
                g.fill(r);
                g.setColor(new Color(rgb));
                g.fill(new Rectangle2D.Double(r.x, r.y, Math.max(2, b.pad() * 0.35), r.height));
            }
            default -> { }
        }
    }

    private void draw(Graphics2D g, Shape letters, double fontSize) {
        Color color = new Color(rgb);
        switch (design) {
            case PLAIN -> {
                // Ein weicher Schatten macht den Text auf jedem Bild lesbar
                g.setColor(new Color(0, 0, 0, 26));
                for (int i = 1; i <= 7; i++) {
                    Shape moved = AffineTransform.getTranslateInstance(0, fontSize * 0.03).createTransformedShape(letters);
                    g.setStroke(new BasicStroke((float) (fontSize * 0.022 * i), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(moved);
                }
                g.setColor(color);
            }
            case OUTLINE -> {
                g.setColor(ImageOps.luminance(color) > 0.4 ? Color.BLACK : Color.WHITE);
                g.setStroke(new BasicStroke((float) (fontSize * 0.14), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(letters);
                g.setColor(color);
            }
            case NEON -> {
                for (int i = 9; i > 0; i--) {
                    g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 24));
                    g.setStroke(new BasicStroke((float) (fontSize * 0.045 * i), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(letters);
                }
                // Die Roehre selbst leuchtet fast weiss
                g.setColor(new Color((color.getRed() + 3 * 255) / 4, (color.getGreen() + 3 * 255) / 4, (color.getBlue() + 3 * 255) / 4));
            }
            case CAPTION -> g.setColor(ImageOps.luminance(color) > 0.55 ? new Color(16, 16, 20) : Color.WHITE);
            case LOWER_THIRD -> g.setColor(Color.WHITE);
            default -> g.setColor(color);
        }
        g.fill(letters);
    }
}
