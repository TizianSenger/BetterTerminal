package dev.gimbal.media;

import dev.gimbal.media.Grade.Param;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.Random;
import java.util.stream.IntStream;

/** Rechnet einen {@link Grade} in ein Bild ein, wie ein Fotolabor. Blockiert; grosse Fotos auf allen Kernen. */
final class Develop {
    /** So stark hebt Klarheit Unterschiede hervor. */
    static final double CLARITY = 0.8;
    static final double SHARPNESS = 1.8;
    /** Streuung des Korns, in Stufen von 0 bis 255. */
    static final double GRAIN = 22;
    /** So viel vom weichen Licht kommt hoechstens dazu. */
    static final double GLOW = 0.75;
    /** So dunkel (oder hell) wird die Ecke hoechstens. */
    private static final double VIGNETTE = 0.85;
    private static final int NOISE_RADIUS = 2;

    private Develop() {}

    /** Weichzeichner fuer Klarheit: gross genug fuer Flaechen, bei jeder Aufloesung gleich im Verhaeltnis. */
    static double claritySigma(int width, int height) {
        return Math.max(2, Math.max(width, height) / 100.0);
    }

    static BufferedImage apply(BufferedImage source, Grade g) {
        return apply(source, Style.NONE.with(g));
    }

    static BufferedImage apply(BufferedImage source, Style style) {
        BufferedImage src = ImageOps.argb(source);
        if (style.none()) return src;
        Grade g = style.grade();
        int w = src.getWidth();
        int h = src.getHeight();
        int[] px = src.getRGB(0, 0, w, h, null, 0, w);
        if (g.get(Param.DENOISE) > 0) px = denoise(px, w, h, g.get(Param.DENOISE));
        if (g.changesColors()) new Lut(g).apply(px, w);
        if (g.get(Param.CLARITY) != 0) detail(px, w, h, (int) Math.round(claritySigma(w, h)), g.get(Param.CLARITY) * CLARITY);
        if (g.get(Param.SHARPNESS) > 0) detail(px, w, h, 1, g.get(Param.SHARPNESS) * SHARPNESS);
        for (Area area : style.areas()) if (!area.grade().none()) local(px, w, h, area);
        if (g.get(Param.GLOW) > 0) glow(px, w, h, g.get(Param.GLOW));
        if (g.get(Param.VIGNETTE) != 0) vignette(px, w, h, g.get(Param.VIGNETTE));
        if (g.get(Param.GRAIN) > 0) grain(px, w, h, g.get(Param.GRAIN));
        return image(px, w, h);
    }

    private static BufferedImage image(int[] px, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, h, px, 0, w);
        return out;
    }

    private static int clamp(double v) {
        return v <= 0 ? 0 : v >= 255 ? 255 : (int) (v + 0.5);
    }

    private static double luma(int p) {
        return Grade.luma(p >> 16 & 0xFF, p >> 8 & 0xFF, p & 0xFF);
    }

    /** Alle Kanaele gleich viel heller oder dunkler, so aendert sich die Farbe nicht. */
    private static int lighter(int p, double by) {
        return p & 0xFF000000 | clamp((p >> 16 & 0xFF) + by) << 16 | clamp((p >> 8 & 0xFF) + by) << 8 | clamp((p & 0xFF) + by);
    }

    /** Hebt hervor (oder glaettet), was von der weichgezeichneten Fassung abweicht. */
    private static void detail(int[] px, int w, int h, int radius, double amount) {
        int[] soft = ImageOps.blurAll(image(px, w, h), radius).getRGB(0, 0, w, h, null, 0, w);
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int i = y * w, end = i + w; i < end; i++) px[i] = lighter(px[i], (luma(px[i]) - luma(soft[i])) * amount);
        });
    }

    // ---------------------------------------------------------------- Bereiche und Leuchten

    /** Rechnet einen Bereich auf einer Kopie und mischt sie nach seiner Staerke hinein. */
    private static void local(int[] px, int w, int h, Area area) {
        int[] changed = px.clone();
        Grade g = area.grade();
        if (g.changesColors()) new Lut(g).apply(changed, w);
        if (g.get(Param.CLARITY) != 0) detail(changed, w, h, (int) Math.round(claritySigma(w, h)), g.get(Param.CLARITY) * CLARITY);
        int radius = (int) Math.round(area.blurSigma(w, h));
        int[] done = radius < 1 ? changed : ImageOps.blurAll(image(changed, w, h), radius).getRGB(0, 0, w, h, null, 0, w);
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                px[i] = mix(px[i], done[i], area.at(x + 0.5, y + 0.5, w, h));
            }
        });
    }

    private static int mix(int a, int b, double part) {
        double rest = 1 - part;
        return a & 0xFF000000 | clamp((a >> 16 & 0xFF) * rest + (b >> 16 & 0xFF) * part) << 16
                | clamp((a >> 8 & 0xFF) * rest + (b >> 8 & 0xFF) * part) << 8 | clamp((a & 0xFF) * rest + (b & 0xFF) * part);
    }

    static double glowSigma(int width, int height) {
        return Math.max(2, Math.max(width, height) / 55.0);
    }

    /** Helle Stellen strahlen in ihre Umgebung, wie durch einen Weichzeichner vor dem Objektiv. */
    private static void glow(int[] px, int w, int h, double amount) {
        int[] soft = ImageOps.blurAll(image(px, w, h), (int) Math.round(glowSigma(w, h))).getRGB(0, 0, w, h, null, 0, w);
        double k = amount * GLOW;
        int[] light = new int[256];
        for (int i = 0; i < 256; i++) light[i] = clamp(i * i / 255.0 * k); // Dunkles leuchtet nicht
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int i = y * w, end = i + w; i < end; i++) {
                int s = soft[i];
                int p = px[i];
                px[i] = p & 0xFF000000 | screen(p >> 16 & 0xFF, light[s >> 16 & 0xFF]) << 16 | screen(p >> 8 & 0xFF, light[s >> 8 & 0xFF]) << 8
                        | screen(p & 0xFF, light[s & 0xFF]);
            }
        });
    }

    private static int screen(int a, int b) {
        return 255 - (255 - a) * (255 - b) / 255;
    }

    // ---------------------------------------------------------------- Vignette, Korn, Rauschen

    /** Deckkraft der Vignette an dieser Stelle: in der Mitte 0, in den Ecken am staerksten. */
    private static double vignetteAt(int x, int y, int w, int h, double amount) {
        double dx = (x + 0.5) / w * 2 - 1;
        double dy = (y + 0.5) / h * 2 - 1;
        double corner = Math.sqrt((dx * dx + dy * dy) / 2);
        return Math.abs(amount) * VIGNETTE * Grade.smooth((corner - 0.3) / 0.75);
    }

    private static void vignette(int[] px, int w, int h, double amount) {
        int edge = amount > 0 ? 0 : 255; // mehr Vignette ist dunkler, weniger ist heller
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int x = 0; x < w; x++) {
                double a = vignetteAt(x, y, w, h, amount);
                int p = px[y * w + x];
                px[y * w + x] = p & 0xFF000000 | clamp((p >> 16 & 0xFF) * (1 - a) + edge * a) << 16
                        | clamp((p >> 8 & 0xFF) * (1 - a) + edge * a) << 8 | clamp((p & 0xFF) * (1 - a) + edge * a);
            }
        });
    }

    /** Nur die Vignette, durchsichtig zum Darueberlegen im Video. */
    static BufferedImage vignetteLayer(int w, int h, double amount) {
        int[] px = new int[w * h];
        int color = amount > 0 ? 0 : 0xFFFFFF;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) px[y * w + x] = (int) Math.round(vignetteAt(x, y, w, h, amount) * 255) << 24 | color;
        }
        return image(px, w, h);
    }

    /** Filmkorn. Immer dasselbe Muster, sonst flimmerte das Bild beim Ziehen an einem Regler. */
    private static void grain(int[] px, int w, int h, double amount) {
        IntStream.range(0, h).parallel().forEach(y -> {
            Random random = new Random(y * 7919L);
            for (int i = y * w, end = i + w; i < end; i++) px[i] = lighter(px[i], random.nextGaussian() * amount * GRAIN);
        });
    }

    /** Mittelt aehnliche Nachbarn; Kanten bleiben scharf, weil dort die Nachbarn zu verschieden sind. */
    private static int[] denoise(int[] px, int w, int h, double amount) {
        double sigma = 8 + 40 * amount;
        float[] weight = new float[256 * 3];
        for (int i = 0; i < weight.length; i++) weight[i] = (float) Math.exp(-(i / 3.0) * (i / 3.0) / (2 * sigma * sigma));
        int[] out = new int[px.length];
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int x = 0; x < w; x++) out[y * w + x] = quiet(px, w, h, x, y, weight);
        });
        return out;
    }

    private static int quiet(int[] px, int w, int h, int x, int y, float[] weight) {
        int p = px[y * w + x];
        int pr = p >> 16 & 0xFF;
        int pg = p >> 8 & 0xFF;
        int pb = p & 0xFF;
        float r = 0;
        float g = 0;
        float b = 0;
        float sum = 0;
        for (int yy = Math.max(0, y - NOISE_RADIUS), y2 = Math.min(h - 1, y + NOISE_RADIUS); yy <= y2; yy++) {
            for (int xx = Math.max(0, x - NOISE_RADIUS), x2 = Math.min(w - 1, x + NOISE_RADIUS); xx <= x2; xx++) {
                int q = px[yy * w + xx];
                int qr = q >> 16 & 0xFF;
                int qg = q >> 8 & 0xFF;
                int qb = q & 0xFF;
                float f = weight[Math.abs(pr - qr) + Math.abs(pg - qg) + Math.abs(pb - qb)];
                r += f * qr;
                g += f * qg;
                b += f * qb;
                sum += f;
            }
        }
        return p & 0xFF000000 | clamp(r / sum) << 16 | clamp(g / sum) << 8 | clamp(b / sum);
    }

    // ---------------------------------------------------------------- Von selbst verbessern

    /** Wie oft jede Stufe von 0 bis 255 vorkommt: Rot, Gruen, Blau, Helligkeit. */
    static int[][] histogram(BufferedImage image) {
        int[][] out = new int[4][256];
        int w = image.getWidth();
        int step = Math.max(1, Math.min(w, image.getHeight()) / 400); // eine Stichprobe genuegt
        for (int y = 0; y < image.getHeight(); y += step) {
            int[] row = image.getRGB(0, y, w, 1, null, 0, w);
            for (int x = 0; x < w; x += step) {
                int p = row[x];
                if (p >>> 24 < 128) continue; // Durchsichtiges sieht man nicht
                out[0][p >> 16 & 0xFF]++;
                out[1][p >> 8 & 0xFF]++;
                out[2][p & 0xFF]++;
                out[3][(int) luma(p)]++;
            }
        }
        return out;
    }

    /** So hell ist die Stufe, unter der dieser Anteil des Bildes liegt. */
    private static double percentile(int[] counts, double part) {
        double limit = Arrays.stream(counts).asLongStream().sum() * part;
        long seen = 0;
        for (int i = 0; i < counts.length; i++) {
            seen += counts[i];
            if (seen > limit) return i / 255.0;
        }
        return 1;
    }

    private static double mean(int[] counts) {
        double sum = 0;
        for (int i = 0; i < counts.length; i++) sum += (double) counts[i] * i;
        return sum / Math.max(1, Arrays.stream(counts).asLongStream().sum()) / 255;
    }

    private static double between(double min, double v, double max) {
        return Math.max(min, Math.min(max, v));
    }

    /** Schlaegt Werte vor: mittlere Helligkeit, volle Spanne von Schwarz bis Weiss, weniger Farbstich. Bewusst zurueckhaltend. */
    static Grade auto(BufferedImage image) {
        int[][] histogram = histogram(image);
        double low = percentile(histogram[3], 0.01);
        double middle = percentile(histogram[3], 0.5);
        double high = percentile(histogram[3], 0.99);
        if (high - low < 0.05) return Grade.NONE; // eine leere Flaeche hat nichts zu verbessern
        double exposure = between(-0.4, Math.log(0.46 / Math.max(0.04, middle)) / Math.log(2) * 0.5, 0.5);
        double gain = Math.pow(2, exposure * 2 / 2.2);
        double red = mean(histogram[0]);
        double green = mean(histogram[1]);
        double blue = mean(histogram[2]);
        Map<Param, Double> v = new EnumMap<>(Param.class);
        v.put(Param.EXPOSURE, exposure);
        v.put(Param.WHITES, between(0, (0.97 - high * gain) / 0.25, 0.7));
        v.put(Param.HIGHLIGHTS, between(-0.6, (1 - high * gain) * 2, 0));
        v.put(Param.BLACKS, between(-0.7, (0.02 - low * gain) / 0.15, 0));
        v.put(Param.SHADOWS, middle < 0.3 ? 0.25 : 0.1);
        v.put(Param.VIBRANCE, 0.2);
        v.put(Param.TEMPERATURE, between(-0.25, (blue - red) * 0.8, 0.25));
        v.put(Param.TINT, between(-0.2, (green - (red + blue) / 2) * 0.8, 0.2));
        v.replaceAll((p, x) -> Math.round(x * 100) / 100.0);
        return new Grade(v);
    }
}
