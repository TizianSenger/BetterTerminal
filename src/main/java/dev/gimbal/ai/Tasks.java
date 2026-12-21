package dev.gimbal.ai;

import dev.gimbal.ai.Vision.Face;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleConsumer;

/** Was die Modelle mit Bildern tun: zerlegen, hineingeben, das Ergebnis wieder zu einem Bild machen. Laeuft im {@link Worker}. */
final class Tasks implements AutoCloseable {
    /** Groessere Bilder werden in Kacheln gerechnet, sonst reicht der Speicher der Karte nicht. */
    private static final int TILE = 256;
    /** So viel sehen die Kacheln voneinander, damit keine Naht bleibt. */
    private static final int OVERLAP = 16;
    static final int FACTOR = 4;
    private static final int FILL_SIDE = 512;
    private static final int SUBJECT_SIDE = 1024;
    private static final int FACE_SIDE = 640;
    private static final double FACE_SURE = 0.7;
    private static final float[] MEAN = {0.485f, 0.456f, 0.406f};
    private static final float[] SPREAD = {0.229f, 0.224f, 0.225f};

    /** null = nur der Prozessor. */
    private final OpenCl card;

    Tasks(OpenCl card) {
        this.card = card;
    }

    private Network load(Model model) throws IOException {
        return Network.load(model.find().orElseThrow(() -> new IOException(Vision.MISSING)), card);
    }

    @Override
    public void close() {
        if (card != null) card.close();
    }

    // ---------------------------------------------------------------- Bilder und Zahlen

    /** Rot, Gruen und Blau als drei Ebenen von 0 bis 1. */
    private static float[] planes(BufferedImage image) {
        int w = image.getWidth();
        int n = w * image.getHeight();
        int[] px = image.getRGB(0, 0, w, image.getHeight(), null, 0, w);
        float[] out = new float[3 * n];
        for (int i = 0; i < n; i++) {
            out[i] = (px[i] >> 16 & 0xFF) / 255f;
            out[n + i] = (px[i] >> 8 & 0xFF) / 255f;
            out[2 * n + i] = (px[i] & 0xFF) / 255f;
        }
        return out;
    }

    private static int level(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }

    private static int color(float[] planes, int plane, int i, float scale) {
        return 0xFF000000 | level(planes[i] * scale) << 16 | level(planes[plane + i] * scale) << 8 | level(planes[2 * plane + i] * scale);
    }

    static BufferedImage scaled(BufferedImage image, int width, int height) {
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image, 0, 0, width, height, null);
        g.dispose();
        return out;
    }

    // ---------------------------------------------------------------- Hochskalieren

    /** Viermal so breit und hoch, mit neu gezeichneten Einzelheiten. */
    BufferedImage enlarge(BufferedImage image, DoubleConsumer progress) throws IOException {
        int w = image.getWidth();
        int h = image.getHeight();
        BufferedImage out = new BufferedImage(w * FACTOR, h * FACTOR, BufferedImage.TYPE_INT_ARGB);
        int columns = (w + TILE - 1) / TILE;
        int rows = (h + TILE - 1) / TILE;
        // Das gruendliche Modell braucht auf dem Prozessor fuer ein Foto eine halbe Stunde
        try (Network network = load(card == null ? Model.ENLARGE_FAST : Model.ENLARGE_FINE)) {
            for (int t = 0; t < columns * rows; t++) {
                int done = t;
                tile(network, image, out, t % columns * TILE, t / columns * TILE, part -> progress.accept((done + part) / (columns * rows)));
            }
        }
        if (image.getColorModel().hasAlpha()) transparency(image, out);
        return out;
    }

    private static void tile(Network network, BufferedImage image, BufferedImage out, int x, int y, DoubleConsumer progress) {
        int x1 = Math.max(0, x - OVERLAP);
        int y1 = Math.max(0, y - OVERLAP);
        int x2 = Math.min(image.getWidth(), x + TILE + OVERLAP);
        int y2 = Math.min(image.getHeight(), y + TILE + OVERLAP);
        Tensor in = Tensor.of(planes(image.getSubimage(x1, y1, x2 - x1, y2 - y1)), 1, 3, y2 - y1, x2 - x1);
        Tensor made = network.run(Map.of(network.inputs().get(0), in), progress, () -> false).values().iterator().next();
        float[] f = made.floats();
        int width = made.shape[3];
        int plane = width * made.shape[2];
        int toX = Math.min(image.getWidth(), x + TILE) * FACTOR;
        int toY = Math.min(image.getHeight(), y + TILE) * FACTOR;
        for (int py = y * FACTOR; py < toY; py++) {
            for (int px = x * FACTOR; px < toX; px++) out.setRGB(px, py, color(f, plane, (py - y1 * FACTOR) * width + px - x1 * FACTOR, 255));
        }
    }

    /** Durchsichtigkeit kennt das Modell nicht; sie wird einfach mit vergroessert. */
    private static void transparency(BufferedImage from, BufferedImage to) {
        BufferedImage large = scaled(from, to.getWidth(), to.getHeight());
        for (int y = 0; y < to.getHeight(); y++) {
            for (int x = 0; x < to.getWidth(); x++) to.setRGB(x, y, to.getRGB(x, y) & 0xFFFFFF | large.getRGB(x, y) & 0xFF000000);
        }
    }

    // ---------------------------------------------------------------- Entfernen

    /** @param mask weiss, was weg soll; so gross wie das Bild */
    BufferedImage fill(BufferedImage image, BufferedImage mask, DoubleConsumer progress) throws IOException {
        int w = image.getWidth();
        int h = image.getHeight();
        int[] box = bounds(mask);
        if (box == null) return image;
        // Das Modell braucht Umgebung, um zu wissen, was dort hingehoert: etwa noch einmal so viel, wie weg soll
        int side = Math.min(Math.max(w, h), Math.max(FILL_SIDE, 2 * Math.max(box[2] - box[0], box[3] - box[1])));
        int cw = Math.min(w, side);
        int ch = Math.min(h, side);
        int x = Math.max(0, Math.min(w - cw, (box[0] + box[2] - cw) / 2));
        int y = Math.max(0, Math.min(h - ch, (box[1] + box[3] - ch) / 2));
        BufferedImage part = scaled(image.getSubimage(x, y, cw, ch), FILL_SIDE, FILL_SIDE);
        BufferedImage hole = scaled(mask.getSubimage(x, y, cw, ch), FILL_SIDE, FILL_SIDE);
        float[] open = new float[FILL_SIDE * FILL_SIDE];
        for (int i = 0; i < open.length; i++) open[i] = (hole.getRGB(i % FILL_SIDE, i / FILL_SIDE) & 0xFF) > 8 ? 1 : 0;
        float[] f;
        try (Network network = load(Model.FILL)) {
            f = network.run(Map.of("image", Tensor.of(planes(part), 1, 3, FILL_SIDE, FILL_SIDE), "mask", Tensor.of(open, 1, 1, FILL_SIDE, FILL_SIDE)), progress, () -> false)
                    .get("output").floats();
        }
        BufferedImage filled = new BufferedImage(FILL_SIDE, FILL_SIDE, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < open.length; i++) filled.setRGB(i % FILL_SIDE, i / FILL_SIDE, color(f, open.length, i, 1));
        BufferedImage back = scaled(filled, cw, ch);
        BufferedImage out = scaled(image, w, h);
        for (int py = 0; py < ch; py++) {
            for (int px = 0; px < cw; px++) {
                // Nur die Luecke kommt vom Modell; der weiche Rand der Maske verbirgt den Uebergang
                float a = Math.min(1, (mask.getRGB(x + px, y + py) & 0xFF) / 128f);
                if (a > 0) out.setRGB(x + px, y + py, mix(image.getRGB(x + px, y + py), back.getRGB(px, py), a));
            }
        }
        return out;
    }

    private static int mix(int a, int b, float part) {
        int out = a >>> 24;
        for (int shift = 16; shift >= 0; shift -= 8) out = out << 8 | level((a >> shift & 0xFF) * (1 - part) + (b >> shift & 0xFF) * part);
        return out;
    }

    /** Links, oben, rechts, unten dessen, was in der Maske nicht schwarz ist; null = nichts. */
    private static int[] bounds(BufferedImage mask) {
        int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, -1, -1};
        for (int y = 0; y < mask.getHeight(); y++) {
            for (int x = 0; x < mask.getWidth(); x++) {
                if ((mask.getRGB(x, y) & 0xFF) == 0) continue;
                b[0] = Math.min(b[0], x);
                b[1] = Math.min(b[1], y);
                b[2] = Math.max(b[2], x + 1);
                b[3] = Math.max(b[3], y + 1);
            }
        }
        return b[2] < 0 ? null : b;
    }

    // ---------------------------------------------------------------- Erkennen

    /** Eine Maske so gross wie das Bild: weiss ist das Motiv, schwarz der Hintergrund. */
    BufferedImage subject(BufferedImage image, DoubleConsumer progress) throws IOException {
        float[] in = planes(scaled(image, SUBJECT_SIDE, SUBJECT_SIDE));
        int plane = SUBJECT_SIDE * SUBJECT_SIDE;
        for (int i = 0; i < in.length; i++) in[i] = (in[i] - MEAN[i / plane]) / SPREAD[i / plane];
        float[] f;
        try (Network network = load(Model.SUBJECT)) {
            f = network.run(Map.of(network.inputs().get(0), Tensor.of(in, 1, 3, SUBJECT_SIDE, SUBJECT_SIDE)), progress, () -> false).values().iterator().next().floats();
        }
        BufferedImage out = new BufferedImage(SUBJECT_SIDE, SUBJECT_SIDE, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < plane; i++) out.setRGB(i % SUBJECT_SIDE, i / SUBJECT_SIDE, 0xFF000000 | level(Numbers.sigmoid(f[i]) * 255) * 0x010101);
        return scaled(out, image.getWidth(), image.getHeight());
    }

    List<Face> faces(BufferedImage image) throws IOException {
        double f = Math.min((double) FACE_SIDE / image.getWidth(), (double) FACE_SIDE / image.getHeight());
        BufferedImage small = new BufferedImage(FACE_SIDE, FACE_SIDE, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = small.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image, 0, 0, (int) (image.getWidth() * f), (int) (image.getHeight() * f), null);
        g.dispose();
        float[] rgb = planes(small);
        int plane = FACE_SIDE * FACE_SIDE;
        float[] in = new float[rgb.length];
        for (int i = 0; i < in.length; i++) in[i] = rgb[(2 - i / plane) * plane + i % plane] * 255; // dieses Modell will Blau zuerst
        Map<String, Tensor> found;
        try (Network network = load(Model.FACES)) {
            found = network.run(Map.of(network.inputs().get(0), Tensor.of(in, 1, 3, FACE_SIDE, FACE_SIDE)), p -> { }, () -> false);
        }
        List<Candidate> all = new ArrayList<>();
        for (int step : new int[]{8, 16, 32}) collect(found, step, f, all);
        all.sort(Comparator.comparingDouble(Candidate::sure).reversed());
        List<Face> out = new ArrayList<>();
        // Jedes Gesicht wird mehrfach gefunden; behalten wird das sicherste
        for (Candidate c : all) if (out.stream().noneMatch(o -> overlap(o, c.face()) > 0.3)) out.add(c.face());
        return out;
    }

    private record Candidate(double sure, Face face) {}

    private static void collect(Map<String, Tensor> found, int step, double scale, List<Candidate> into) {
        float[] kind = found.get("cls_" + step).floats();
        float[] object = found.get("obj_" + step).floats();
        float[] box = found.get("bbox_" + step).floats();
        float[] points = found.get("kps_" + step).floats();
        int columns = FACE_SIDE / step;
        for (int i = 0; i < kind.length; i++) {
            double sure = Math.sqrt(Math.max(0, Math.min(1, kind[i])) * Math.max(0, Math.min(1, object[i])));
            if (sure < FACE_SURE) continue;
            int column = i % columns;
            int row = i / columns;
            double w = Math.exp(box[4 * i + 2]) * step / scale;
            double h = Math.exp(box[4 * i + 3]) * step / scale;
            double[] eyes = new double[4];
            for (int e = 0; e < 4; e++) eyes[e] = (points[10 * i + e] + (e % 2 == 0 ? column : row)) * step / scale;
            into.add(new Candidate(sure, new Face((column + box[4 * i]) * step / scale - w / 2, (row + box[4 * i + 1]) * step / scale - h / 2, w, h, eyes[0], eyes[1], eyes[2], eyes[3])));
        }
    }

    /** Gemeinsame Flaeche geteilt durch die gesamte. */
    static double overlap(Face a, Face b) {
        double w = Math.min(a.x() + a.width(), b.x() + b.width()) - Math.max(a.x(), b.x());
        double h = Math.min(a.y() + a.height(), b.y() + b.height()) - Math.max(a.y(), b.y());
        if (w <= 0 || h <= 0) return 0;
        return w * h / (a.width() * a.height() + b.width() * b.height() - w * h);
    }
}
