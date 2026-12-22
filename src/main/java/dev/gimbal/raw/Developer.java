package dev.gimbal.raw;

import dev.gimbal.raw.RawPhoto.Settings;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * Macht aus den Messwerten ein Bild: Licht der Aufnahme ausgleichen, in sRGB umrechnen und die Helligkeit wie bei der
 * Kamera verteilen. Gerechnet wird in Streifen, damit auch grosse Fotos in den Speicher passen.
 */
final class Developer {
    /** Von linearem sRGB nach XYZ. */
    private static final double[] SRGB = {0.4124564, 0.3575761, 0.1804375, 0.2126729, 0.7151522, 0.0721750, 0.0193339, 0.1191920, 0.9503041};
    private static final int BAND = 64;
    /** So fein ist die Kurve unterteilt. */
    private static final int STEPS = 4096;
    /** Ab hier gilt eine Farbe als fast gesaettigt. */
    private static final double NEARLY_FULL = 0.9;
    /** So gross ist das Bild, an dem die Helligkeit gemessen wird. */
    private static final int SAMPLE = 600;

    private final Shot shot;
    private final Sensor sensor;
    /** Von den Farben der Kamera nach sRGB; Weiss bleibt Weiss. */
    private final double[] colors;
    private final double[] balance;
    private final float[] curve;

    /** @param preview das fertige Bild der Kamera; null = keins dabei */
    Developer(Shot shot, BufferedImage preview) {
        this.shot = shot;
        sensor = shot.sensor();
        colors = colors(shot.matrix());
        balance = shot.balance() == null ? grayWorld() : shot.balance();
        long[] mine = histogram();
        curve = preview == null ? standard(mine) : matched(mine, histogram(preview));
    }

    private static double[] colors(double[] matrix) {
        double[] m = new double[9];
        for (int r = 0; r < 3; r++) {
            double sum = 0;
            for (int c = 0; c < 3; c++) {
                for (int k = 0; k < 3; k++) m[r * 3 + c] += matrix[r * 3 + k] * SRGB[k * 3 + c];
                sum += m[r * 3 + c];
            }
            for (int c = 0; c < 3; c++) m[r * 3 + c] /= sum;
        }
        return inverse(m);
    }

    private static double[] inverse(double[] m) {
        double a = m[4] * m[8] - m[5] * m[7];
        double b = m[5] * m[6] - m[3] * m[8];
        double c = m[3] * m[7] - m[4] * m[6];
        double det = m[0] * a + m[1] * b + m[2] * c;
        double[] out = {a, m[2] * m[7] - m[1] * m[8], m[1] * m[5] - m[2] * m[4], b, m[0] * m[8] - m[2] * m[6], m[2] * m[3] - m[0] * m[5],
            c, m[1] * m[6] - m[0] * m[7], m[0] * m[4] - m[1] * m[3]};
        for (int i = 0; i < 9; i++) out[i] /= det;
        return out;
    }

    /** Ohne Angabe der Kamera: Im Mittel ist die Welt grau. */
    private double[] grayWorld() {
        double[] mean = new double[3];
        average(sensor.crop()[0], sensor.crop()[1], sensor.crop()[2], sensor.crop()[3], 5, mean);
        return new double[]{mean[1] / Math.max(1e-6, mean[0]), 1, mean[1] / Math.max(1e-6, mean[2])};
    }

    /** Mittel je Farbe in einem Feld. @param stride so viele Punkte weiter liegt der naechste, ungerade */
    private void average(int left, int top, int w, int h, int stride, double[] out) {
        double[] n = new double[3];
        Arrays.fill(out, 0);
        for (int y = top; y < Math.min(sensor.height(), top + h); y += stride) {
            for (int x = left; x < Math.min(sensor.width(), left + w); x += stride) {
                for (int k = 0; k < sensor.samples(); k++) {
                    int c = sensor.samples() == 3 ? k : sensor.color(x, y);
                    out[c] += sensor.value(x, y, k);
                    n[c]++;
                }
            }
        }
        for (int c = 0; c < 3; c++) out[c] /= Math.max(1, n[c]);
    }

    // ---------------------------------------------------------------- Helligkeit

    private static double luma(double r, double g, double b) {
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    /** Dunkles ist feiner unterteilt als Helles, wie das Auge es sieht. */
    private static double place(double linear) {
        return Math.sqrt(Math.max(0, Math.min(1, linear))) * STEPS;
    }

    /** Wie oft jede Helligkeit im Bild vorkommt, grob gerastert und noch ohne Kurve. */
    private long[] histogram() {
        long[] out = new long[STEPS + 1];
        int[] crop = sensor.crop();
        int step = Math.max(2, Math.max(crop[2], crop[3]) / SAMPLE + 1 & ~1);
        double[] gain = gain(Settings.NONE);
        double[] cam = new double[3];
        for (int y = 0; y + step <= crop[3]; y += step) {
            for (int x = 0; x + step <= crop[2]; x += step) {
                average(crop[0] + x, crop[1] + y, step, step, 1, cam);
                for (int c = 0; c < 3; c++) cam[c] = Math.min(1, cam[c] * gain[c]);
                out[(int) Math.round(place(luma(srgb(cam, 0), srgb(cam, 1), srgb(cam, 2))))]++;
            }
        }
        return out;
    }

    private double srgb(double[] cam, int color) {
        return colors[color * 3] * cam[0] + colors[color * 3 + 1] * cam[1] + colors[color * 3 + 2] * cam[2];
    }

    private static long[] histogram(BufferedImage image) {
        long[] out = new long[256];
        int step = Math.max(1, Math.max(image.getWidth(), image.getHeight()) / SAMPLE);
        for (int y = 0; y < image.getHeight(); y += step) {
            for (int x = 0; x < image.getWidth(); x += step) {
                int p = image.getRGB(x, y);
                out[(int) Math.round(luma(p >> 16 & 0xFF, p >> 8 & 0xFF, p & 0xFF))]++;
            }
        }
        return out;
    }

    /**
     * Die Kurve der Kamera, abgeschaut von ihrem Vorschaubild: Beide sollen gleich viele dunkle und helle Stellen haben.
     * So sieht das entwickelte Foto aus wie auf dem Display der Kamera.
     */
    private static float[] matched(long[] mine, long[] theirs) {
        double scale = (double) Arrays.stream(theirs).sum() / Math.max(1, Arrays.stream(mine).sum());
        float[] out = new float[STEPS + 1];
        double below = 0;
        long under = 0;
        int level = 0;
        for (int i = 0; i <= STEPS; i++) {
            double share = (below + mine[i] / 2.0) * scale;
            below += mine[i];
            while (level < 255 && under + theirs[level] < share) under += theirs[level++];
            double part = theirs[level] == 0 ? 0 : Math.max(0, Math.min(1, (share - under) / theirs[level]));
            out[i] = (float) (Math.max(0, Math.min(255, level + part - 0.5)) / 255);
        }
        return smooth(out);
    }

    /** Ohne Vorbild: so hell, dass die Mitte grau ist; Helles laeuft weich gegen Weiss. */
    private static float[] standard(long[] histogram) {
        long half = Arrays.stream(histogram).sum() / 2;
        int middle = 0;
        for (long below = histogram[0]; middle < STEPS && below < half; below += histogram[middle]) middle++;
        double lift = Math.max(1, Math.min(6, 0.16 / Math.max(1e-4, Math.pow((double) middle / STEPS, 2))));
        float[] out = new float[STEPS + 1];
        for (int i = 0; i <= STEPS; i++) {
            double v = Math.pow((double) i / STEPS, 2) * lift;
            double toned = v * (1 + v / (lift * lift)) / (1 + v);
            out[i] = (float) (toned <= 0.0031308 ? 12.92 * toned : 1.055 * Math.pow(toned, 1 / 2.4) - 0.055);
        }
        return out;
    }

    /** Einzelne Zacken der Verteilung sollen keine Stufen im Bild machen; die Kurve steigt nur. */
    private static float[] smooth(float[] in) {
        float[] out = in;
        for (int pass = 0; pass < 3; pass++) {
            double[] sums = new double[out.length + 1];
            for (int i = 0; i < out.length; i++) sums[i + 1] = sums[i] + out[i];
            float[] next = new float[out.length];
            for (int i = 0; i < out.length; i++) {
                int r = Math.min(48, Math.min(i, out.length - 1 - i));
                next[i] = (float) ((sums[i + r + 1] - sums[i - r]) / (2 * r + 1));
            }
            out = next;
        }
        for (int i = 1; i < out.length; i++) out[i] = Math.max(out[i - 1], out[i]);
        return out;
    }

    // ---------------------------------------------------------------- Entwickeln

    /** So viel zaehlt jede Farbe der Kamera; die schwaechste zaehlt einfach, damit Gesaettigtes weiss wird. */
    private double[] gain(Settings w) {
        double[] out = {balance[0] * Math.pow(2, w.temperature() * 0.8 + w.tint() * 0.2), balance[1] * Math.pow(2, -w.tint() * 0.4),
            balance[2] * Math.pow(2, -w.temperature() * 0.8 + w.tint() * 0.2)};
        double least = Arrays.stream(out).min().orElseThrow();
        return Arrays.stream(out).map(v -> v / least).toArray();
    }

    BufferedImage develop(Settings settings) {
        int[] crop = sensor.crop();
        int w = crop[2];
        int h = crop[3];
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        double[] gain = gain(settings);
        double light = Math.pow(2, settings.exposure());
        IntStream.range(0, (h + BAND - 1) / BAND).parallel().forEach(b -> {
            int from = b * BAND;
            int rows = Math.min(BAND, h - from);
            float[] rgb = sensor.samples() == 3 ? given(crop[0], crop[1] + from, w, rows, gain)
                    : sensor.xTrans() ? XTrans.fill(sensor, crop[0], crop[1] + from, w, rows, gain)
                    : Mosaic.fill(sensor, crop[0], crop[1] + from, w, rows, gain);
            int[] px = new int[w * rows];
            for (int i = 0; i < px.length; i++) {
                rebuild(rgb, i * 3, gain);
                px[i] = color(rgb[i * 3], rgb[i * 3 + 1], rgb[i * 3 + 2], light);
            }
            out.getRaster().setDataElements(0, from, w, rows, px);
        });
        return Turn.apply(out, shot.turn());
    }

    private float[] given(int left, int top, int w, int h, double[] gain) {
        float[] out = new float[w * h * 3];
        for (int i = 0; i < out.length; i++) out[i] = (float) (sensor.value(left + i / 3 % w, top + i / 3 / w, i % 3) * gain[i % 3]);
        return out;
    }

    /**
     * Ist eine Farbe gesaettigt, fehlt ein Teil von ihr. Solche Lichter wuerden rosa oder tuerkis; sie werden deshalb
     * neutral, behalten aber ihre Helligkeit und damit die Zeichnung, die beim Abdunkeln zurueckkommt.
     */
    private static void rebuild(float[] rgb, int o, double[] gain) {
        double most = Math.max(rgb[o] / gain[0], Math.max(rgb[o + 1] / gain[1], rgb[o + 2] / gain[2]));
        if (most < NEARLY_FULL) return;
        float mean = (rgb[o] + rgb[o + 1] + rgb[o + 2]) / 3;
        float top = Math.max(rgb[o], Math.max(rgb[o + 1], rgb[o + 2]));
        float share = (float) Math.min(1, (most - NEARLY_FULL) / (1 - NEARLY_FULL));
        for (int c = 0; c < 3; c++) rgb[o + c] += ((mean + top) / 2 - rgb[o + c]) * share;
    }

    private int color(float r, float g, float b, double light) {
        int out = 0xFF000000;
        for (int c = 0; c < 3; c++) {
            double at = place((colors[c * 3] * r + colors[c * 3 + 1] * g + colors[c * 3 + 2] * b) * light);
            int i = Math.min(STEPS - 1, (int) at);
            double t = curve[i] + (curve[i + 1] - curve[i]) * (at - i);
            out |= (int) Math.round(Math.max(0, Math.min(1, t)) * 255) << 16 - 8 * c;
        }
        return out;
    }
}
