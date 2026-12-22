package dev.gimbal.media;

import dev.gimbal.ai.Vision;
import dev.gimbal.ai.Vision.Face;
import dev.gimbal.ai.Vision.Job;
import dev.gimbal.media.Area.Kind;
import dev.gimbal.media.Grade.Param;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

/** Was die Bildbearbeitung mit der KI anfaengt. Alles hier blockiert, manches eine Minute lang. */
final class Retouch {
    /** So viel groesser zeichnet das Modell. */
    private static final int FACTOR = 4;
    /** Mehr kann das Modell nicht auf einmal, weil das Ergebnis sechzehnmal so viele Bildpunkte hat. */
    static final long MOST_PIXELS = Enlarger.MAX_PIXELS / (FACTOR * FACTOR);

    /** Eine Aufgabe fuer die KI. */
    @FunctionalInterface
    interface Work {
        BufferedImage run(BufferedImage image, Job job, DoubleConsumer progress) throws IOException;
    }

    private Retouch() {}

    static boolean canEnlarge(int width, int height) {
        return Vision.available() && (long) width * height <= MOST_PIXELS;
    }

    static Work enlarge(VideoPlan.Size size) {
        return (image, job, progress) -> ImageOps.resize(Vision.enlarge(image, job, progress), size.width(), size.height());
    }

    /** Verpixeltes: erst auf seine wahre Groesse schrumpfen, dann neu zeichnen. Direkt darauf haelt die KI die Kloetzchen fuer Absicht. */
    static Work repair(int block) {
        return (image, job, progress) -> {
            BufferedImage small = ImageOps.resize(image, Math.max(1, image.getWidth() / block), Math.max(1, image.getHeight() / block));
            return ImageOps.resize(Vision.enlarge(small, job, progress), image.getWidth(), image.getHeight());
        };
    }

    /** Der Rand waechst mit dem Bild. */
    private static int edge(BufferedImage image) {
        return Math.max(3, Math.max(image.getWidth(), image.getHeight()) / 250);
    }

    /**
     * Entfernt, was die Maske zeigt.
     *
     * @param found die KI hat es gefunden; dann bekommt der Rand mehr Platz, sonst malt sie die Person wieder hinein
     */
    static Work remove(BufferedImage mask, boolean found) {
        return (image, job, progress) -> {
            BufferedImage fitted = fit(mask, image);
            return Vision.remove(image, Mask.grown(fitted, found ? 2 * edge(image) : edge(image) / 2 + 1), job, progress);
        };
    }

    /** Macht durchsichtig, was die Maske nicht zeigt. */
    static Work cutOut(BufferedImage subject) {
        return (image, job, progress) -> Mask.cutOut(image, fit(subject, image));
    }

    /** Das Bild darunter kann inzwischen anders gross sein, etwa anders entwickelte Rohdaten. */
    private static BufferedImage fit(BufferedImage mask, BufferedImage image) {
        return mask.getWidth() == image.getWidth() && mask.getHeight() == image.getHeight() ? mask : ImageOps.resize(mask, image.getWidth(), image.getHeight());
    }

    /** Je Gesicht zwei kleine Bereiche: Augen etwas heller und klarer. */
    static List<Area> brightEyes(List<Face> faces, int width, int height) {
        List<Area> out = new ArrayList<>();
        Grade clear = Grade.NONE.with(Param.EXPOSURE, 0.14).with(Param.CLARITY, 0.5).with(Param.SATURATION, 0.15);
        for (Face f : faces) {
            double between = Math.max(1, Math.hypot(f.rightEyeX() - f.leftEyeX(), f.rightEyeY() - f.leftEyeY()));
            for (double[] eye : new double[][]{{f.leftEyeX(), f.leftEyeY()}, {f.rightEyeX(), f.rightEyeY()}}) {
                out.add(circle(eye[0], eye[1], between * 0.36, between * 0.24, width, height, clear));
            }
        }
        return out;
    }

    /** Glaettet die Haut im Gesicht, ohne sie wie Plastik aussehen zu lassen. */
    static List<Area> softSkin(List<Face> faces, int width, int height) {
        Grade soft = Grade.NONE.with(Param.CLARITY, -0.55).with(Param.EXPOSURE, 0.03);
        return faces.stream().map(f -> circle(f.x() + f.width() / 2, f.y() + f.height() / 2, f.width() * 0.62, f.height() * 0.62, width, height, soft)).toList();
    }

    private static Area circle(double x, double y, double rx, double ry, int width, int height, Grade grade) {
        return new Area(Kind.RADIAL, x / width, y / height, (x + rx) / width, (y + ry) / height, false, grade);
    }
}
