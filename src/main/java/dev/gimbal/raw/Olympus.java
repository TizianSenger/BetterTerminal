package dev.gimbal.raw;

import dev.gimbal.raw.Tiff.Entry;
import dev.gimbal.raw.Tiff.Folder;

import java.io.IOException;

/**
 * ORF von Olympus und OM System. Meist komprimiert: Jeder Wert ist ein Unterschied zur Vorhersage aus den Nachbarn
 * derselben Farbe, mit einer Laenge, die sich der Unruhe der letzten Werte anpasst. Seltener schlicht 12 Bit gepackt
 * oder 16 Bit je Wert.
 */
final class Olympus {
    private static final int MAKER_NOTE = 0x927c;
    private static final int IMAGE_PROCESSING = 0x2040;

    private Olympus() {}

    static Shot read(Tiff t) throws IOException {
        Folder f = t.first();
        int w = f.whole(0x100, 0);
        int h = f.whole(0x101, 0);
        Makers.size(w, h);
        int at = f.whole(0x111, 0);
        long size = f.whole(0x117, 0) & 0xFFFFFFFFL;
        byte[] data = t.bytes().data();
        if (at <= 0 || at >= data.length) throw new IOException("The file is damaged.");
        short[] values;
        if (size >= 2L * w * h) values = unpacked(data, at, w, h, t.bytes().little());
        else if (size >= 3L * w * h / 2) values = packed12(data, at, w, h);
        else values = compressed(data, at + 7, w, h);

        double[] black = Makers.same(256);
        double[] balance = null;
        int[] crop = {0, 0, w, h};
        Folder processing = imageProcessing(t);
        if (processing != null) {
            // Der Sensor ist etwas groesser als das Bild; den Ausschnitt nennt die Kamera selbst
            int cw = processing.whole(0x614, 0);
            int ch = processing.whole(0x615, 0);
            if (cw > 2 && ch > 2) crop = new int[]{processing.whole(0x612, 0), processing.whole(0x613, 0), cw, ch};
            double[] levels = processing.numbers(0x600);
            if (levels != null && levels.length >= 4) black = new double[]{levels[0], levels[1], levels[2], levels[3]};
            double[] rb = processing.numbers(0x100);
            if (rb != null && rb.length >= 2 && rb[0] > 0 && rb[1] > 0) balance = new double[]{rb[0] / 256, 1, rb[1] / 256};
        }
        Cameras.Camera camera = Makers.camera(f);
        double white = camera.white() > 0 ? camera.white() : 4095;
        return new Shot(Sensor.of(w, h, 1, values, Makers.RGGB, black, Makers.white(values, white), crop),
                balance, camera.matrix(), f.whole(0x112, 1));
    }

    /**
     * Die Makernote beginnt mit "OLYMPUS", Byte-Reihenfolge und Version; ihre Verweise zaehlen ab ihrem Anfang. Aeltere
     * beginnen mit "OLYMP" und zaehlen ab dem Anfang der Datei.
     */
    private static Folder imageProcessing(Tiff t) {
        try {
            Folder exif = t.exif();
            Entry note = exif == null ? null : exif.get(MAKER_NOTE);
            if (note == null) return null;
            Tiff.Bytes b = t.bytes();
            long start = note.at();
            boolean modern = b.u8(start + 5) == 'U'; // "OLYMPUS"
            Folder main = modern ? Tiff.folder(b, start + 12, start) : Tiff.folder(b, start + 8, 0);
            Entry ip = main.get(IMAGE_PROCESSING);
            if (ip == null) return null;
            long base = modern ? start : 0;
            return Tiff.folder(b, base + ip.whole(0), base);
        } catch (IOException | RuntimeException e) {
            return null; // dann ohne Schwarzwert und Weissabgleich der Kamera
        }
    }

    private static short[] unpacked(byte[] data, int at, int w, int h, boolean little) throws IOException {
        if (at + 2L * w * h > data.length) throw new IOException("The file ends too early.");
        short[] out = new short[w * h];
        for (int i = 0; i < out.length; i++) {
            int a = data[at + 2 * i] & 0xFF;
            int b = data[at + 2 * i + 1] & 0xFF;
            out[i] = (short) (little ? a | b << 8 : a << 8 | b);
        }
        return out;
    }

    /** Zwei Werte in drei Bytes, das untere Halbbyte des mittleren gehoert zum ersten. */
    private static short[] packed12(byte[] data, int at, int w, int h) throws IOException {
        if (at + 3L * w * h / 2 > data.length) throw new IOException("The file ends too early.");
        short[] out = new short[w * h];
        for (int i = 0, o = at; i + 1 < out.length; i += 2, o += 3) {
            int a = data[o] & 0xFF;
            int b = data[o + 1] & 0xFF;
            int c = data[o + 2] & 0xFF;
            out[i] = (short) (a | (b & 0xF) << 8);
            out[i + 1] = (short) (b >> 4 | c << 4);
        }
        return out;
    }

    /** Die Kompression von Olympus, wie dcraw sie beschreibt. */
    static short[] compressed(byte[] data, int at, int w, int h) {
        short[] out = new short[w * h];
        Bits in = new Bits(data, at);
        int[][] carries = new int[2][3];
        for (int row = 0; row < h; row++) {
            for (int[] c : carries) java.util.Arrays.fill(c, 0);
            for (int col = 0; col < w; col++) {
                int[] carry = carries[col & 1];
                int i = 2 * (carry[2] < 3 ? 1 : 0);
                int nbits = 2 + i;
                while (((carry[0] & 0xFFFF) >> (nbits + i)) != 0) nbits++;
                int head = in.get(3);
                int low = head & 3;
                int sign = (head & 4) != 0 ? -1 : 0;
                int high = in.leadingZeros12();
                if (high == 12) high = in.get(16 - nbits) >> 1;
                carry[0] = (high << nbits) | in.get(nbits);
                int diff = (carry[0] ^ sign) + carry[1];
                carry[1] = (diff * 3 + carry[1]) >> 5;
                carry[2] = carry[0] > 16 ? 0 : carry[2] + 1;
                int pred;
                if (row < 2 && col < 2) {
                    pred = 0;
                } else if (row < 2) {
                    pred = out[row * w + col - 2];
                } else if (col < 2) {
                    pred = out[(row - 2) * w + col];
                } else {
                    int west = out[row * w + col - 2];
                    int north = out[(row - 2) * w + col];
                    int nw = out[(row - 2) * w + col - 2];
                    if (west < nw && nw < north || north < nw && nw < west) {
                        pred = Math.abs(west - nw) > 32 || Math.abs(north - nw) > 32 ? west + north - nw : (west + north) >> 1;
                    } else {
                        pred = Math.abs(west - nw) > Math.abs(north - nw) ? west : north;
                    }
                }
                out[row * w + col] = (short) Math.max(0, Math.min(4095, pred + ((diff << 2) | low)));
            }
        }
        return out;
    }

    /** Bits von vorn, das hoechste zuerst. */
    private static final class Bits {
        private final byte[] data;
        private int at;
        private long buffer;
        private int count;

        Bits(byte[] data, int at) {
            this.data = data;
            this.at = at;
        }

        private void fill(int n) {
            while (count < n) {
                int b = at < data.length ? data[at] & 0xFF : 0;
                at++;
                buffer = buffer << 8 | b;
                count += 8;
            }
        }

        int get(int n) {
            if (n <= 0) return 0;
            fill(n);
            count -= n;
            return (int) (buffer >>> count) & ((1 << n) - 1);
        }

        /** Wie viele Nullen vorn stehen, hoechstens 12; die Eins dahinter gehoert dazu. */
        int leadingZeros12() {
            fill(12);
            int peek = (int) (buffer >>> (count - 12)) & 0xFFF;
            if (peek == 0) {
                count -= 12;
                return 12;
            }
            int zeros = Integer.numberOfLeadingZeros(peek) - 20;
            count -= zeros + 1;
            return zeros;
        }
    }
}
