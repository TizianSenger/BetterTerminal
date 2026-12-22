package dev.gimbal.raw;

import dev.gimbal.raw.LosslessJpeg.Bits;
import dev.gimbal.raw.LosslessJpeg.Codes;
import dev.gimbal.raw.Tiff.Bytes;
import dev.gimbal.raw.Tiff.Entry;
import dev.gimbal.raw.Tiff.Folder;

import java.io.IOException;
import java.util.stream.IntStream;

/** ARW von Sony: unverpackt, verlustfrei und die gewoehnliche Packung mit einem Byte je Punkt. */
final class Sony {
    private static final int PACKED = 32767;
    private static final int BLACK = 0x7310;
    private static final int BALANCE = 0x7313;
    private static final int OLD_BALANCE = 0x7303;
    private static final int WHITE = 0x787F;
    private static final int KIND = 0x7000;
    /** Die erste Packung, in den Spiegelreflexkameras bis etwa 2008. */
    private static final int OLD = 3;
    private static final int CURVE = 0x7010;
    /** Laenge der Folge in den oberen, Bit des Unterschieds in den unteren acht Bit. */
    private static final int[] OLD_CODES = {0xF11, 0xF10, 0xE0F, 0xD0E, 0xC0D, 0xB0C, 0xA0B, 0x90A, 0x809, 0x708, 0x607, 0x506, 0x405, 0x304, 0x303, 0x300, 0x202, 0x201};
    private static final int PATTERN = 0x828E;
    private static final int CROP_ORIGIN = 50719;
    private static final int CROP_SIZE = 50720;
    private static final int PRIVATE = 0xC634;

    private Sony() {}

    static Shot read(Tiff t) throws IOException {
        Folder first = t.first();
        Folder f = Makers.sensorFolder(t);
        int w = f.whole(0x100, 0);
        int h = f.whole(0x101, 0);
        Makers.size(w, h);
        int packing = f.whole(Makers.COMPRESSION, 0);
        short[] values;
        int size = f.whole(0x117, 0);
        if (packing == PACKED && f.whole(KIND, 0) == OLD) values = unpackOld(new Bits(t.bytes().data(), f.whole(0x111, 0), f.whole(0x111, 0) + size, false), w, h);
        else if (packing == PACKED && size == (long) w * h) values = unpack(t.bytes().data(), f.whole(0x111, 0), curve(f.get(CURVE)), w, h);
        else if (packing == Blocks.NONE || packing == Blocks.LOSSLESS) values = Blocks.read(t.bytes(), f);
        else throw new IOException(Makers.UNSUPPORTED);

        Folder hidden = f.has(BALANCE) ? new Folder() : hidden(t, first);
        double[] black = f.has(BLACK) ? f.numbers(BLACK) : hidden.numbers(BLACK);
        return new Shot(Sensor.of(w, h, 1, values, Makers.pattern(f, PATTERN), black != null && black.length == 4 ? black : Makers.same(512),
                Makers.white(values, f.whole(WHITE, f.whole(KIND, 0) == OLD ? 4095 : 16_300)), Makers.crop(f, new int[]{0, 0, w, h}, CROP_ORIGIN, CROP_SIZE)),
                balance(f, hidden), Makers.camera(first).matrix(), first.whole(0x112, 1));
    }

    private static double[] balance(Folder f, Folder hidden) throws IOException {
        double[] rggb = f.has(BALANCE) ? f.numbers(BALANCE) : hidden.numbers(BALANCE);
        if (rggb != null && rggb.length == 4 && rggb[1] > 0) return new double[]{rggb[0] / rggb[1], 1, rggb[3] / rggb[1]};
        double[] grbg = hidden.numbers(OLD_BALANCE);
        return grbg != null && grbg.length == 4 && grbg[0] > 0 ? new double[]{grbg[1] / grbg[0], 1, grbg[2] / grbg[0]} : null;
    }

    /** In der Datei stehen acht Zeilen mehr, als die Kamera angibt. */
    private static final int EXTRA_ROWS = 8;

    /** Spalte fuer Spalte von rechts, erst die geraden Zeilen, dann die ungeraden; jeder Wert als Unterschied zum vorigen. */
    private static short[] unpackOld(Bits in, int w, int h) throws IOException {
        Codes codes = new Codes(OLD_CODES);
        short[] out = new short[w * h];
        int sum = 0;
        for (int x = w - 1; x >= 0; x--) {
            for (int start = 0; start < 2; start++) {
                for (int y = start; y < h + EXTRA_ROWS; y += 2) {
                    sum += LosslessJpeg.difference(in, codes.next(in));
                    if (y < h) out[y * w + x] = (short) sum;
                }
            }
        }
        return out;
    }

    /** Je 16 Punkte einer Farbe in 16 Byte: hoechster und niedrigster Wert, der Rest in 7 Bit dazwischen. */
    static short[] unpack(byte[] data, int start, int[] curve, int w, int h) throws IOException {
        if (start < 0 || start + (long) w * h > data.length) throw new IOException("The file ends too early.");
        short[] out = new short[w * h];
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int block = 0; (block + 1) * 16 <= w; block++) {
                int at = start + y * w + block * 16;
                int head = little(data, at, 4);
                int max = head & 0x7FF;
                int min = head >>> 11 & 0x7FF;
                int maxAt = head >>> 22 & 15;
                int minAt = head >>> 26 & 15;
                int shift = 0;
                while (shift < 4 && 0x80 << shift <= max - min) shift++;
                int bit = 30;
                for (int i = 0; i < 16; i++) {
                    int v = max;
                    if (i != maxAt && i == minAt) {
                        v = min;
                    } else if (i != maxAt) {
                        v = Math.min(0x7FF, ((little(data, at + (bit >> 3), 2) >> (bit & 7) & 0x7F) << shift) + min);
                        bit += 7;
                    }
                    // Zwei Bloecke teilen sich 32 Spalten: erst die geraden, dann die ungeraden
                    int x = block / 2 * 32 + (block & 1) + 2 * i;
                    if (x < w) out[y * w + x] = (short) curve[v << 1];
                }
            }
        });
        return out;
    }

    private static int little(byte[] data, int at, int bytes) {
        int out = 0;
        for (int i = 0; i < bytes && at + i < data.length; i++) out |= (data[at + i] & 0xFF) << 8 * i;
        return out;
    }

    /** Helle Stellen speichert Sony groeber; die Kurve macht das rueckgaengig. */
    private static int[] curve(Entry points) throws IOException {
        int[] knots = {0, 0, 0, 0, 0, 4095};
        for (int i = 0; points != null && i < 4 && i < points.count(); i++) knots[i + 1] = (int) points.whole(i) >> 2 & 0xFFF;
        int[] curve = new int[4096];
        for (int i = 0; i < 5; i++) for (int j = knots[i] + 1; j <= knots[i + 1]; j++) curve[j] = curve[j - 1] + (1 << i);
        return curve;
    }

    /** Weissabgleich und Schwarzwert sind oft verschluesselt; der Schluessel steht daneben. */
    private static Folder hidden(Tiff t, Folder first) throws IOException {
        Entry e = first.get(PRIVATE);
        if (e == null || e.count() < 1) return new Folder();
        Folder keys = Tiff.folder(t.bytes(), e.type() == 1 || e.type() == 7 ? t.bytes().u32(e.at()) : e.whole(0), 0);
        int at = keys.whole(0x7200, -1);
        int length = keys.whole(0x7201, -1);
        if (at < 0 || length < 0 || (long) at + length > t.bytes().data().length || !keys.has(0x7221)) return new Folder();
        byte[] open = t.bytes().data().clone();
        decrypt(open, at, length, (int) t.bytes().u32(keys.get(0x7221).at()));
        return Tiff.folder(new Bytes(open, t.bytes().little()), at, 0);
    }

    private static void decrypt(byte[] data, int at, int length, int key) {
        int[] pad = new int[128];
        int k = key;
        for (int i = 0; i < 4; i++) {
            k = k * 48_828_125 + 1;
            pad[i] = k;
        }
        pad[3] = pad[3] << 1 | (pad[0] ^ pad[2]) >>> 31;
        for (int i = 4; i < 127; i++) pad[i] = (pad[i - 4] ^ pad[i - 2]) << 1 | (pad[i - 3] ^ pad[i - 1]) >>> 31;
        for (int i = 0; i + 4 <= length; i += 4) {
            int p = 127 + i / 4;
            int mask = pad[p + 1 & 127] ^ pad[p + 65 & 127];
            pad[p & 127] = mask;
            for (int b = 0; b < 4; b++) data[at + i + b] ^= (byte) (mask >>> 24 - 8 * b);
        }
    }
}
