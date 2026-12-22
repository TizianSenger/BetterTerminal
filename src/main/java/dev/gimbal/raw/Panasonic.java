package dev.gimbal.raw;

import dev.gimbal.raw.Tiff.Folder;

import java.io.IOException;

/**
 * RW2 von Panasonic und Leica. Die Messwerte liegen in Bloecken zu 0x4000 Bytes, deren Haelften vertauscht sind. In
 * Version 4 (etwa GH4, G85) ist jeder Wert ein Unterschied zum vorigen derselben Farbe, in Version 5 (G9, GH5, S1)
 * stehen sie schlicht gepackt, zehn zu 12 Bit oder neun zu 14 Bit in 16 Bytes.
 */
final class Panasonic {
    private static final int BLOCK = 0x4000;
    /** So weit sind die beiden Haelften eines Blocks gegeneinander verschoben. */
    private static final int SHIFT = 0x2008;

    private Panasonic() {}

    static Shot read(Tiff t) throws IOException {
        Folder f = t.first();
        int w = f.whole(0x02, 0);
        int h = f.whole(0x03, 0);
        Makers.size(w, h);
        int bits = f.whole(0x0a, 12);
        int encoding = f.whole(0x2d, 4);
        int at = f.whole(0x118, 0);
        byte[] data = t.bytes().data();
        if (at <= 0 || at >= data.length) throw new IOException("The file is damaged.");
        short[] values = switch (encoding) {
            case 4 -> version4(data, at, w, h);
            case 5 -> version5(data, at, w, h, bits);
            default -> throw new IOException(Makers.UNSUPPORTED);
        };
        int[] pattern = pattern(f.whole(0x09, 1));
        // Schwarz je Farbe; die Zahl steht in der Datei schon ohne die 15 Stufen Rauschabstand, die die Kamera dazugibt
        double[] perColor = {f.whole(0x1c, 0) + 15, f.whole(0x1d, 0) + 15, f.whole(0x1e, 0) + 15};
        double[] black = new double[4];
        for (int i = 0; i < 4; i++) black[i] = perColor[pattern[i]];
        int white = f.whole(0x0e, (1 << bits) - 1);
        int top = f.whole(0x04, 0);
        int left = f.whole(0x05, 0);
        int bottom = f.whole(0x06, h);
        int right = f.whole(0x07, w);
        int[] crop = {left, top, Math.max(2, right - left), Math.max(2, bottom - top)};
        double g = f.whole(0x25, 0);
        double[] balance = g > 0 && f.whole(0x24, 0) > 0 && f.whole(0x26, 0) > 0
                ? new double[]{f.whole(0x24, 0) / g, 1, f.whole(0x26, 0) / g} : null;
        return new Shot(Sensor.of(w, h, 1, values, pattern, black, Makers.white(values, white), crop), balance,
                Makers.camera(f).matrix(), f.whole(0x112, 1));
    }

    /** Tag 9: 1 RGGB, 2 GRBG, 3 GBRG, 4 BGGR. */
    static int[] pattern(int code) {
        return switch (code) {
            case 2 -> new int[]{1, 0, 2, 1};
            case 3 -> new int[]{1, 2, 0, 1};
            case 4 -> new int[]{2, 1, 1, 0};
            default -> Makers.RGGB.clone();
        };
    }

    /** Liest Block fuer Block in der Reihenfolge, in der die Kamera schrieb: erst der hintere Teil, dann der vordere. */
    static final class Blocks {
        private final byte[] data;
        private int next;
        final byte[] buf = new byte[BLOCK + 1];

        Blocks(byte[] data, int at) {
            this.data = data;
            this.next = at;
        }

        void load() {
            int tail = BLOCK - SHIFT;
            copy(next, buf, SHIFT, tail);
            copy(next + tail, buf, 0, SHIFT);
            next += BLOCK;
        }

        private void copy(int from, byte[] to, int at, int n) {
            int have = Math.max(0, Math.min(n, data.length - from));
            if (have > 0) System.arraycopy(data, from, to, at, have);
            java.util.Arrays.fill(to, at + have, at + n, (byte) 0);
        }
    }

    /** Version 4: Bits ruecklaeufig aus dem Block, je 14 Werte eine Gruppe mit eigener Vorhersage. */
    static short[] version4(byte[] data, int at, int w, int h) {
        short[] out = new short[w * h];
        Blocks b = new Blocks(data, at);
        int[] vbits = {0};
        int[] pred = new int[2];
        int[] nonz = new int[2];
        int sh = 0;
        for (int row = 0; row < h; row++) {
            for (int col = 0; col < w; col++) {
                int i = col % 14;
                if (i == 0) {
                    pred[0] = pred[1] = nonz[0] = nonz[1] = 0;
                }
                if (i % 3 == 2) sh = 4 >> (3 - bits(b, vbits, 2));
                int k = i & 1;
                if (nonz[k] != 0) {
                    int j = bits(b, vbits, 8);
                    if (j != 0) {
                        if ((pred[k] -= 0x80 << sh) < 0 || sh == 4) pred[k] &= ~(-1 << sh);
                        pred[k] += j << sh;
                    }
                } else if ((nonz[k] = bits(b, vbits, 8)) != 0 || i > 11) {
                    pred[k] = nonz[k] << 4 | bits(b, vbits, 4);
                }
                out[row * w + col] = (short) Math.max(0, Math.min(0xFFFF, pred[col & 1]));
            }
        }
        return out;
    }

    private static int bits(Blocks b, int[] vbits, int n) {
        if (vbits[0] == 0) b.load();
        vbits[0] = (vbits[0] - n) & 0x1ffff;
        int at = (vbits[0] >> 3) ^ 0x3ff0;
        int word = (b.buf[at] & 0xFF) | (b.buf[at + 1] & 0xFF) << 8;
        return (word >> (vbits[0] & 7)) & ~(-1 << n);
    }

    /** Version 5: je 16 Bytes zehn Werte zu 12 Bit oder neun zu 14 Bit, die Bloecke wie in Version 4 vertauscht. */
    static short[] version5(byte[] data, int at, int w, int h, int bits) throws IOException {
        int per = bits == 14 ? 9 : 10;
        if (bits != 12 && bits != 14) throw new IOException(Makers.UNSUPPORTED);
        short[] out = new short[w * h];
        Blocks b = new Blocks(data, at);
        int pos = 0;
        b.load();
        byte[] p = new byte[16];
        int[] v = new int[10];
        int blocks = (w + per - 1) / per;
        for (int row = 0; row < h; row++) {
            for (int block = 0; block < blocks; block++) {
                for (int i = 0; i < 16; i++) {
                    if (pos == BLOCK) {
                        b.load();
                        pos = 0;
                    }
                    p[i] = b.buf[pos++];
                }
                if (per == 10) twelve(p, v);
                else fourteen(p, v);
                for (int i = 0; i < per; i++) {
                    int col = block * per + i;
                    if (col < w) out[row * w + col] = (short) v[i];
                }
            }
        }
        return out;
    }

    private static int u(byte[] p, int i) {
        return p[i] & 0xFF;
    }

    private static void twelve(byte[] p, int[] v) {
        for (int k = 0; k < 5; k++) {
            int o = 3 * k;
            v[2 * k] = ((u(p, o + 1) & 0xF) << 8) + u(p, o);
            v[2 * k + 1] = 16 * u(p, o + 2) + (u(p, o + 1) >> 4);
        }
    }

    private static void fourteen(byte[] p, int[] v) {
        v[0] = u(p, 0) + ((u(p, 1) & 0x3F) << 8);
        v[1] = (u(p, 1) >> 6) + 4 * u(p, 2) + ((u(p, 3) & 0xF) << 10);
        v[2] = (u(p, 3) >> 4) + 16 * u(p, 4) + ((u(p, 5) & 3) << 12);
        v[3] = ((u(p, 5) & 0xFC) >> 2) + (u(p, 6) << 6);
        v[4] = u(p, 7) + ((u(p, 8) & 0x3F) << 8);
        v[5] = (u(p, 8) >> 6) + 4 * u(p, 9) + ((u(p, 10) & 0xF) << 10);
        v[6] = (u(p, 10) >> 4) + 16 * u(p, 11) + ((u(p, 12) & 3) << 12);
        v[7] = ((u(p, 12) & 0xFC) >> 2) + (u(p, 13) << 6);
        v[8] = u(p, 14) + ((u(p, 15) & 0x3F) << 8);
    }
}
