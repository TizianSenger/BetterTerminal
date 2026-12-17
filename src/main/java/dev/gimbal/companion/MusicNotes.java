package dev.gimbal.companion;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;

/** Kleine Noten, die neben dem Kopf aufsteigen, solange Musik laeuft. */
final class MusicNotes {
    private static final double LIFE = 2.6;
    private static final Color[] COLORS = {new Color(0x7dffd2), new Color(0xfff1dc), new Color(0xffc24d)};
    private static final Shape NOTE = note();

    private MusicNotes() {}

    private static Shape note() {
        Area a = new Area(AffineTransform.getRotateInstance(-0.35, 0, 0).createTransformedShape(new Ellipse2D.Double(-5, -3.6, 10, 7.2)));
        Path2D stem = new Path2D.Double();
        stem.moveTo(3.2, -1);
        stem.lineTo(3.2, -20);
        stem.quadTo(5, -14.5, 10.5, -13);
        stem.quadTo(7.5, -11.5, 5.2, -12.5);
        stem.lineTo(5.2, -1);
        stem.closePath();
        a.add(new Area(stem));
        return a;
    }

    /** @param seconds laufende Zeit; drei Noten folgen einander in gleichem Abstand */
    static void draw(BufferedImage image, double seconds) {
        int size = image.getWidth();
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        for (int i = 0; i < COLORS.length; i++) {
            double age = (seconds + i * LIFE / COLORS.length) % LIFE / LIFE;
            double side = i % 2 == 0 ? 1 : -1;
            double alpha = Math.min(1, Math.min(age / 0.15, (1 - age) / 0.35));
            AffineTransform at = AffineTransform.getTranslateInstance(
                    size * (0.5 + side * (0.2 + 0.17 * age) + 0.02 * Math.sin(age * 9)), size * (0.33 - 0.24 * age));
            at.rotate(0.25 * Math.sin(age * 8 + i));
            double scale = size / 200.0 * (0.8 + 0.35 * age);
            at.scale(scale, scale);
            Shape s = at.createTransformedShape(NOTE);
            g.setColor(new Color(0x10, 0x18, 0x22, (int) (130 * alpha))); // Rand, damit sie auch auf hellem Grund zu sehen sind
            g.setStroke(new BasicStroke((float) (2.4 * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(s);
            Color c = COLORS[i];
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) (255 * alpha)));
            g.fill(s);
        }
        g.dispose();
    }
}
