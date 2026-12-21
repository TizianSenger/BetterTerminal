package dev.gimbal.raw;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

/**
 * Baut kleine Rohdaten fuer Tests, so wie Kameras sie schreiben. Das Motiv: links oben rot, rechts oben gruen, links
 * unten blau, rechts unten grau.
 */
public final class RawFiles {
    public static final int WIDTH = 96;
    public static final int HEIGHT = 64;
    /** Von XYZ nach sRGB: eine Kamera, die Farben genau so sieht wie ein Bildschirm. */
    private static final double[] PLAIN = {3.2404542, -1.5371385, -0.4985314, -0.9692660, 1.8760108, 0.0415560, 0.0556434, -0.2040259, 1.0572252};

    /** Ein Eintrag: Typ, Anzahl und die fertigen Bytes. */
    record Value(int type, int count, byte[] data) {}

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    private RawFiles() {
        put(new byte[]{'I', 'I', 42, 0, 0, 0, 0, 0});
    }

    private void put(byte[] b) {
        out.write(b, 0, b.length);
    }

    private int blob(byte[] b) {
        if (out.size() % 2 == 1) out.write(0);
        int at = out.size();
        put(b);
        return at;
    }

    static byte[] little(int size, long... v) {
        byte[] b = new byte[size * v.length];
        for (int i = 0; i < b.length; i++) b[i] = (byte) (v[i / size] >> 8 * (i % size));
        return b;
    }

    static Value shorts(long... v) {
        return new Value(3, v.length, little(2, v));
    }

    static Value longs(long... v) {
        return new Value(4, v.length, little(4, v));
    }

    static Value bytes(int type, byte... v) {
        return new Value(type, v.length, v);
    }

    static Value text(String s) {
        byte[] b = (s + "\0").getBytes(StandardCharsets.US_ASCII);
        return new Value(2, b.length, b);
    }

    static Value fractions(int type, double... v) {
        long[] parts = new long[v.length * 2];
        for (int i = 0; i < v.length; i++) {
            parts[2 * i] = Math.round(v[i] * 1_000_000);
            parts[2 * i + 1] = 1_000_000;
        }
        return new Value(type, v.length, little(4, parts));
    }

    /** Schreibt ein Verzeichnis. @param base darauf beziehen sich seine Stellen. @return wo es steht */
    private int folder(Map<Integer, Value> entries, int base) {
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        f.writeBytes(little(2, entries.size()));
        for (Map.Entry<Integer, Value> e : new TreeMap<>(entries).entrySet()) {
            Value v = e.getValue();
            f.writeBytes(little(2, e.getKey(), v.type));
            f.writeBytes(little(4, v.count));
            byte[] inline = new byte[4];
            if (v.data.length <= 4) System.arraycopy(v.data, 0, inline, 0, v.data.length);
            f.writeBytes(v.data.length <= 4 ? inline : little(4, blob(v.data) - base));
        }
        f.writeBytes(new byte[4]);
        return blob(f.toByteArray());
    }

    private byte[] finish(Map<Integer, Value> first) {
        int at = folder(first, 0);
        byte[] b = out.toByteArray();
        System.arraycopy(little(4, at), 0, b, 4, 4);
        return b;
    }

    // ---------------------------------------------------------------- Das Motiv

    /** Was der Sensor misst. @param balance so viel schwaecher sieht er Rot und Blau. @param full Wert bei voller Helligkeit */
    static short[] scene(double red, double blue, double black, double full) {
        short[] v = new short[WIDTH * HEIGHT];
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int color = (y & 1) + (x & 1);
                int patch = (y < HEIGHT / 2 ? 0 : 2) + (x < WIDTH / 2 ? 0 : 1);
                double light = patch == 3 ? 0.4 : patch == color ? 0.5 : 0.05;
                v[y * WIDTH + x] = (short) Math.round(black + light * full / (color == 0 ? red : color == 2 ? blue : 1));
            }
        }
        return v;
    }

    private static Map<Integer, Value> sensor(int compression, int bits, int at, int size) {
        return new TreeMap<>(Map.of(0x100, longs(WIDTH), 0x101, longs(HEIGHT), 0x102, shorts(bits), 0x103, shorts(compression), 0x106, shorts(32803),
                0x111, longs(at), 0x115, shorts(1), 0x116, longs(HEIGHT), 0x117, longs(size), 0x828E, bytes(1, (byte) 0, (byte) 1, (byte) 1, (byte) 2)));
    }

    // ---------------------------------------------------------------- Dateien

    /** Was sich an einem DNG aendern laesst. @param more weitere oder andere Eintraege fuer die Messwerte. @param preview null = keins */
    public static byte[] dng(int turn, Map<Integer, Value> more, byte[] preview) {
        return dng(turn, 1, 16, little(2, wide(scene(2, 1.5, 256, 4095 - 256))), more, preview);
    }

    static byte[] dng(int turn, int compression, int bits, byte[] data, Map<Integer, Value> more, byte[] preview) {
        RawFiles f = new RawFiles();
        if (preview != null) f.blob(preview);
        Map<Integer, Value> s = sensor(compression, bits, f.blob(data), data.length);
        s.put(33422, bytes(1, (byte) 0, (byte) 1, (byte) 1, (byte) 2));
        s.put(50714, shorts(256));
        s.put(50717, shorts(4095));
        s.putAll(more);
        int sub = f.folder(s, 0);
        return f.finish(Map.of(0x10F, text("Testkamera"), 0x110, text("Eins"), 0x112, shorts(turn), 0x14A, longs(sub), 50706, bytes(1, (byte) 1, (byte) 4, (byte) 0, (byte) 0),
                50721, fractions(10, PLAIN), 50728, fractions(5, 0.5, 1, 1 / 1.5)));
    }

    static long[] wide(short[] v) {
        long[] out = new long[v.length];
        for (int i = 0; i < v.length; i++) out[i] = v[i] & 0xFFFF;
        return out;
    }

    /** Zwei Werte je Bildpunkt, dazu die Streifen von Canon. */
    static byte[] cr2() {
        RawFiles f = new RawFiles();
        short[] in = scene(2, 1.5, 2048, 12_000);
        int wide = 40;
        short[] sliced = new short[in.length];
        int k = 0;
        for (int from = 0; from < WIDTH; from += wide) {
            for (int y = 0; y < HEIGHT; y++) for (int x = from; x < Math.min(WIDTH, from + wide); x++) sliced[k++] = in[y * WIDTH + x];
        }
        byte[] data = losslessJpeg(sliced, WIDTH / 2, HEIGHT, 2, 14);
        int at = f.blob(data);
        long[] colors = new long[1250];
        colors[0x3F] = 2048;
        colors[0x40] = colors[0x41] = 1024;
        colors[0x42] = 1536;
        // Kein dunkler Rand: Der Leser nimmt dann 0 als Schwarz, die Farben werden dadurch nur blasser
        int maker = f.folder(Map.of(0x4001, shorts(colors), 0xE0, shorts(34, WIDTH, HEIGHT, 1, 1, 0, 0, WIDTH - 1, HEIGHT - 1)), 0);
        int length = f.out.size() - maker;
        int exif = f.folder(Map.of(0x927C, new Value(7, length, new byte[0])), 0);
        // Die Herstellerangaben stehen schon in der Datei; der Eintrag soll dorthin zeigen
        byte[] whole = f.out.toByteArray();
        System.arraycopy(little(4, maker), 0, whole, exif + 2 + 8, 4);
        f.out.reset();
        f.put(whole);
        Map<Integer, Value> sensor = Map.of(0x103, shorts(6), 0x111, longs(at), 0x117, longs(data.length), 0xC640, shorts(2, wide, WIDTH - 2 * wide));
        int sub = f.folder(sensor, 0);
        return f.finish(Map.of(0x10F, text("Canon"), 0x110, text("Canon EOS 6D"), 0x112, shorts(1), 0x14A, longs(sub), 0x8769, longs(exif)));
    }

    /** Nikons verlustfreie Packung mit 14 Bit. */
    static byte[] nef() {
        RawFiles f = new RawFiles();
        short[] in = scene(2, 1.5, 1008, 15_000);
        int[] counts = {0, 1, 4, 2, 2, 3, 1, 2, 0, 0, 0, 0, 0, 0, 0, 0};
        int[] symbols = {7, 6, 8, 5, 9, 4, 10, 3, 11, 12, 2, 0, 1, 13, 14};
        BitsOut bits = new BitsOut(counts, symbols, false);
        int[] up = {2000, 2000, 2000, 2000};
        int[] left = new int[2];
        for (int i = 0; i < in.length; i++) {
            int x = i % WIDTH;
            int before = x < 2 ? up[(i / WIDTH & 1) << 1 | x] : left[x & 1];
            bits.difference(in[i] - before);
            left[x & 1] = in[i];
            if (x < 2) up[(i / WIDTH & 1) << 1 | x] = in[i];
        }
        byte[] data = bits.finish();
        int at = f.blob(data);
        int note = f.blob(new byte[]{'N', 'i', 'k', 'o', 'n', 0, 2, 0x10, 0, 0, 'I', 'I', 42, 0, 0, 0, 0, 0});
        int base = note + 10;
        byte[] table = little(2, 0x3046, 2000, 2000, 2000, 2000, 0);
        int maker = f.folder(Map.of(0x0C, fractions(5, 2, 1.5, 1, 1), 0x3D, shorts(1008, 1008, 1008, 1008), 0x45, shorts(2, 2, WIDTH - 4, HEIGHT - 4), 0x96, bytes(7, table)), base);
        int exif = f.folder(Map.of(0x927C, new Value(7, f.out.size() - note, new byte[0])), 0);
        byte[] whole = f.out.toByteArray();
        System.arraycopy(little(4, maker - base), 0, whole, base + 4, 4);
        System.arraycopy(little(4, note), 0, whole, exif + 2 + 8, 4);
        f.out.reset();
        f.put(whole);
        int sub = f.folder(sensor(34713, 14, at, data.length), 0);
        return f.finish(Map.of(0x10F, text("NIKON CORPORATION"), 0x110, text("NIKON D750"), 0x112, shorts(1), 0x14A, longs(sub), 0x8769, longs(exif)));
    }

    /** Ein Byte je Punkt; Weissabgleich offen neben den Messwerten. */
    static byte[] arw() {
        RawFiles f = new RawFiles();
        short[] in = scene(2, 1.5, 512, 3000);
        byte[] data = new byte[WIDTH * HEIGHT];
        for (int y = 0; y < HEIGHT; y++) for (int block = 0; block < WIDTH / 16; block++) sonyBlock(in, data, y, block);
        Map<Integer, Value> s = sensor(32767, 14, f.blob(data), data.length);
        s.put(0x7010, shorts(8000, 10_400, 12_900, 14_100));
        s.put(0x7310, shorts(512, 512, 512, 512));
        s.put(0x7313, new Value(8, 4, little(2, 2048, 1024, 1024, 1536)));
        s.put(0x787F, shorts(3512));
        int sub = f.folder(s, 0);
        return f.finish(Map.of(0x10F, text("SONY"), 0x110, text("ILCE-7M3"), 0x112, shorts(1), 0x14A, longs(sub)));
    }

    private static void sonyBlock(short[] in, byte[] out, int y, int block) {
        int[] v = new int[16];
        int start = y * WIDTH + block / 2 * 32 + (block & 1);
        int max = 0;
        int min = 0;
        for (int i = 0; i < 16; i++) {
            v[i] = in[start + 2 * i] >> 1;
            if (v[i] > v[max]) max = i;
            if (v[i] < v[min]) min = i;
        }
        if (max == min) min = 1;
        int shift = 0;
        while (shift < 4 && 0x80 << shift <= v[max] - v[min]) shift++;
        java.math.BigInteger all = java.math.BigInteger.valueOf(v[max] | (long) v[min] << 11 | (long) max << 22 | (long) min << 26);
        int bit = 30;
        for (int i = 0; i < 16; i++) {
            if (i == max || i == min) continue;
            all = all.or(java.math.BigInteger.valueOf(v[i] - v[min] >> shift).shiftLeft(bit));
            bit += 7;
        }
        for (int i = 0; i < 16; i++) out[y * WIDTH + block * 16 + i] = all.shiftRight(8 * i).byteValue();
    }

    // ---------------------------------------------------------------- Packen

    /** Schreibt Unterschiede als Bitfolgen. */
    private static final class BitsOut {
        private final int[] codes = new int[256];
        private final int[] lengths = new int[256];
        private final boolean stuffed;
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private int held;
        private int count;

        BitsOut(int[] counts, int[] symbols, boolean stuffed) {
            this.stuffed = stuffed;
            int code = 0;
            int n = 0;
            for (int length = 1; length <= 16; length++) {
                for (int i = 0; i < counts[length - 1]; i++) {
                    codes[symbols[n]] = code++;
                    lengths[symbols[n++]] = length;
                }
                code <<= 1;
            }
        }

        void put(int value, int n) {
            for (int i = n - 1; i >= 0; i--) {
                held = held << 1 | value >> i & 1;
                if (++count < 8) continue;
                out.write(held);
                if (stuffed && (held & 0xFF) == 0xFF) out.write(0);
                held = 0;
                count = 0;
            }
        }

        void difference(int d) {
            int length = 32 - Integer.numberOfLeadingZeros(Math.abs(d));
            put(codes[length], lengths[length]);
            put(d < 0 ? d + (1 << length) - 1 : d, length);
        }

        byte[] finish() {
            put(0xFF, 7);
            return out.toByteArray();
        }
    }

    /** Verlustfreies JPEG mit dem linken Nachbarn als Vorhersage. */
    static byte[] losslessJpeg(short[] in, int wide, int high, int parts, int bits) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xC4, 0, 2 + 17 + 15, 0});
        int[] counts = new int[16];
        counts[3] = 15;
        int[] symbols = new int[15];
        for (int i = 0; i < 16; i++) out.write(counts[i]);
        for (int i = 0; i < 15; i++) out.write(symbols[i] = i);
        out.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xC3, 0, (byte) (8 + 3 * parts), (byte) bits, (byte) (high >> 8), (byte) high, (byte) (wide >> 8), (byte) wide, (byte) parts});
        for (int i = 0; i < parts; i++) out.writeBytes(new byte[]{(byte) i, 0x11, 0});
        out.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xDA, 0, (byte) (6 + 2 * parts), (byte) parts});
        for (int i = 0; i < parts; i++) out.writeBytes(new byte[]{(byte) i, 0});
        out.writeBytes(new byte[]{1, 0, 0});
        BitsOut b = new BitsOut(counts, symbols, true);
        int row = wide * parts;
        for (int i = 0; i < in.length; i++) {
            int x = i % row;
            int guess = i < parts ? 1 << bits - 1 : x < parts ? in[i - row] : in[i - parts];
            b.difference(in[i] - guess);
        }
        out.writeBytes(b.finish());
        out.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xD9});
        return out.toByteArray();
    }
}
