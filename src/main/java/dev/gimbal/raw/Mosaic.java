package dev.gimbal.raw;

/**
 * Ergaenzt die fehlenden Farben: Jeder Punkt des Sensors misst nur eine. Gruen folgt der Richtung, in der sich das Bild
 * weniger aendert, damit Kanten glatt bleiben; Rot und Blau kommen ueber ihren Unterschied zu Gruen.
 */
final class Mosaic {
    /** So weit schaut die Rechnung ueber den Rand eines Streifens. */
    private static final int MARGIN = 6;

    private final int row;
    private final float[] raw;
    private final float[] green;
    private final byte[] kind;

    private Mosaic(Sensor s, int left, int top, int w, int h, double[] gain) {
        row = w + 2 * MARGIN;
        int rows = h + 2 * MARGIN;
        raw = new float[row * rows];
        kind = new byte[row * rows];
        for (int y = 0; y < rows; y++) {
            int sy = mirror(top - MARGIN + y, s.height());
            for (int x = 0; x < row; x++) {
                int i = y * row + x;
                int sx = mirror(left - MARGIN + x, s.width());
                kind[i] = (byte) s.color(sx, sy);
                raw[i] = (float) (s.value(sx, sy, 0) * gain[kind[i]]);
            }
        }
        green = raw.clone();
        for (int y = 3; y < rows - 3; y++) {
            for (int x = 3; x < row - 3; x++) if (kind[y * row + x] != 1) green[y * row + x] = green(y * row + x);
        }
    }

    /** @param gain so viel zaehlt jede Farbe. @return Rot, Gruen und Blau je Punkt */
    static float[] fill(Sensor s, int left, int top, int w, int h, double[] gain) {
        Mosaic m = new Mosaic(s, left, top, w, h, gain);
        float[] out = new float[w * h * 3];
        int o = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++, o += 3) {
                int i = (y + MARGIN) * m.row + x + MARGIN;
                out[o] = Math.max(0, m.green[i] + m.chroma(i, 0));
                out[o + 1] = m.green[i];
                out[o + 2] = Math.max(0, m.green[i] + m.chroma(i, 2));
            }
        }
        return out;
    }

    /** Am Rand gespiegelt, immer um gerade viele Punkte: So bleibt das Muster der Filter richtig. */
    private static int mirror(int i, int size) {
        return i < 0 ? -i : i >= size ? 2 * (size - 1) - i : i;
    }

    private float green(int i) {
        float acrossTurn = 2 * raw[i] - raw[i - 2] - raw[i + 2];
        float downTurn = 2 * raw[i] - raw[i - 2 * row] - raw[i + 2 * row];
        float across = Math.abs(raw[i - 1] - raw[i + 1]) + Math.abs(acrossTurn) + beside(i, 1, row);
        float down = Math.abs(raw[i - row] - raw[i + row]) + Math.abs(downTurn) + beside(i, row, 1);
        float h = (raw[i - 1] + raw[i + 1]) / 2 + acrossTurn / 4;
        float v = (raw[i - row] + raw[i + row]) / 2 + downTurn / 4;
        // Weicher Uebergang zwischen den Richtungen, sonst flimmern feine Muster
        float a = across * across + 1e-9f;
        float d = down * down + 1e-9f;
        float low = Math.min(Math.min(raw[i - 1], raw[i + 1]), Math.min(raw[i - row], raw[i + row]));
        float high = Math.max(Math.max(raw[i - 1], raw[i + 1]), Math.max(raw[i - row], raw[i + row]));
        return Math.max(low, Math.min(high, (h * d + v * a) / (a + d)));
    }

    /** Wie sehr sich die Nachbarn daneben in dieselbe Richtung aendern; das macht die Wahl der Richtung sicherer. */
    private float beside(int i, int along, int across) {
        return (Math.abs(raw[i - across - along] - raw[i - across + along]) + Math.abs(raw[i + across - along] - raw[i + across + along])) / 2;
    }

    /** Mittlerer Unterschied der Nachbarn mit dieser Farbe zu Gruen. */
    private float chroma(int i, int color) {
        if (kind[i] == color) return raw[i] - green[i];
        if (kind[i] != 1) return (over(i - row - 1) + over(i - row + 1) + over(i + row - 1) + over(i + row + 1)) / 4;
        int step = kind[i - 1] == color ? 1 : row;
        return (over(i - step) + over(i + step)) / 2;
    }

    private float over(int i) {
        return raw[i] - green[i];
    }
}
