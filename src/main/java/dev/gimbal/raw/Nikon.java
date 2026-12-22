package dev.gimbal.raw;

import dev.gimbal.raw.LosslessJpeg.Bits;
import dev.gimbal.raw.LosslessJpeg.Codes;
import dev.gimbal.raw.Tiff.Bytes;
import dev.gimbal.raw.Tiff.Entry;
import dev.gimbal.raw.Tiff.Folder;

import java.io.IOException;
import java.util.Arrays;

/** NEF von Nikon, unverpackt oder in Nikons eigener Packung. Die Sorte "High Efficiency" ist nicht offengelegt. */
final class Nikon {
    private static final int PACKED = 34713;
    private static final int BALANCE = 0x0C;
    private static final int BLACK = 0x3D;
    private static final int CROP = 0x45;
    private static final int TABLE = 0x96;
    private static final int PATTERN = 0x828E;

    /** Wie viele Folgen es je Laenge gibt. Je drei fuer 12 und 14 Bit: mit Verlust, dasselbe im unteren Teil des Bildes, ohne Verlust. */
    private static final int[][] COUNTS = {
        {0, 1, 5, 1, 1, 1, 1, 1, 1, 2, 0, 0, 0, 0, 0, 0}, {0, 1, 5, 1, 1, 1, 1, 1, 1, 2, 0, 0, 0, 0, 0, 0},
        {0, 1, 4, 2, 3, 1, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0}, {0, 1, 4, 3, 1, 1, 1, 1, 1, 2, 0, 0, 0, 0, 0, 0},
        {0, 1, 5, 1, 1, 1, 1, 1, 1, 1, 2, 0, 0, 0, 0, 0}, {0, 1, 4, 2, 2, 3, 1, 2, 0, 0, 0, 0, 0, 0, 0, 0}};
    private static final int[][] SYMBOLS = {
        {5, 4, 3, 6, 2, 7, 1, 0, 8, 9, 11, 10, 12}, {0x39, 0x5A, 0x38, 0x27, 0x16, 5, 4, 3, 2, 1, 0, 11, 12, 12},
        {5, 4, 6, 3, 7, 2, 8, 1, 9, 0, 10, 11, 12}, {5, 6, 4, 7, 8, 3, 9, 2, 1, 0, 10, 11, 12, 13, 14},
        {8, 0x5C, 0x4B, 0x3A, 0x29, 7, 6, 5, 4, 3, 2, 1, 0, 13, 14}, {7, 6, 8, 5, 9, 4, 10, 3, 11, 12, 2, 0, 1, 13, 14}};

    private Nikon() {}

    static Shot read(Tiff t) throws IOException {
        Folder first = t.first();
        Folder f = Makers.sensorFolder(t);
        Entry note = t.exif().get(Makers.MAKER_NOTE);
        // Die Angaben des Herstellers sind eine eigene TIFF-Datei hinter "Nikon" und der Version
        if (note == null || note.count() < 20 || !note.text().startsWith("Nikon")) throw new IOException(Makers.UNSUPPORTED);
        long base = note.at() + 10;
        Bytes inner = new Bytes(t.bytes().data(), t.bytes().u8(base) == 'I');
        Folder maker = Tiff.folder(inner, base + inner.u32(base + 4), base);

        int w = f.whole(0x100, 0);
        int h = f.whole(0x101, 0);
        Makers.size(w, h);
        int bits = f.whole(0x102, 14);
        int packing = f.whole(Makers.COMPRESSION, 0);
        short[] values;
        if (packing == Blocks.NONE) values = Blocks.read(t.bytes(), f);
        else if (packing == PACKED && maker.has(TABLE)) values = unpack(t, f, maker.get(TABLE), w, h, bits);
        else throw new IOException(Makers.UNSUPPORTED);

        double[] rb = maker.numbers(BALANCE);
        double[] balance = rb == null || rb.length < 2 || rb[0] <= 0 || rb[1] <= 0 ? null : new double[]{rb[0], 1, rb[1]};
        double[] black = maker.has(BLACK) && maker.get(BLACK).count() == 4 ? maker.numbers(BLACK) : Makers.same(0);
        // Schwarz gibt Nikon immer in 14 Bit an
        if (bits == 12 && Arrays.stream(black).max().orElse(0) > 400) black = Arrays.stream(black).map(v -> v / 4).toArray();
        double[] area = maker.numbers(CROP);
        int[] crop = area != null && area.length == 4 && area[2] > 0 ? Arrays.stream(area).mapToInt(v -> (int) v).toArray() : new int[]{0, 0, w, h};
        return new Shot(Sensor.of(w, h, 1, values, Makers.pattern(f, PATTERN), black, Makers.white(values, (1 << bits) - 1), crop),
                balance, Makers.camera(first).matrix(), first.whole(0x112, 1));
    }

    private static short[] unpack(Tiff t, Folder f, Entry table, int w, int h, int bits) throws IOException {
        Bytes b = table.bytes();
        int version = b.u8(table.at());
        int kind = b.u8(table.at() + 1);
        int size = f.whole(0x117, 0);
        // Die D100 nennt ihre Daten verpackt, auch wenn sie es nicht sind
        if (version != 0x44 && version != 0x46 && version != 0x49 || size >= (long) w * h * 3 / 2) throw new IOException(Makers.UNSUPPORTED);
        long at = table.at() + 2 + (version == 0x49 || kind == 0x58 ? 2110 : 0);
        int[] start = new int[4];
        for (int i = 0; i < 4; i++) start[i] = b.u16(at + 2L * i);
        int points = b.u16(at + 8);
        at += 10;

        int max = 1 << bits;
        int[] curve = new int[1 << 15];
        for (int i = 0; i < curve.length; i++) curve[i] = i;
        int split = 0;
        int step = points > 1 ? max / (points - 1) : 0;
        if (version == 0x44 && (kind == 0x20 || kind == 0x40) && step > 0) {
            if (kind == 0x40) {
                step /= 4;
                max /= 4;
            }
            for (int i = 0; i < points; i++) curve[i * step] = b.u16(at + 2L * i);
            for (int i = 0; i < max; i++) {
                int part = i % step;
                if (part > 0) curve[i] = (curve[i - part] * (step - part) + curve[i - part + step] * part) / step;
            }
            split = b.u16(table.at() + 562);
        } else if (version != 0x46 && points <= 0x4001) {
            max = points;
            for (int i = 0; i < points; i++) curve[i] = b.u16(at + 2L * i);
        }
        while (max > 2 && curve[max - 2] == curve[max - 1]) max--;
        int from = f.whole(0x111, 0);
        int tree = (version == 0x46 ? 2 : 0) + (bits == 14 ? 3 : 0);
        return rows(new Bits(t.bytes().data(), from, from + size, false), tree, start, Arrays.copyOf(curve, max), split, w, h);
    }

    /** @param up die ersten beiden Werte der vorigen geraden und ungeraden Zeile */
    private static short[] rows(Bits in, int tree, int[] up, int[] curve, int split, int w, int h) throws IOException {
        Codes codes = new Codes(COUNTS[tree], SYMBOLS[tree]);
        short[] out = new short[w * h];
        int[] left = new int[2];
        int k = 0;
        for (int y = 0; y < h; y++) {
            if (split > 0 && y == split) codes = new Codes(COUNTS[tree + 1], SYMBOLS[tree + 1]);
            for (int x = 0; x < w; x++) {
                int d = difference(in, codes.next(in));
                if (x < 2) {
                    int i = (y & 1) << 1 | x;
                    up[i] += d;
                    left[x] = up[i];
                } else {
                    left[x & 1] += d;
                }
                out[k++] = (short) curve[Math.max(0, Math.min(curve.length - 1, (short) left[x & 1]))];
            }
        }
        return out;
    }

    /** @param code unten die Zahl der Bit, oben wie viele davon die Kamera weggelassen hat */
    private static int difference(Bits in, int code) {
        int length = code & 15;
        int cut = code >> 4;
        if (length == 0) return 0;
        int d = (in.get(length - cut) << 1) + 1 << cut >> 1;
        return (d & 1 << length - 1) == 0 ? d - (1 << length) + (cut == 0 ? 1 : 0) : d;
    }
}
