package dev.gimbal.raw;

import java.io.IOException;

/**
 * Verlustfreies JPEG (SOF3). Kameras speichern damit Sensorwerte: Jeder Wert steht als Unterschied zu seinen Nachbarn
 * da. Java kann nur gewoehnliches JPEG lesen.
 *
 * @param parts  Werte je Bildpunkt; Kameras legen so nebeneinanderliegende Sensorpunkte ab
 * @param values Zeile fuer Zeile, die Teile eines Bildpunkts nacheinander
 */
record LosslessJpeg(int width, int height, int parts, short[] values) {
    private static final String DAMAGED = "The picture data is damaged.";

    /** Verwandelt Bitfolgen in Werte; nachgeschlagen werden die naechsten 16 Bit auf einmal. */
    static final class Codes {
        /** Laenge in den oberen, Wert in den unteren acht Bit; 0 = gibt es nicht. */
        private final short[] table = new short[1 << 16];

        /** @param counts wie viele Folgen es mit 1 bis 16 Bit gibt */
        Codes(int[] counts, int[] symbols) {
            int code = 0;
            int n = 0;
            for (int length = 1; length <= 16; length++) {
                for (int i = 0; i < counts[length - 1] && n < symbols.length; i++, n++) {
                    int to = Math.min(table.length, code + 1 << 16 - length);
                    for (int k = code << 16 - length; k < to; k++) table[k] = (short) (length << 8 | symbols[n]);
                    code++;
                }
                code <<= 1;
            }
        }

        /** @param codes je Folge Laenge und Wert, aufsteigend geordnet: die mit lauter Nullen zuerst */
        Codes(int... codes) {
            int k = 0;
            for (int code : codes) for (int n = 0; n < 1 << 16 - (code >> 8); n++) table[k++] = (short) code;
        }

        int next(Bits in) throws IOException {
            int hit = table[in.peek16()];
            if (hit == 0) throw new IOException(DAMAGED);
            in.skip(hit >> 8);
            return hit & 0xFF;
        }
    }

    /** Liest Bit fuer Bit, das hoechste zuerst. Hinter dem Ende kommen nur noch Nullen. */
    static final class Bits {
        private final byte[] data;
        private final int end;
        private final boolean stuffed;
        private int at;
        private long held;
        private int count;

        /** @param stuffed wie in JPEG: Nach FF folgt 00, alles andere ist eine Marke und beendet die Daten */
        Bits(byte[] data, int at, int end, boolean stuffed) {
            this.data = data;
            this.at = at;
            this.end = Math.min(end, data.length);
            this.stuffed = stuffed;
        }

        private void fill() {
            while (count <= 48) {
                int b = 0;
                if (at < end) {
                    b = data[at] & 0xFF;
                    if (!stuffed || b != 0xFF) at++;
                    else if (at + 1 < end && data[at + 1] == 0) at += 2;
                    else b = 0;
                }
                held = held << 8 | b;
                count += 8;
            }
        }

        int peek16() {
            if (count < 16) fill();
            return (int) (held >> count - 16) & 0xFFFF;
        }

        void skip(int n) {
            count -= n;
        }

        int get(int n) {
            if (count < n) fill();
            count -= n;
            return (int) (held >> count) & (1 << n) - 1;
        }

        /** Weiter hinter der naechsten Marke fuer einen Neustart. */
        private void restart() {
            count = 0;
            while (at + 1 < end && !((data[at] & 0xFF) == 0xFF && (data[at + 1] & 0xF8) == 0xD0)) at++;
            at += 2;
        }
    }

    /** Unterschied mit so vielen Bit; fuehrt eine 0, ist er negativ. */
    static int difference(Bits in, int length) {
        if (length == 0) return 0;
        if (length == 16) return -32768;
        int v = in.get(length);
        return v < 1 << length - 1 ? v - (1 << length) + 1 : v;
    }

    /** Was der Kopf der Datei angibt. */
    private static final class Head {
        private final Codes[] tables = new Codes[4];
        private int bits;
        private int high;
        private int wide;
        private int parts;
        private int restart;

        private void size(Tiff.Bytes b, int at) throws IOException {
            bits = b.u8(at);
            high = b.u16(at + 1);
            wide = b.u16(at + 3);
            parts = b.u8(at + 5);
            for (int i = 0; i < parts; i++) if (b.u8(at + 7 + 3 * i) != 0x11) throw new IOException("Reduced raw files (sRAW) are not supported.");
            if (parts == 0 || parts > 4 || (long) wide * high * parts > Integer.MAX_VALUE / 4) throw new IOException(DAMAGED);
        }

        private void tables(Tiff.Bytes b, int from, int to) throws IOException {
            int p = from;
            while (p < to) {
                int id = b.u8(p++) & 3;
                int[] counts = new int[16];
                int sum = 0;
                for (int i = 0; i < 16; i++) sum += counts[i] = b.u8(p++);
                int[] symbols = new int[sum];
                for (int i = 0; i < sum; i++) symbols[i] = b.u8(p++);
                tables[id] = new Codes(counts, symbols);
            }
        }

        private LosslessJpeg values(Tiff.Bytes b, int at, int length, int end) throws IOException {
            if (parts == 0) throw new IOException(DAMAGED);
            Codes[] used = new Codes[parts];
            for (int i = 0; i < parts; i++) {
                used[i] = tables[b.u8(at + 2 + 2 * i) >> 4 & 3];
                if (used[i] == null) throw new IOException(DAMAGED);
            }
            int predictor = b.u8(at + 1 + 2 * parts);
            int shift = b.u8(at + 3 + 2 * parts) & 15;
            short[] out = decode(new Bits(b.data(), at - 2 + length, end, true), used, wide, high, bits - shift, predictor, restart);
            if (shift > 0) for (int i = 0; i < out.length; i++) out[i] <<= shift;
            return new LosslessJpeg(wide, high, parts, out);
        }
    }

    static LosslessJpeg read(byte[] data, int start, int end) throws IOException {
        Tiff.Bytes b = new Tiff.Bytes(data, false);
        if (b.u16(start) != 0xFFD8) throw new IOException(DAMAGED);
        Head head = new Head();
        int at = start + 2;
        while (at < end) {
            int marker = b.u16(at);
            int length = b.u16(at + 2);
            switch (marker) {
                case 0xFFC3 -> head.size(b, at + 4);
                case 0xFFC4 -> head.tables(b, at + 4, at + 2 + length);
                case 0xFFDD -> head.restart = b.u16(at + 4);
                case 0xFFDA -> {
                    return head.values(b, at + 4, length, end);
                }
                default -> {
                    if (marker >> 8 != 0xFF) throw new IOException(DAMAGED);
                }
            }
            at += 2 + length;
        }
        throw new IOException(DAMAGED);
    }

    private static short[] decode(Bits in, Codes[] codes, int wide, int high, int bits, int predictor, int restart) throws IOException {
        int parts = codes.length;
        int row = wide * parts;
        short[] out = new short[row * high];
        boolean fresh = true;
        int k = 0;
        for (int y = 0; y < high; y++) {
            for (int x = 0; x < wide; x++) {
                if (restart > 0 && k > 0 && (y * (long) wide + x) % restart == 0) {
                    in.restart();
                    fresh = true;
                }
                for (int c = 0; c < parts; c++) {
                    int guess;
                    if (fresh) guess = 1 << bits - 1;
                    else if (x == 0) guess = out[k - row] & 0xFFFF;
                    else if (y == 0 || predictor == 1) guess = out[k - parts] & 0xFFFF;
                    else guess = guess(predictor, out[k - parts] & 0xFFFF, out[k - row] & 0xFFFF, out[k - row - parts] & 0xFFFF);
                    out[k++] = (short) (guess + difference(in, codes[c].next(in)));
                }
                fresh = false;
            }
        }
        return out;
    }

    private static int guess(int predictor, int left, int above, int corner) {
        return switch (predictor) {
            case 2 -> above;
            case 3 -> corner;
            case 4 -> left + above - corner;
            case 5 -> left + (above - corner >> 1);
            case 6 -> above + (left - corner >> 1);
            case 7 -> left + above >> 1;
            default -> 0;
        };
    }
}
