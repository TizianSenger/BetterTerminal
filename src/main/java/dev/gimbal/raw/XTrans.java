package dev.gimbal.raw;

/**
 * Ergaenzt die Farben bei X-Trans von Fujifilm: Das Muster wiederholt sich erst nach sechs mal sechs Feldern, und
 * Nachbarn in festen Richtungen wie bei {@link Mosaic} gibt es nicht. Erst Gruen aus den gruenen Nachbarn, gewichtet
 * nach Abstand; dann Rot und Blau ueber ihren Unterschied zu Gruen, so bleiben Kanten ohne Farbsaeume.
 */
final class XTrans {
    /** So weit schaut die Rechnung ueber den Rand eines Streifens; ein Vielfaches von sechs, dann passt das Muster. */
    private static final int MARGIN = 6;
    /** Gewichte nach Abstand im Feld von fuenf mal fuenf. */
    private static final float[] WEIGHT = new float[25];

    static {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) WEIGHT[(dy + 2) * 5 + dx + 2] = dx == 0 && dy == 0 ? 0 : 1f / (dx * dx + dy * dy);
        }
    }

    private XTrans() {}

    static float[] fill(Sensor s, int left, int top, int w, int h, double[] gain) {
        int row = w + 2 * MARGIN;
        int rows = h + 2 * MARGIN;
        float[] raw = new float[row * rows];
        byte[] kind = new byte[row * rows];
        for (int y = 0; y < rows; y++) {
            int sy = inside(top - MARGIN + y, s.height());
            for (int x = 0; x < row; x++) {
                int sx = inside(left - MARGIN + x, s.width());
                int i = y * row + x;
                kind[i] = (byte) s.color(sx, sy);
                raw[i] = (float) (s.value(sx, sy, 0) * gain[kind[i]]);
            }
        }
        float[] green = new float[raw.length];
        for (int y = 2; y < rows - 2; y++) {
            for (int x = 2; x < row - 2; x++) {
                int i = y * row + x;
                green[i] = kind[i] == 1 ? raw[i] : average(raw, kind, row, i, 1, null);
            }
        }
        float[] out = new float[w * h * 3];
        int o = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++, o += 3) {
                int i = (y + MARGIN) * row + x + MARGIN;
                float g = green[i];
                out[o] = Math.max(0, kind[i] == 0 ? raw[i] : g + average(raw, kind, row, i, 0, green));
                out[o + 1] = g;
                out[o + 2] = Math.max(0, kind[i] == 2 ? raw[i] : g + average(raw, kind, row, i, 2, green));
            }
        }
        return out;
    }

    /**
     * Mittel der Nachbarn dieser Farbe im Feld von fuenf mal fuenf, nahe zaehlen mehr.
     *
     * @param minus null = die Werte selbst, sonst ihr Unterschied zu diesem Gruen
     */
    private static float average(float[] raw, byte[] kind, int row, int i, int color, float[] minus) {
        float sum = 0;
        float weights = 0;
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int j = i + dy * row + dx;
                if (kind[j] != color) continue;
                float wgt = WEIGHT[(dy + 2) * 5 + dx + 2];
                sum += wgt * (minus == null ? raw[j] : raw[j] - minus[j]);
                weights += wgt;
            }
        }
        return weights == 0 ? 0 : sum / weights;
    }

    /** Am Rand um ganze Muster zurueck, damit jede Stelle ihre richtige Farbe behaelt. */
    private static int inside(int i, int size) {
        while (i < 0) i += 6;
        while (i >= size) i -= 6;
        return i;
    }
}
