package dev.gimbal.media;

import java.awt.image.BufferedImage;
import java.util.List;
import java.util.stream.IntStream;

import static dev.gimbal.media.Grade.Param.*;

/**
 * Ein Bereich, in dem andere Einstellungen gelten, mit weichem Uebergang. Stellen zaehlen als Anteil von Breite und
 * Hoehe des fertigen Bildes, deshalb passt derselbe Bereich auf Bild, Vorschau und Export.
 *
 * @param x        LINEAR: hier wirkt er noch ganz. RADIAL: die Mitte
 * @param x2       LINEAR: ab hier nicht mehr. RADIAL: x2 - x und y2 - y sind die Halbmesser
 * @param inverted wirkt genau dort nicht, wo er sonst wirkte
 * @param mask     nur bei MASK, sonst null
 */
record Area(Kind kind, double x, double y, double x2, double y2, boolean inverted, Grade grade, Mask mask) {
    enum Kind { LINEAR, RADIAL, MASK }

    Area(Kind kind, double x, double y, double x2, double y2, boolean inverted, Grade grade) {
        this(kind, x, y, x2, y2, inverted, grade, null);
    }

    /** Genau dort, wo die Maske hell ist. */
    static Area of(Mask mask, boolean inverted, Grade grade) {
        return new Area(Kind.MASK, 0, 0, 1, 1, inverted, grade, mask);
    }

    /** Eine fertige Idee zum Anklicken. */
    record Idea(String name, String icon, String help, Area area) {}

    /** Was sich in einem Bereich regeln laesst. */
    static final List<Grade.Param> PARAMS = List.of(EXPOSURE, CONTRAST, HIGHLIGHTS, SHADOWS, TEMPERATURE, TINT, SATURATION, CLARITY, BLUR);

    static final List<Idea> IDEAS = List.of(
            new Idea("Gradient", "fth-sunset", "Darkens a bright sky from the top down",
                    new Area(Kind.LINEAR, 0.5, 0.1, 0.5, 0.6, false, Grade.NONE.with(EXPOSURE, -0.3).with(SATURATION, 0.15))),
            new Idea("Spotlight", "fth-sun", "Brightens one place, like a lamp",
                    new Area(Kind.RADIAL, 0.5, 0.5, 0.8, 0.85, false, Grade.NONE.with(EXPOSURE, 0.3).with(TEMPERATURE, 0.1))),
            new Idea("Soft background", "fth-aperture", "Blurs everything around the subject",
                    new Area(Kind.RADIAL, 0.5, 0.5, 0.85, 0.95, true, Grade.NONE.with(BLUR, 0.45))),
            new Idea("Miniature", "fth-layers", "Blurs top and bottom, so that a city looks like a toy",
                    new Area(Kind.RADIAL, 0.5, 0.58, 4, 0.98, true, Grade.NONE.with(BLUR, 0.5).with(SATURATION, 0.25))));

    /** Der innere Teil eines Kreises wirkt voll, der Rest ist Uebergang. */
    private static final double CORE = 0.35;
    /** Staerkste Unschaerfe, als Anteil der laengeren Seite. */
    private static final double BLUR_SIZE = 1 / 60.0;

    Area with(Grade next) {
        return new Area(kind, x, y, x2, y2, inverted, next, mask);
    }

    Area invert() {
        return new Area(kind, x, y, x2, y2, !inverted, grade, mask);
    }

    /** Verschiebt den ganzen Bereich. */
    Area moved(double dx, double dy) {
        return new Area(kind, x + dx, y + dy, x2 + dx, y2 + dy, inverted, grade);
    }

    /** Derselbe Bereich, nachdem das Bild zugeschnitten ist. @param w Breite, h Hoehe davor */
    Area cropped(ImageOps.Box box, double w, double h) {
        double sx = w / box.width();
        double sy = h / box.height();
        double left = box.x() / w;
        double top = box.y() / h;
        if (kind == Kind.MASK) return new Area(kind, x, y, x2, y2, inverted, grade, mask.part(left, top, 1 / sx, 1 / sy));
        return new Area(kind, (x - left) * sx, (y - top) * sy, (x2 - left) * sx, (y2 - top) * sy, inverted, grade);
    }

    /** Setzt das zweite Ende: das des Verlaufs oder den Rand des Kreises. */
    Area stretched(double nx, double ny) {
        if (kind == Kind.LINEAR) return new Area(kind, x, y, nx, ny, inverted, grade);
        return new Area(kind, x, y, x + Math.max(0.02, Math.abs(nx - x)), y + Math.max(0.02, Math.abs(ny - y)), inverted, grade);
    }

    /** Wie stark der Bereich an dieser Stelle wirkt, 0 bis 1. @param w Breite, h Hoehe des Bildes in Bildpunkten */
    double at(double px, double py, double w, double h) {
        double v;
        if (kind == Kind.MASK) {
            v = mask.at(px / w, py / h);
        } else if (kind == Kind.LINEAR) {
            double dx = (x2 - x) * w;
            double dy = (y2 - y) * h;
            double along = ((px - x * w) * dx + (py - y * h) * dy) / Math.max(1e-6, dx * dx + dy * dy);
            v = 1 - Grade.smooth(along);
        } else {
            double d = Math.hypot((px - x * w) / (Math.abs(x2 - x) * w), (py - y * h) / (Math.abs(y2 - y) * h));
            v = 1 - Grade.smooth((d - CORE) / (1 - CORE));
        }
        return inverted ? 1 - v : v;
    }

    double blurSigma(int w, int h) {
        return grade.get(BLUR) * Math.max(w, h) * BLUR_SIZE;
    }

    /** Die Staerke als Graubild: Weiss wirkt ganz. */
    BufferedImage mask(int w, int h) {
        int[] px = new int[w * h];
        IntStream.range(0, h).parallel().forEach(row -> {
            for (int i = 0; i < w; i++) px[row * w + i] = 0xFF000000 | (int) Math.round(at(i + 0.5, row + 0.5, w, h) * 255) * 0x010101;
        });
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, h, px, 0, w);
        return out;
    }
}
