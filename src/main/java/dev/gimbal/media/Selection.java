package dev.gimbal.media;

import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;

import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Was eine KI-Aufgabe gleich aendert, bevor sie es tut: rot ueber dem Bild, mit Umriss, und mit dem Pinsel
 * nachzubessern. Die Stellen zaehlen in Bildpunkten des Bildes, auf dem gesucht wurde.
 */
final class Selection {
    /** Was nach dem Bestaetigen passiert. */
    enum Purpose {
        /** Das Rote verschwindet, die KI malt den Hintergrund nach. */
        REMOVE("Remove", "Red is removed."),
        /** Das Rote wird durchsichtig. */
        CUT_OUT("Cut out", "Red becomes transparent."),
        /** Das Rote wird ein Bereich mit eigenen Reglern. */
        AREA("Select", "Red is selected.");

        final String action;
        final String meaning;

        Purpose(String action, String meaning) {
            this.action = action;
            this.meaning = meaning;
        }
    }

    /** Laengere Seite der roten Vorschau; feiner sieht man es auf dem Schirm nicht. */
    private static final int SHOWN = 1600;
    private static final int FILL = 0x73FF3B5C;
    private static final int EDGE = 0xFFFF3B5C;
    private static final int RIM = 0xF0FFFFFF;
    /** So oft laesst sich ein Pinselstrich zuruecknehmen. */
    private static final int UNDO = 30;

    final Purpose purpose;
    /** Bei AREA: das Rote ist der Hintergrund, nicht das Motiv. */
    final boolean background;
    /** Die KI hat es gefunden; der Rand einer gefundenen Person braucht beim Entfernen mehr Platz. */
    final boolean found;
    private final int width;
    private final int height;
    /** 255 = wird geaendert */
    private byte[] chosen;
    private final Deque<byte[]> before = new ArrayDeque<>();
    private Image tint;

    private Selection(Purpose purpose, boolean background, boolean found, int width, int height, byte[] chosen) {
        this.purpose = purpose;
        this.background = background;
        this.found = found;
        this.width = width;
        this.height = height;
        this.chosen = chosen;
    }

    /** Noch leer; was uebermalt wird, verschwindet. */
    static Selection painted(int width, int height) {
        return new Selection(Purpose.REMOVE, false, false, width, height, new byte[width * height]);
    }

    /**
     * @param subject    was die KI als Motiv erkannt hat, hell auf dunkel
     * @param background das Rote ist alles ausser dem Motiv
     */
    static Selection found(BufferedImage subject, Purpose purpose, boolean background) {
        int w = subject.getWidth();
        int h = subject.getHeight();
        int[] px = subject.getRGB(0, 0, w, h, null, 0, w);
        byte[] out = new byte[px.length];
        for (int i = 0; i < out.length; i++) out[i] = (byte) (background ? 255 - (px[i] & 0xFF) : px[i] & 0xFF);
        return new Selection(purpose, background, true, w, h, out);
    }

    int width() {
        return width;
    }

    int height() {
        return height;
    }

    /** Was der Balken ueber dem Bild sagt. */
    String hint() {
        return purpose.meaning + " Paint to add, hold Alt to take away.";
    }

    /** Nichts Rotes da, Bestaetigen haette keine Wirkung. */
    boolean empty() {
        for (byte b : chosen) if ((b & 0xFF) >= 128) return false;
        return true;
    }

    /**
     * Malt mit dem Pinsel hinzu oder weg.
     *
     * @param path  Punkte im gezeigten Bild, das shownWidth breit ist; die Auswahl kann eine andere Groesse haben
     * @param brush Durchmesser im gezeigten Bild
     * @param add   false = wegnehmen
     */
    void paint(List<double[]> path, double brush, int shownWidth, int shownHeight, boolean add) {
        double sx = (double) width / shownWidth;
        double sy = (double) height / shownHeight;
        List<double[]> here = path.stream().map(p -> new double[]{p[0] * sx, p[1] * sy}).toList();
        BufferedImage stroke = Mask.painted(width, height, here, brush * (sx + sy) / 2);
        int[] px = stroke.getRGB(0, 0, width, height, null, 0, width);
        byte[] next = chosen.clone();
        for (int i = 0; i < next.length; i++) {
            int v = px[i] & 0xFF;
            int now = next[i] & 0xFF;
            next[i] = (byte) (add ? Math.max(now, v) : Math.min(now, 255 - v));
        }
        if (before.size() == UNDO) before.removeLast();
        before.push(chosen);
        chosen = next;
        tint = null;
    }

    /** Nimmt den letzten Pinselstrich zurueck. @return false = es gab keinen */
    boolean undo() {
        if (before.isEmpty()) return false;
        chosen = before.pop();
        tint = null;
        return true;
    }

    /** Das Rote, weiss auf schwarz. */
    BufferedImage mask() {
        return image(chosen, false);
    }

    /** Das Motiv, weiss auf schwarz; bei Hintergrund-Auswahlen das Gegenteil des Roten. */
    BufferedImage subject() {
        return image(chosen, background);
    }

    private BufferedImage image(byte[] levels, boolean invert) {
        int[] px = new int[levels.length];
        for (int i = 0; i < px.length; i++) px[i] = 0xFF000000 | (invert ? 255 - (levels[i] & 0xFF) : levels[i] & 0xFF) * 0x010101;
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, width, height, px, 0, width);
        return out;
    }

    /** Die rote Vorschau mit Umriss, zum Strecken ueber das Bild. */
    Image tint() {
        if (tint == null) tint = tint(chosen, width, height, false);
        return tint;
    }

    /**
     * Rot halb durchsichtig, so stark wie levels hell ist; an der Grenze bei der Haelfte innen ein roter und aussen ein weisser Umriss: So sieht man die Grenze
     * auf hellem wie dunklem Grund.
     *
     * @param invert rot ist, wo levels dunkel ist
     */
    static Image tint(byte[] levels, int width, int height, boolean invert) {
        double s = Math.min(1, (double) SHOWN / Math.max(width, height));
        int w = Math.max(1, (int) Math.round(width * s));
        int h = Math.max(1, (int) Math.round(height * s));
        boolean[] in = new boolean[w * h];
        for (int y = 0; y < h; y++) {
            int row = Math.min(height - 1, (int) (y / s)) * width;
            for (int x = 0; x < w; x++) in[y * w + x] = (levels[row + Math.min(width - 1, (int) (x / s))] & 0xFF) >= 128 != invert;
        }
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                boolean inside = in[y * w + x];
                boolean edge = border(in, w, h, x, y, 2);
                int level = levels[Math.min(height - 1, (int) (y / s)) * width + Math.min(width - 1, (int) (x / s))] & 0xFF;
                int strength = invert ? 255 - level : level;
                // Verlaeufe und Kreise wirken weich: so rot, wie stark sie wirken
                int fill = (FILL >>> 24) * strength / 255 << 24 | FILL & 0xFFFFFF;
                px[y * w + x] = edge ? inside ? EDGE : RIM : fill;
            }
        }
        WritableImage out = new WritableImage(w, h);
        out.getPixelWriter().setPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(), px, 0, w);
        return out;
    }

    /** Liegt innerhalb von reach Punkten etwas, das anders ist? Am Bildrand zaehlt das Aeussere nicht. */
    private static boolean border(boolean[] in, int w, int h, int x, int y, int reach) {
        boolean self = in[y * w + x];
        for (int dy = -reach; dy <= reach; dy++) {
            int yy = y + dy;
            if (yy < 0 || yy >= h) continue;
            for (int dx = -reach; dx <= reach; dx++) {
                int xx = x + dx;
                if (xx >= 0 && xx < w && in[yy * w + xx] != self) return true;
            }
        }
        return false;
    }
}
