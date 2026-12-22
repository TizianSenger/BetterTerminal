package dev.gimbal.raw;

import dev.gimbal.raw.Tiff.Entry;
import dev.gimbal.raw.Tiff.Folder;

import java.io.IOException;
import java.util.Arrays;

/** Adobes offenes Format; auch viele Handys, Drohnen und Pentax, Leica und Ricoh schreiben es. Es bringt alle Angaben mit. */
final class Dng {
    static final int VERSION = 50706;
    private static final int LINEARIZATION = 50712;
    private static final int BLACK = 50714;
    private static final int WHITE = 50717;
    private static final int CROP_ORIGIN = 50719;
    private static final int CROP_SIZE = 50720;
    private static final int MATRIX_1 = 50721;
    private static final int MATRIX_2 = 50722;
    private static final int NEUTRAL = 50728;
    private static final int LIGHT_2 = 50779;
    private static final int ACTIVE_AREA = 50829;
    /** Gluehlicht, nach der Zaehlung von EXIF. */
    private static final int TUNGSTEN = 17;

    private Dng() {}

    static Shot read(Tiff t) throws IOException {
        Folder first = t.first();
        Folder f = Makers.sensorFolder(t);
        int w = f.whole(0x100, 0);
        int h = f.whole(0x101, 0);
        Makers.size(w, h);
        int samples = f.whole(0x115, 1);
        short[] values = Blocks.read(t.bytes(), f);
        linearize(values, f.get(LINEARIZATION));

        double[] area = f.numbers(ACTIVE_AREA);
        int top = area == null ? 0 : (int) area[0];
        int left = area == null ? 0 : (int) area[1];
        int[] crop = Makers.crop(f, area == null ? new int[]{0, 0, w, h} : new int[]{left, top, (int) area[3] - left, (int) area[2] - top}, CROP_ORIGIN, CROP_SIZE);

        // Muster und Schwarzwerte zaehlen ab der belichteten Flaeche, die auch auf einer ungeraden Zeile beginnen kann
        int[] filters = samples == 1 ? Makers.pattern(f, 33422) : Makers.RGGB;
        double[] levels = f.has(BLACK) ? f.numbers(BLACK) : new double[1];
        boolean four = levels.length == 4 && samples == 1;
        double mean = Arrays.stream(levels).average().orElse(0);
        int[] pattern = new int[4];
        double[] black = new double[4];
        for (int i = 0; i < 4; i++) {
            int at = ((i >> 1) + top & 1) << 1 | (i & 1) + left & 1;
            pattern[at] = filters[i];
            black[at] = four ? levels[i] : mean;
        }
        double white = f.whole(WHITE, (1 << f.whole(0x102, 16)) - 1);
        return new Shot(Sensor.of(w, h, samples, values, pattern, black, white, crop), balance(first.numbers(NEUTRAL)), matrix(first), first.whole(0x112, 1));
    }

    private static void linearize(short[] values, Entry table) throws IOException {
        if (table == null) return;
        short[] curve = new short[table.count()];
        for (int i = 0; i < curve.length; i++) curve[i] = (short) table.whole(i);
        for (int i = 0; i < values.length; i++) values[i] = curve[Math.min(curve.length - 1, values[i] & 0xFFFF)];
    }

    private static double[] balance(double[] neutral) {
        if (neutral == null || neutral.length < 3 || Arrays.stream(neutral).anyMatch(v -> v <= 0)) return null;
        return new double[]{1 / neutral[0], 1 / neutral[1], 1 / neutral[2]};
    }

    /** Oft gibt es zwei, fuer Gluehlicht und fuer Tageslicht; gebraucht wird die fuer Tageslicht. */
    private static double[] matrix(Folder first) throws IOException {
        double[] m = first.numbers(first.has(MATRIX_2) && first.whole(LIGHT_2, 21) != TUNGSTEN ? MATRIX_2 : MATRIX_1);
        return m != null && m.length == 9 ? m : Makers.camera(first).matrix();
    }
}
