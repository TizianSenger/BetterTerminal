package dev.gimbal.media;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/**
 * Ein eingeblendeter Text im Video. Er haengt an einer Stelle der Quelle: Schneidet man davor etwas heraus, wandert er
 * mit.
 *
 * @param from erste Millisekunde in der Quelle
 * @param to   erste danach
 * @param size Schriftgroesse als Anteil der Bildhoehe
 * @param box  dunkles Feld hinter dem Text
 */
record Title(String text, long from, long to, Place place, double size, int rgb, boolean box) {
    enum Place {
        TOP("Top", 0.5, 0), MIDDLE("Middle", 0.5, 0.5), BOTTOM("Bottom", 0.5, 1), BOTTOM_LEFT("Bottom left", 0, 1), BOTTOM_RIGHT("Bottom right", 1, 1),
        TOP_LEFT("Top left", 0, 0), TOP_RIGHT("Top right", 1, 0);

        private final String title;
        private final double x;
        private final double y;

        Place(String title, double x, double y) {
            this.title = title;
            this.x = x;
            this.y = y;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    static final double DEFAULT_SIZE = 0.08;
    /** Abstand zum Rand, als Anteil der kuerzeren Seite. */
    private static final double MARGIN = 0.05;

    boolean shows(long source) {
        return source >= from && source < to;
    }

    /** Der Text auf einem durchsichtigen Bild; Vorschau und Export legen dasselbe ueber das Video. Zu breiter Text wird kleiner. */
    BufferedImage layer(int width, int height) {
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        String[] lines = text.split("\n", -1);
        double margin = Math.min(width, height) * MARGIN;
        Font font = new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont((float) Math.max(6, height * size));
        double widest = widest(g.getFontMetrics(font), lines);
        double room = width - 4 * margin;
        if (widest > room) {
            font = font.deriveFont((float) (font.getSize2D() * room / widest));
            widest = widest(g.getFontMetrics(font), lines);
        }
        FontMetrics fm = g.getFontMetrics(font);
        double pad = box ? fm.getHeight() * 0.3 : 0;
        double w = widest + 2 * pad;
        double h = fm.getHeight() * lines.length + 2 * pad;
        double left = margin + (width - 2 * margin - w) * place.x;
        double top = margin + (height - 2 * margin - h) * place.y;
        if (box) {
            g.setColor(new Color(0, 0, 0, 150));
            g.fill(new RoundRectangle2D.Double(left, top, w, h, pad, pad));
        }
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].isBlank()) continue;
            double x = left + pad + (widest - fm.stringWidth(lines[i])) * place.x;
            draw(g, new TextLayout(lines[i], font, g.getFontRenderContext()), x, top + pad + fm.getAscent() + i * fm.getHeight(), font.getSize2D());
        }
        g.dispose();
        return out;
    }

    private static double widest(FontMetrics fm, String[] lines) {
        double max = 1;
        for (String line : lines) max = Math.max(max, fm.stringWidth(line));
        return max;
    }

    /** Ohne Feld dahinter macht ein weicher Schatten den Text auf jedem Bild lesbar. */
    private void draw(Graphics2D g, TextLayout line, double x, double y, double fontSize) {
        if (!box) {
            g.setColor(new Color(0, 0, 0, 40));
            for (int i = 1; i <= 4; i++) {
                double d = fontSize * 0.02 * i;
                g.fill(line.getOutline(AffineTransform.getTranslateInstance(x + d / 2, y + d)));
                g.fill(line.getOutline(AffineTransform.getTranslateInstance(x - d / 2, y + d / 2)));
            }
        }
        g.setColor(new Color(rgb));
        g.fill(line.getOutline(AffineTransform.getTranslateInstance(x, y)));
    }
}
