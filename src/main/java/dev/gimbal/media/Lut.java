package dev.gimbal.media;

import java.util.Locale;
import java.util.stream.IntStream;

/**
 * Eine Farbtabelle mit 33 Stufen je Kanal, wie sie auch Schnittprogramme benutzen. Bild, Videovorschau und Export lesen
 * dieselben Werte, deshalb sehen sie gleich aus.
 */
final class Lut {
    static final int SIZE = 33;
    /** Abstand zum naechsten Rot, Gruen und Blau in der Tabelle. */
    private static final int STEP_R = 3;
    private static final int STEP_G = SIZE * 3;
    private static final int STEP_B = SIZE * SIZE * 3;

    private final float[] table = new float[SIZE * SIZE * SIZE * 3];

    Lut(Grade grade) {
        Grade.Mapper mapper = grade.new Mapper();
        double[] c = new double[3];
        int at = 0;
        // Rot laeuft am schnellsten, so verlangt es das .cube-Format
        for (int b = 0; b < SIZE; b++) {
            for (int g = 0; g < SIZE; g++) {
                for (int r = 0; r < SIZE; r++) {
                    c[0] = r / (SIZE - 1.0);
                    c[1] = g / (SIZE - 1.0);
                    c[2] = b / (SIZE - 1.0);
                    mapper.map(c);
                    for (double v : c) table[at++] = (float) v;
                }
            }
        }
    }

    /** Rechnet die Bildpunkte an Ort und Stelle um, auf allen Kernen; die Deckkraft bleibt. */
    void apply(int[] argb, int width) {
        IntStream.range(0, argb.length / width).parallel().forEach(y -> {
            for (int i = y * width, end = i + width; i < end; i++) argb[i] = map(argb[i]);
        });
    }

    /** Zwischen den naechsten Stufen gemittelt, entlang der Diagonalen: So bleiben Grautoene grau. */
    private int map(int p) {
        float r = (p >> 16 & 0xFF) * (SIZE - 1) / 255f;
        float g = (p >> 8 & 0xFF) * (SIZE - 1) / 255f;
        float b = (p & 0xFF) * (SIZE - 1) / 255f;
        int ri = Math.min(SIZE - 2, (int) r);
        int gi = Math.min(SIZE - 2, (int) g);
        int bi = Math.min(SIZE - 2, (int) b);
        float fr = r - ri;
        float fg = g - gi;
        float fb = b - bi;
        int low = ri * STEP_R + gi * STEP_G + bi * STEP_B;
        int high = low + STEP_R + STEP_G + STEP_B;
        // Von low nach high geht es zuerst in Richtung des groessten Anteils, zuletzt in die des kleinsten
        int first;
        int second;
        if (fr >= fg && fr >= fb) {
            first = low + STEP_R;
            second = fg >= fb ? high - STEP_B : high - STEP_G;
        } else if (fg >= fb) {
            first = low + STEP_G;
            second = fr >= fb ? high - STEP_B : high - STEP_R;
        } else {
            first = low + STEP_B;
            second = fr >= fg ? high - STEP_G : high - STEP_R;
        }
        float big = Math.max(fr, Math.max(fg, fb));
        float small = Math.min(fr, Math.min(fg, fb));
        float middle = fr + fg + fb - big - small;
        int out = p >>> 24;
        for (int i = 0; i < 3; i++) {
            float v = table[low + i] * (1 - big) + table[first + i] * (big - middle) + table[second + i] * (middle - small) + table[high + i] * small;
            out = out << 8 | (int) (v * 255 + 0.5f);
        }
        return out;
    }

    /** Die Tabelle als .cube-Datei fuer FFmpeg. */
    String cube() {
        StringBuilder out = new StringBuilder(table.length * 9).append("LUT_3D_SIZE ").append(SIZE).append('\n');
        for (int i = 0; i < table.length; i += 3) {
            out.append(String.format(Locale.ROOT, "%.5f %.5f %.5f", table[i], table[i + 1], table[i + 2])).append('\n');
        }
        return out.toString();
    }
}
