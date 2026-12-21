package dev.gimbal.raw;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Liest die Verzeichnisse einer TIFF-Datei. Fast alle Rohdaten sind so aufgebaut, auch die Angaben der Hersteller darin. */
final class Tiff {
    private static final int SUB_FOLDERS = 0x14A;
    private static final int EXIF = 0x8769;
    private static final int MOST_ENTRIES = 4096;
    /** Bytes je Wert, nach der Nummer des Typs. */
    private static final int[] SIZES = {0, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8, 4};

    /** Bytes mit der Reihenfolge, die in der Datei gilt. */
    record Bytes(byte[] data, boolean little) {
        int u8(long at) throws IOException {
            if (at < 0 || at >= data.length) throw new IOException("The file ends too early.");
            return data[(int) at] & 0xFF;
        }

        int u16(long at) throws IOException {
            return little ? u8(at) | u8(at + 1) << 8 : u8(at) << 8 | u8(at + 1);
        }

        long u32(long at) throws IOException {
            return little ? u16(at) | (long) u16(at + 2) << 16 : (long) u16(at) << 16 | u16(at + 2);
        }
    }

    /** Ein Eintrag; {@code at} ist die Stelle seiner Werte in der Datei. */
    record Entry(Bytes bytes, int type, int count, long at) {
        long whole(int i) throws IOException {
            return switch (type) {
                case 1, 2, 7 -> bytes.u8(at + i);
                case 6 -> (byte) bytes.u8(at + i);
                case 3 -> bytes.u16(at + 2L * i);
                case 8 -> (short) bytes.u16(at + 2L * i);
                case 9 -> (int) bytes.u32(at + 4L * i);
                case 5, 10, 11, 12 -> Math.round(number(i));
                default -> bytes.u32(at + 4L * i);
            };
        }

        double number(int i) throws IOException {
            return switch (type) {
                case 5 -> (double) bytes.u32(at + 8L * i) / Math.max(1, bytes.u32(at + 8L * i + 4));
                case 10 -> (double) (int) bytes.u32(at + 8L * i) / Math.max(1, (int) bytes.u32(at + 8L * i + 4));
                case 11 -> Float.intBitsToFloat((int) bytes.u32(at + 4L * i));
                case 12 -> {
                    long a = bytes.u32(at + 8L * i);
                    long b = bytes.u32(at + 8L * i + 4);
                    yield Double.longBitsToDouble(bytes.little ? b << 32 | a : a << 32 | b);
                }
                default -> whole(i);
            };
        }

        double[] numbers() throws IOException {
            double[] out = new double[count];
            for (int i = 0; i < count; i++) out[i] = number(i);
            return out;
        }

        String text() throws IOException {
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < count; i++) {
                int c = bytes.u8(at + i);
                if (c == 0) break;
                out.append((char) c);
            }
            return out.toString().strip();
        }
    }

    /** Ein Verzeichnis: Nummer des Eintrags -> Eintrag. */
    static final class Folder {
        private final Map<Integer, Entry> entries = new TreeMap<>();

        /** @return null = gibt es nicht */
        Entry get(int tag) {
            return entries.get(tag);
        }

        boolean has(int tag) {
            return entries.containsKey(tag);
        }

        int whole(int tag, int fallback) throws IOException {
            Entry e = entries.get(tag);
            return e == null || e.count == 0 ? fallback : (int) e.whole(0);
        }

        /** @return null = gibt es nicht */
        double[] numbers(int tag) throws IOException {
            Entry e = entries.get(tag);
            return e == null ? null : e.numbers();
        }

        String text(int tag) throws IOException {
            Entry e = entries.get(tag);
            return e == null ? "" : e.text();
        }
    }

    private final Bytes bytes;
    private final List<Folder> folders = new ArrayList<>();
    private Folder exif;

    private Tiff(Bytes bytes) {
        this.bytes = bytes;
    }

    static Tiff read(byte[] data) throws IOException {
        if (data.length < 8 || data[0] != data[1] || data[0] != 'I' && data[0] != 'M') throw new IOException("This is not a raw photo Gimbal can read.");
        Tiff t = new Tiff(new Bytes(data, data[0] == 'I'));
        Set<Long> seen = new HashSet<>();
        long at = t.bytes.u32(4);
        while (at > 0 && seen.add(at)) at = t.collect(at, seen);
        if (t.folders.isEmpty()) throw new IOException("The file is damaged.");
        return t;
    }

    private long collect(long at, Set<Long> seen) throws IOException {
        Folder f = new Folder();
        long next = fill(f, bytes, at, 0);
        folders.add(f);
        Entry sub = f.get(SUB_FOLDERS);
        for (int i = 0; sub != null && i < sub.count; i++) if (seen.add(sub.whole(i))) collect(sub.whole(i), seen);
        if (exif == null && f.has(EXIF)) exif = folder(bytes, f.get(EXIF).whole(0), 0);
        return next;
    }

    Bytes bytes() {
        return bytes;
    }

    /** Alle Verzeichnisse, das erste zuerst; darin verschachtelte folgen auf ihres. */
    List<Folder> folders() {
        return folders;
    }

    Folder first() {
        return folders.get(0);
    }

    /** Die Angaben zur Aufnahme; leer, wenn es keine gibt. */
    Folder exif() {
        return exif == null ? new Folder() : exif;
    }

    /** @param base darauf beziehen sich die Stellen im Verzeichnis */
    static Folder folder(Bytes bytes, long at, long base) throws IOException {
        Folder f = new Folder();
        fill(f, bytes, at, base);
        return f;
    }

    /** @return Stelle des naechsten Verzeichnisses, 0 = keins */
    private static long fill(Folder f, Bytes bytes, long at, long base) throws IOException {
        int n = bytes.u16(at);
        if (n > MOST_ENTRIES) throw new IOException("The file is damaged.");
        for (int i = 0; i < n; i++) {
            long e = at + 2 + 12L * i;
            int type = bytes.u16(e + 2);
            long count = bytes.u32(e + 4);
            if (type <= 0 || type >= SIZES.length || count > bytes.data.length) continue; // unbekannt oder kaputt: der Rest zaehlt trotzdem
            long value = count * SIZES[type] <= 4 ? e + 8 : base + bytes.u32(e + 8);
            if (value + count * SIZES[type] <= bytes.data.length) f.entries.put(bytes.u16(e), new Entry(bytes, type, (int) count, value));
        }
        long end = at + 2 + 12L * n;
        return end + 4 <= bytes.data.length ? bytes.u32(end) : 0;
    }
}
