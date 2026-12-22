package dev.gimbal.media;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.UnaryOperator;

/** Wie stark etwas an jeder Stelle eines Bildes wirkt, als Graustufen. Stellen zaehlen als Anteil von Breite und Hoehe. */
final class Mask {
    private final int width;
    private final int height;
    private final byte[] levels;
    /** Woraus sie gerade gerichtet wurde; am Regler zaehlt immer der Stand davor. null = nie */
    private final Mask upright;
    /** Die rote Vorschau, einmal berechnet; [0] normal, [1] umgekehrt. */
    private final javafx.scene.image.Image[] tints = new javafx.scene.image.Image[2];

    private Mask(int width, int height, byte[] levels, Mask upright) {
        this.width = width;
        this.height = height;
        this.levels = levels;
        this.upright = upright;
    }

    static Mask of(BufferedImage image) {
        return of(image, null);
    }

    private static Mask of(BufferedImage image, Mask upright) {
        int w = image.getWidth();
        int h = image.getHeight();
        int[] px = image.getRGB(0, 0, w, h, null, 0, w);
        byte[] out = new byte[px.length];
        for (int i = 0; i < out.length; i++) out[i] = (byte) px[i];
        return new Mask(w, h, out, upright);
    }

    /** 0 bis 1, zwischen den Punkten gemittelt. */
    double at(double u, double v) {
        double x = Math.max(0, Math.min(width - 1.0, u * width - 0.5));
        double y = Math.max(0, Math.min(height - 1.0, v * height - 0.5));
        int x0 = (int) x;
        int y0 = (int) y;
        int x1 = Math.min(width - 1, x0 + 1);
        int y1 = Math.min(height - 1, y0 + 1);
        double fx = x - x0;
        double fy = y - y0;
        return ((level(x0, y0) * (1 - fx) + level(x1, y0) * fx) * (1 - fy) + (level(x0, y1) * (1 - fx) + level(x1, y1) * fx) * fy) / 255;
    }

    private int level(int x, int y) {
        return levels[y * width + x] & 0xFF;
    }

    private BufferedImage image() {
        int[] px = new int[levels.length];
        for (int i = 0; i < px.length; i++) px[i] = 0xFF000000 | (levels[i] & 0xFF) * 0x010101;
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, width, height, px, 0, width);
        return out;
    }

    /** Rot, wo sie wirkt, mit Umriss; siehe {@link Selection#tint}. */
    javafx.scene.image.Image tint(boolean inverted) {
        int i = inverted ? 1 : 0;
        if (tints[i] == null) tints[i] = Selection.tint(levels, width, height, inverted);
        return tints[i];
    }

    /** Gedreht oder gespiegelt wie das Bild. */
    Mask turned(UnaryOperator<BufferedImage> how) {
        return of(how.apply(image()));
    }

    /** Um wenige Grad gedreht wie das Bild. */
    Mask straightened(double degrees) {
        return of(ImageOps.straighten(image(), degrees), this);
    }

    /** Die Maske vor dem letzten Geraderichten. */
    Mask upright() {
        return upright == null ? this : upright;
    }

    /** Nur dieser Teil, Angaben als Anteil. Was ueber den Rand hinausgeht, ist schwarz. */
    Mask part(double x, double y, double w, double h) {
        int left = (int) Math.round(x * width);
        int top = (int) Math.round(y * height);
        int nw = Math.max(1, (int) Math.round(w * width));
        int nh = Math.max(1, (int) Math.round(h * height));
        byte[] out = new byte[nw * nh];
        int from = Math.max(0, left);
        int length = Math.min(width, left + nw) - from;
        for (int row = Math.max(0, -top); row < nh && top + row < height && length > 0; row++) {
            System.arraycopy(levels, (top + row) * width + from, out, row * nw + from - left, length);
        }
        return new Mask(nw, nh, out, null);
    }

    // ---------------------------------------------------------------- Zum Entfernen

    /** Was mit dem Pinsel uebermalt wurde: weiss auf Schwarz, mit weichem Rand. */
    static BufferedImage painted(int width, int height, List<double[]> path, double brush) {
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.BLACK);
        g.fillRect(0, 0, width, height);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke((float) brush, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        Path2D line = new Path2D.Double();
        line.moveTo(path.get(0)[0], path.get(0)[1]);
        for (double[] p : path) line.lineTo(p[0], p[1]);
        g.draw(line);
        g.dispose();
        return out;
    }

    /** Etwas groesser und weich: Bleibt vom Rand einer Person etwas stehen, malt die KI wieder eine Person hinein. */
    static BufferedImage grown(BufferedImage mask, int radius) {
        BufferedImage soft = ImageOps.blurAll(mask, Math.max(1, radius));
        int w = soft.getWidth();
        int[] px = soft.getRGB(0, 0, w, soft.getHeight(), null, 0, w);
        for (int i = 0; i < px.length; i++) px[i] = 0xFF000000 | Math.min(255, (px[i] & 0xFF) * 6) * 0x010101;
        BufferedImage out = new BufferedImage(w, soft.getHeight(), BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, soft.getHeight(), px, 0, w);
        return out;
    }

    /** Das Bild, durchsichtig, wo die Maske schwarz ist. */
    static BufferedImage cutOut(BufferedImage image, BufferedImage mask) {
        int w = image.getWidth();
        int h = image.getHeight();
        int[] px = image.getRGB(0, 0, w, h, null, 0, w);
        int[] m = mask.getRGB(0, 0, w, h, null, 0, w);
        for (int i = 0; i < px.length; i++) px[i] = px[i] & 0xFFFFFF | (px[i] >>> 24) * (m[i] & 0xFF) / 255 << 24;
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, h, px, 0, w);
        return out;
    }

    // ---------------------------------------------------------------- Verpixelte Bilder

    private static final int LARGEST_BLOCK = 24;

    /**
     * Kantenlaenge der Kloetzchen eines verpixelten Bildes. An ihren Raendern springen die Farben, dazwischen kaum; ist
     * das regelmaessig so, sind es Kloetzchen. 1 = keine gefunden.
     */
    static int blockSize(BufferedImage image) {
        double[] across = jumps(image, true);
        double[] down = jumps(image, false);
        int best = 1;
        for (int size = 2; size <= LARGEST_BLOCK; size++) if (regular(across, size) && regular(down, size)) best = size;
        return best;
    }

    /** Wie stark sich benachbarte Spalten (oder Zeilen) im Mittel unterscheiden. */
    private static double[] jumps(BufferedImage image, boolean columns) {
        int w = image.getWidth();
        int h = image.getHeight();
        int[] px = image.getRGB(0, 0, w, h, null, 0, w);
        double[] out = new double[columns ? w : h];
        for (int y = columns ? 0 : 1; y < h; y++) {
            for (int x = columns ? 1 : 0; x < w; x++) {
                int a = px[y * w + x];
                int b = px[columns ? y * w + x - 1 : (y - 1) * w + x];
                out[columns ? x : y] += Math.abs((a >> 8 & 0xFF) - (b >> 8 & 0xFF));
            }
        }
        return out;
    }

    private static boolean regular(double[] jumps, int size) {
        if (jumps.length < 4 * size) return false;
        double[] phases = new double[size];
        for (int i = 1; i < jumps.length; i++) phases[i % size] += jumps[i];
        java.util.Arrays.sort(phases);
        // Auch die zweitstaerkste Stelle muss ruhig sein, sonst ist es ein Vielfaches der wahren Groesse
        return phases[size - 1] > 4 * phases[size - 2] + 1;
    }
}
