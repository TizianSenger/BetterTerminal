package dev.gimbal.raw;

import java.io.IOException;

/**
 * Der Codec CRX von Canon in CR3-Dateien, nachgebaut nach LibRaw (src/decoders/crx.cpp). Gelesen wird die
 * verlustfreie Form ohne Wavelet-Stufen, wie sie Kameras als "RAW" schreiben; "C-RAW" mit Wavelets nicht.
 *
 * <p>Das Bild steht in vier Ebenen (R, G, G, B), jede halb so breit und hoch wie der Sensor, in Kacheln. Jede Zeile
 * ist adaptiv Golomb-Rice-kodiert: ein Fehler zur Vorhersage aus der Zeile darueber, dazu Laeufe gleicher Werte.
 */
final class Crx {
    private static final int[] JS = {1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 8, 8, 8, 8, 0x10, 0x10, 0x20, 0x20, 0x40, 0x40,
            0x80, 0x80, 0x100, 0x200, 0x400, 0x800, 0x1000, 0x2000, 0x4000, 0x8000};
    private static final int[] J = {0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 9, 10, 11, 12, 13, 14, 15};

    private Crx() {}

    /** Der Kopf aus dem Kasten CMP1 einer Spur. */
    record Header(int version, int width, int height, int tileWidth, int tileHeight, int bits, int planes, int cfa,
                  int encoding, int levels, int headerSize) {
        static Header of(byte[] d, int at) {
            return new Header(u16(d, at + 4), s32(d, at + 8), s32(d, at + 12), s32(d, at + 16), s32(d, at + 20), d[at + 24] & 0xFF,
                    (d[at + 25] & 0xFF) >> 4, d[at + 25] & 0xF, (d[at + 26] & 0xFF) >> 4, d[at + 26] & 0xF, s32(d, at + 28));
        }

        /** Nur verlustfrei mit vier Ebenen: so schreiben Kameras "RAW". */
        boolean readable() {
            return (version == 0x100 || version == 0x200) && planes == 4 && levels <= 3 && encoding == 0 && bits > 8 && bits <= 14
                    && cfa <= 3 && headerSize > 0 && tileWidth <= width && tileHeight <= height && width % 2 == 0 && height % 2 == 0;
        }
    }

    static int u16(byte[] d, int at) {
        return (d[at] & 0xFF) << 8 | d[at + 1] & 0xFF;
    }

    static int s32(byte[] d, int at) {
        return (d[at] & 0xFF) << 24 | (d[at + 1] & 0xFF) << 16 | (d[at + 2] & 0xFF) << 8 | d[at + 3] & 0xFF;
    }

    // ---------------------------------------------------------------- Bitstrom

    /** Bits von vorn nach hinten, wortweise in Big Endian. bitData haelt die naechsten Bits linksbuendig. */
    static final class Bits {
        private final byte[] d;
        private int pos;
        private final int end;
        private int bitData;
        private int bitsLeft;

        Bits(byte[] d, long from, long size) throws IOException {
            if (from < 0 || size < 0 || from + size > d.length) throw new IOException("The file is damaged.");
            this.d = d;
            this.pos = (int) from;
            this.end = (int) (from + size);
        }

        private static int highest(long v) {
            return 63 - Long.numberOfLeadingZeros(v);
        }

        /** Laenge eines Laufs von Nullen bis zur naechsten Eins; die Eins wird mitgelesen. */
        int zeros() {
            if (bitData != 0) {
                int nz = highest(bitData & 0xFFFFFFFFL);
                int result = 31 - nz;
                bitData = (int) ((bitData & 0xFFFFFFFFL) << (32 - nz));
                bitsLeft -= 32 - nz;
                return result;
            }
            int left = bitsLeft;
            long next = 0;
            while (true) {
                while (pos + 4 <= end) {
                    next = (d[pos] & 0xFFL) << 24 | (d[pos + 1] & 0xFFL) << 16 | (d[pos + 2] & 0xFFL) << 8 | d[pos + 3] & 0xFFL;
                    pos += 4;
                    if (next != 0) {
                        int nz = highest(next);
                        bitData = (int) ((next << (32 - nz)) & 0xFFFFFFFFL);
                        bitsLeft = nz;
                        return left + 31 - nz;
                    }
                    left += 32;
                }
                if (pos >= end) break;
                next = d[pos++] & 0xFFL;
                if (next != 0) break;
                left += 8;
            }
            int nz = highest(Math.max(1, next));
            bitData = (int) ((next << (32 - nz)) & 0xFFFFFFFFL);
            bitsLeft = nz;
            return left + 7 - nz;
        }

        int bits(int bits) {
            int left = bitsLeft;
            int data = bitData;
            if (left < bits) {
                if (pos + 4 <= end) {
                    int word = (d[pos] & 0xFF) << 24 | (d[pos + 1] & 0xFF) << 16 | (d[pos + 2] & 0xFF) << 8 | d[pos + 3] & 0xFF;
                    pos += 4;
                    bitsLeft = 32 - (bits - left);
                    int result = ((word >>> left) | data) >>> (32 - bits);
                    bitData = word << (bits - left);
                    return result;
                }
                do {
                    if (pos >= end) break;
                    left += 8;
                    data |= (d[pos++] & 0xFF) << (32 - left);
                } while (left < bits);
            }
            int result = data >>> (32 - bits);
            bitData = bits == 32 ? 0 : data << bits;
            bitsLeft = left - bits;
            return result;
        }
    }

    // ---------------------------------------------------------------- Eine Ebene einer Kachel, Zeile fuer Zeile

    /** Zustand beim Lesen der Zeilen eines Teilbands; b0 und b1 zeigen in data auf die vorige und die neue Zeile. */
    static final class Band {
        final Bits in;
        final int width;
        final int height;
        final boolean partial;
        final int roundedMask;
        int roundedBits;
        int line;
        final int[] data;
        final int[] noRef;
        int b0;
        int b1;
        int b2;
        int s;
        int k;

        Band(Bits in, int width, int height, boolean partial, int roundedMask) {
            this.in = in;
            this.width = width;
            this.height = height;
            this.partial = partial;
            this.roundedMask = roundedMask;
            data = new int[2 * width + 4];
            noRef = partial ? null : new int[width + 2];
        }

        /** Liest die naechste Zeile nach out. */
        void next(int[] out) throws IOException {
            if (line >= height) throw new IOException("The file is damaged.");
            int length = width + 2;
            if (line == 0) {
                s = 0;
                k = 0;
                b0 = 0;
                b1 = length;
                b2 = 0;
                int first = b1 + 1;
                if (partial && roundedMask <= 0) {
                    topLine();
                } else if (partial) {
                    roundedBits = 1;
                    if ((roundedMask & ~1) != 0) while (roundedMask >> roundedBits != 0) roundedBits++;
                    topLineRounded();
                } else {
                    topLineNoRef();
                }
                System.arraycopy(data, first, out, 0, width);
            } else {
                if ((line & 1) != 0) {
                    b1 = 0;
                    b0 = length;
                } else {
                    b0 = 0;
                    b1 = length;
                }
                b2 = 0;
                int first = b1 + 1;
                if (!partial) lineNoRef();
                else if (roundedMask <= 0) line();
                else lineRounded();
                System.arraycopy(data, first, out, 0, width);
            }
            line++;
        }

        private int code() {
            int bitCode = in.zeros();
            if (bitCode >= 41) bitCode = in.bits(21);
            else if (k != 0) bitCode = in.bits(k) | bitCode << k;
            return bitCode;
        }

        static int signedOf(int bitCode) {
            return signed(bitCode);
        }

        static int predictKOf(int prevK, int bitCode, int max) {
            return predictK(prevK, bitCode, max);
        }

        private static int signed(int bitCode) {
            return -(bitCode & 1) ^ (bitCode >>> 1);
        }

        private static int predictK(int prevK, int bitCode, int max) {
            int k = prevK - (Integer.compareUnsigned(bitCode, 1 << prevK >> 1) < 0 ? 1 : 0)
                    + (Integer.compareUnsigned(bitCode >>> prevK, 2) > 0 ? 1 : 0) + (Integer.compareUnsigned(bitCode >>> prevK, 5) > 0 ? 1 : 0);
            return max == 0 || k < max ? k : max;
        }

        /** Laenge eines Laufs gleicher Werte; length ist, was in der Zeile noch fehlt. -1 = kaputt. */
        private int run(int length) {
            int n = 0;
            if (in.bits(1) != 0) {
                n = 1;
                while (in.bits(1) != 0) {
                    n += JS[s];
                    if (n > length) {
                        n = length;
                        break;
                    }
                    if (s < 31) s++;
                    if (n == length) break;
                }
                if (n < length) {
                    if (J[s] != 0) n += in.bits(J[s]);
                    if (s > 0) s--;
                    if (n > length) return -1;
                }
            }
            return n;
        }

        private void topLine() throws IOException {
            data[b1] = 0;
            int length = width;
            for (; length > 1; --length) {
                if (data[b1] != 0) {
                    data[b1 + 1] = data[b1];
                } else {
                    int n = run(length);
                    if (n < 0) throw new IOException("The file is damaged.");
                    if (n > 0) {
                        length -= n;
                        while (n-- > 0) {
                            data[b1 + 1] = data[b1];
                            b1++;
                        }
                        if (length <= 0) break;
                    }
                    data[b1 + 1] = 0;
                }
                int bitCode = code();
                data[b1 + 1] += signed(bitCode);
                k = predictK(k, bitCode, 15);
                b1++;
            }
            if (length == 1) {
                data[b1 + 1] = data[b1];
                int bitCode = code();
                data[b1 + 1] += signed(bitCode);
                k = predictK(k, bitCode, 15);
                b1++;
            }
            data[b1 + 1] = data[b1] + 1;
        }

        private void topLineRounded() throws IOException {
            data[b1] = 0;
            int length = width;
            for (; length > 1; --length) {
                if (Math.abs(data[b1]) > roundedMask) {
                    data[b1 + 1] = data[b1];
                } else {
                    int n = run(length);
                    if (n < 0) throw new IOException("The file is damaged.");
                    length -= n;
                    while (n-- > 0) {
                        data[b1 + 1] = data[b1];
                        b1++;
                    }
                    if (length <= 0) break;
                    data[b1 + 1] = 0;
                }
                int bitCode = code();
                int v = signed(bitCode);
                data[b1 + 1] += roundedMask * 2 * v + (v >> 31);
                k = predictK(k, bitCode, 15);
                b1++;
            }
            if (length == 1) {
                int bitCode = code();
                int v = signed(bitCode);
                data[b1 + 1] += roundedMask * 2 * v + (v >> 31);
                k = predictK(k, bitCode, 15);
                b1++;
            }
            data[b1 + 1] = data[b1] + 1;
        }

        private void topLineNoRef() throws IOException {
            data[b0] = 0;
            data[b1] = 0;
            int length = width;
            for (; length > 1; --length) {
                if (data[b1] != 0) {
                    int bitCode = code();
                    data[b1 + 1] = signed(bitCode);
                    k = predictK(k, bitCode, 15);
                } else {
                    int n = run(length);
                    if (n < 0) throw new IOException("The file is damaged.");
                    length -= n;
                    while (n-- > 0) {
                        noRef[b2] = 0;
                        data[b1 + 1] = 0;
                        b1++;
                        b2++;
                    }
                    if (length <= 0) break;
                    int bitCode = code();
                    data[b1 + 1] = signed(bitCode + 1);
                    k = predictK(k, bitCode, 15);
                }
                noRef[b2] = k;
                b2++;
                b1++;
            }
            if (length == 1) {
                int bitCode = code();
                data[b1 + 1] = signed(bitCode);
                k = predictK(k, bitCode, 15);
                noRef[b2] = k;
                b1++;
            }
            data[b1 + 1] = 0;
        }

        /** Ein Fehlerwert zur Vorhersage aus links, oben und dem Verlauf; wie crxDecodeSymbolL1. */
        private void symbol(boolean median, boolean notEnd) {
            if (median) {
                int delta = data[b0 + 1] - data[b0];
                int left = data[b1];
                int top = data[b0 + 1];
                int[] symb = {delta + left, delta + left, left, top};
                data[b1 + 1] = symb[((data[b0] < data[b1] ? 1 : 0) ^ (delta < 0 ? 1 : 0)) << 1 | ((data[b1] < data[b0 + 1] ? 1 : 0) ^ (delta < 0 ? 1 : 0))];
            } else {
                data[b1 + 1] = data[b0 + 1];
            }
            int bitCode = code();
            data[b1 + 1] += signed(bitCode);
            if (notEnd) {
                int nextDelta = (data[b0 + 2] - data[b0 + 1]) << 1;
                bitCode = (bitCode + Math.abs(nextDelta)) >>> 1;
                b0++;
            }
            k = predictK(k, bitCode, 15);
            b1++;
        }

        private void line() throws IOException {
            int length = width;
            data[b1] = data[b0 + 1];
            for (; length > 1; --length) {
                if (data[b1] != data[b0 + 1] || data[b1] != data[b0 + 2]) {
                    symbol(true, true);
                } else {
                    int n = run(length);
                    if (n < 0) throw new IOException("The file is damaged.");
                    if (n > 0) {
                        length -= n;
                        b0 += n;
                        while (n-- > 0) {
                            data[b1 + 1] = data[b1];
                            b1++;
                        }
                    }
                    if (length > 0) symbol(false, length > 1);
                }
            }
            if (length == 1) symbol(true, false);
            data[b1 + 1] = data[b1] + 1;
        }

        private void symbolRounded(boolean doSym, boolean doCode) {
            int sym = data[b0 + 1];
            if (doSym) {
                int deltaH = data[b0 + 1] - data[b0];
                int[] symb = {deltaH + data[b1], deltaH + data[b1], data[b1], data[b0 + 1]};
                sym = symb[((data[b0] < data[b1] ? 1 : 0) ^ (deltaH < 0 ? 1 : 0)) << 1 | ((data[b1] < data[b0 + 1] ? 1 : 0) ^ (deltaH < 0 ? 1 : 0))];
            }
            int bitCode = code();
            int c = signed(bitCode);
            data[b1 + 1] = roundedMask * 2 * c + (c >> 31) + sym;
            if (doCode) {
                if (data[b0 + 2] > data[b0 + 1]) c = (data[b0 + 2] - data[b0 + 1] + roundedMask - 1) >> roundedBits;
                else c = -((data[b0 + 1] - data[b0 + 2] + roundedMask) >> roundedBits);
                k = predictK(k, (bitCode + 2 * Math.abs(c)) >>> 1, 15);
            } else {
                k = predictK(k, bitCode, 15);
            }
            b1++;
        }

        private void lineRounded() throws IOException {
            boolean reached = false;
            data[b0] = data[b0 + 1];
            data[b1] = data[b0 + 1];
            int length = width;
            for (; length > 1; --length) {
                if (Math.abs(data[b0 + 2] - data[b0 + 1]) > roundedMask) {
                    symbolRounded(true, true);
                    b0++;
                    reached = true;
                } else if (reached || Math.abs(data[b0] - data[b1]) > roundedMask) {
                    symbolRounded(true, true);
                    b0++;
                    reached = false;
                } else {
                    int n = run(length);
                    if (n < 0) throw new IOException("The file is damaged.");
                    length -= n;
                    b0 += n;
                    while (n-- > 0) {
                        data[b1 + 1] = data[b1];
                        b1++;
                    }
                    if (length > 1) {
                        symbolRounded(false, true);
                        b0++;
                        reached = Math.abs(data[b0 + 1] - data[b0]) > roundedMask;
                    } else if (length == 1) {
                        symbolRounded(false, false);
                    }
                }
            }
            if (length == 1) symbolRounded(true, false);
            data[b1 + 1] = data[b1] + 1;
        }

        private void lineNoRef() throws IOException {
            int i = 0;
            for (; i < width - 1; i++) {
                if ((data[b0 + i + 2] | data[b0 + i + 1] | data[b1 + i]) != 0) {
                    int bitCode = code();
                    data[b1 + i + 1] = signed(bitCode);
                    k = predictK(k, bitCode, 0);
                    if (noRef[i + 1] - k <= 1) {
                        if (k >= 15) k = 15;
                    } else {
                        k++;
                    }
                } else {
                    int n = 0;
                    if (in.bits(1) != 0) {
                        n = 1;
                        if (i != width - 1) {
                            while (in.bits(1) != 0) {
                                n += JS[s];
                                if (i + n > width) {
                                    n = width - i;
                                    break;
                                }
                                if (s < 31) s++;
                                if (i + n == width) break;
                            }
                            if (i + n < width) {
                                if (J[s] != 0) n += in.bits(J[s]);
                                if (s > 0) s--;
                            }
                            if (i + n > width) throw new IOException("The file is damaged.");
                        }
                    }
                    if (n > 0) {
                        java.util.Arrays.fill(data, b1 + i + 1, b1 + i + 1 + n, 0);
                        java.util.Arrays.fill(noRef, i, i + n, 0);
                        i += n;
                    }
                    if (i >= width - 1) {
                        if (i == width - 1) {
                            int bitCode = code();
                            data[b1 + i + 1] = signed(bitCode + 1);
                            k = predictK(k, bitCode, 15);
                            noRef[i] = k;
                        }
                        continue;
                    }
                    int bitCode = code();
                    data[b1 + i + 1] = signed(bitCode + 1);
                    k = predictK(k, bitCode, 0);
                    if (noRef[i + 1] - k <= 1) {
                        if (k >= 15) k = 15;
                    } else {
                        k++;
                    }
                }
                noRef[i] = k;
            }
            if (i == width - 1) {
                int bitCode = code();
                data[b1 + i + 1] = signed(bitCode);
                k = predictK(k, bitCode, 15);
                noRef[i] = k;
            }
        }
    }

    // ---------------------------------------------------------------- Teilbaender, Kacheln und Wavelets

    private static final int[] EX_COEF = {1, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 1, 0, 0, 0,
            0, 1, 0, 0, 0, 0, 0, 1, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 1, 1, 1, 0, 0, 1, 0, 1, 0,
            0, 0, 1, 2, 2, 1, 0, 0, 1, 1, 1, 1, 0, 0, 1, 1, 1, 1, 0, 0, 1, 0, 1, 0, 0, 0, 1, 2, 2,
            1, 0, 0, 1, 1, 1, 1, 0, 0, 1, 1, 1, 1, 1, 1, 1, 0, 1, 0, 1, 0, 1, 2, 2, 2, 2, 1, 1, 1,
            1, 2, 2, 1, 1, 1, 1, 2, 2, 1, 1, 0, 1, 1, 1, 1, 1, 2, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1};
    private static final int[] Q_STEP = {0x28, 0x2D, 0x33, 0x39, 0x40, 0x48, 0, 0};
    private static final int RIGHT = 1;
    private static final int LEFT = 2;
    private static final int BOTTOM = 4;
    private static final int TOP = 8;

    /** Ein Teilband einer Ebene in einer Kachel. */
    private static final class Sub {
        int width;
        int height;
        long size;
        long offset;
        boolean partial;
        int qParam = 4;
        int kParam;
        int qStepBase;
        int qStepMult;
        int rowStart;
        int rowEnd;
        int colStart;
        int colEnd;
        int levelShift;
        Band param;
        int[] buf;
    }

    /** Eine Ebene einer Kachel: ihre Teilbaender in der Reihenfolge der Datei. */
    private static final class Comp {
        long size;
        long offset;
        boolean partial;
        int rounded;
        Sub[] subs;
    }

    private static final class Tile {
        int flag;
        int width;
        int height;
        long offset;
        long qpSize;
        long extra;
        Comp[] comps = new Comp[4];
        QStep[] qStep;
    }

    /** Quantisierung je Stelle; maxIndex wie in LibRaw, das notfalls bis kurz vor das Ende der ganzen Tabelle greift. */
    private record QStep(int[] table, int start, int width, int maxIndex) {}

    /** Eine Stufe der inversen Wavelet-Transformation, wie CrxWaveletTransform. */
    private static final class Wave {
        int[] s0;
        int[] s1;
        int[] s2;
        int[] s3;
        final int[][] lineBuf = new int[8][];
        int curLine;
        int curH;
        int tap;
        int height;
        int width;
    }

    private static void subIdx(Header h, Sub b, int level, int colStart, int widthEx, int rowStart, int heightEx) {
        if (h.version() == 0x200) {
            b.rowStart = rowStart;
            b.rowEnd = heightEx;
            b.colStart = colStart;
            b.colEnd = widthEx;
            b.levelShift = 3 - level;
        }
    }

    /** Breite und Hoehe jedes Teilbands, wie crxProcessSubbands. */
    private static void processSubbands(Header h, Tile t, Comp c, int levels) {
        int bandIdx = c.subs.length - 1;
        int bandHeight = t.height;
        int bandWidth = t.width;
        int widthEx = 0;
        int heightEx = 0;
        if (levels > 0) {
            int row = 0x30 * (levels - 1) + 6 * (t.width & 7);
            int col = 0x30 * (levels - 1) + 6 * (t.height & 7);
            for (int level = 0; level < levels; level++) {
                int widthOdd = bandWidth & 1;
                int heightOdd = bandHeight & 1;
                bandWidth = (widthOdd + bandWidth) >> 1;
                bandHeight = (heightOdd + bandHeight) >> 1;
                int w0 = 0, w1 = 0, h0 = 0, h1 = 0, colStart = 0, rowStart = 0;
                if ((t.flag & RIGHT) != 0) {
                    w0 = EX_COEF[row + 2 * level];
                    w1 = EX_COEF[row + 2 * level + 1];
                }
                if ((t.flag & LEFT) != 0) {
                    w0++;
                    colStart = 1;
                }
                if ((t.flag & BOTTOM) != 0) {
                    h0 = EX_COEF[col + 2 * level];
                    h1 = EX_COEF[col + 2 * level + 1];
                }
                if ((t.flag & TOP) != 0) {
                    h0++;
                    rowStart = 1;
                }
                Sub b = c.subs[bandIdx];
                b.width = bandWidth + w0 - widthOdd;
                b.height = bandHeight + h0 - heightOdd;
                subIdx(h, b, level + 1, colStart, w0 - colStart, rowStart, h0 - rowStart);
                b = c.subs[bandIdx - 1];
                b.width = bandWidth + w1;
                b.height = bandHeight + h0 - heightOdd;
                subIdx(h, b, level + 1, 0, w1, rowStart, h0 - rowStart);
                b = c.subs[bandIdx - 2];
                b.width = bandWidth + w0 - widthOdd;
                b.height = bandHeight + h1;
                subIdx(h, b, level + 1, colStart, w0 - colStart, 0, h1);
                bandIdx -= 3;
            }
            if ((t.flag & RIGHT) != 0) widthEx = EX_COEF[row + 2 * levels - 1];
            if ((t.flag & BOTTOM) != 0) heightEx = EX_COEF[col + 2 * levels - 1];
        }
        Sub b = c.subs[bandIdx];
        b.width = widthEx + bandWidth;
        b.height = heightEx + bandHeight;
        if (levels > 0) subIdx(h, b, levels, 0, widthEx, 0, heightEx);
    }

    private static int qStepValue(int q) {
        if (q / 6 >= 6) return Q_STEP[q % 6] << ((q / 6 - 6) & 0x1F);
        return Q_STEP[Math.max(0, q % 6)] >> (6 - q / 6);
    }

    /** Die Quantisierung je Stelle aus den QP-Daten einer Kachel, wie crxReadImageHeaders und crxMakeQStep. */
    private static QStep[] qSteps(byte[] d, long from, long size, Tile t, int levels) throws IOException {
        Bits in = new Bits(d, from, size);
        int qpWidth = (t.width >> 3) + ((t.width & 7) != 0 ? 1 : 0);
        int qpHeight = (t.height >> 1) + (t.height & 1);
        int[] qp = new int[qpHeight * qpWidth];
        int[] lines = new int[2 * (qpWidth + 2)];
        int[] k = {0};
        int cur = 0;
        for (int r = 0; r < qpHeight; r++) {
            int l0 = (r & 1) != 0 ? qpWidth + 2 : 0;
            int l1 = (r & 1) != 0 ? 0 : qpWidth + 2;
            if (r > 0) golombNormal(in, qpWidth, lines, l0, l1, k);
            else golombTop(in, qpWidth, lines, l1, k);
            for (int c = 0; c < qpWidth; c++) qp[cur++] = lines[l1 + c + 1] + 4;
        }
        int qpHeight4 = (t.height >> 2) + ((t.height & 3) != 0 ? 1 : 0);
        int qpHeight8 = (t.height >> 3) + ((t.height & 7) != 0 ? 1 : 0);
        int total = qpHeight + (levels > 1 ? qpHeight4 : 0) + (levels > 2 ? qpHeight8 : 0);
        int[] table = new int[total * qpWidth + 4];
        int words = total * qpWidth + 2;
        QStep[] out = new QStep[levels];
        int at = 0;
        int n = 0;
        if (levels == 3) {
            out[n++] = new QStep(table, at, qpWidth, words - at);
            for (int r = 0; r < qpHeight8; r++) {
                int r0 = qpWidth * Math.min(4 * r, qpHeight - 1);
                int r1 = qpWidth * Math.min(4 * r + 1, qpHeight - 1);
                int r2 = qpWidth * Math.min(4 * r + 2, qpHeight - 1);
                int r3 = qpWidth * Math.min(4 * r + 3, qpHeight - 1);
                for (int c = 0; c < qpWidth; c++) {
                    int q = qp[r0++] + qp[r1++] + qp[r2++] + qp[r3++];
                    q = ((q < 0 ? 3 : 0) + q) >> 2;
                    table[at++] = qStepValue(q);
                }
            }
        }
        if (levels >= 2) {
            out[n++] = new QStep(table, at, qpWidth, words - at);
            for (int r = 0; r < qpHeight4; r++) {
                int r0 = qpWidth * Math.min(2 * r, qpHeight - 1);
                int r1 = qpWidth * Math.min(2 * r + 1, qpHeight - 1);
                for (int c = 0; c < qpWidth; c++) table[at++] = qStepValue((qp[r0++] + qp[r1++]) / 2);
            }
        }
        out[n] = new QStep(table, at, qpWidth, words - at);
        for (int q : qp) table[at++] = qStepValue(q);
        return out;
    }

    private static int readQP(Bits in, int k) {
        int qp = in.zeros();
        if (qp >= 23) qp = in.bits(8);
        else if (k != 0) qp = in.bits(k) | qp << k;
        return qp;
    }

    private static void golombTop(Bits in, int width, int[] b, int at, int[] k) {
        b[at] = 0;
        while (width-- > 0) {
            b[at + 1] = b[at];
            int qp = readQP(in, k[0]);
            b[at + 1] += Band.signedOf(qp);
            k[0] = Band.predictKOf(k[0], qp, 7);
            at++;
        }
        b[at + 1] = b[at] + 1;
    }

    private static void golombNormal(Bits in, int width, int[] b, int l0, int l1, int[] k) {
        b[l1] = b[l0 + 1];
        int deltaH = b[l0 + 1] - b[l0];
        while (width-- > 0) {
            int left = b[l1];
            int top = b[l0 + 1];
            int deltaV = b[l0] - b[l1];
            int[] symb = {left + deltaH, left + deltaH, left, top};
            b[l1 + 1] = symb[((deltaV < 0 ? 1 : 0) ^ (deltaH < 0 ? 1 : 0)) << 1 | ((left < top ? 1 : 0) ^ (deltaH < 0 ? 1 : 0))];
            int qp = readQP(in, k[0]);
            b[l1 + 1] += Band.signedOf(qp);
            if (width > 0) {
                deltaH = b[l0 + 2] - b[l0 + 1];
                k[0] = Band.predictKOf(k[0], (qp + 2 * Math.abs(deltaH)) >>> 1, 7);
                l0++;
            } else {
                k[0] = Band.predictKOf(k[0], qp, 7);
            }
            l1++;
        }
        b[l1 + 1] = b[l1] + 1;
    }

    private static int subbandRow(Sub b, int row) {
        // wie getSubbandRow in LibRaw, auch mit rowEnd in der Mitte
        return row < b.rowStart ? 0 : row < b.height - b.rowEnd ? row - b.rowEnd : b.height - b.rowEnd - b.rowStart - 1;
    }

    /** Eine Zeile eines Teilbands lesen und zurueckrechnen, wie crxDecodeLineWithIQuantization. */
    private static void quantizedLine(Sub b, QStep q) throws IOException {
        if (b.size == 0) {
            java.util.Arrays.fill(b.buf, 0);
            return;
        }
        if (b.partial && q == null) {
            int bitCode = b.param.in.zeros();
            if (bitCode >= 23) bitCode = b.param.in.bits(8);
            else if (b.kParam != 0) bitCode = b.param.in.bits(b.kParam) | bitCode << b.kParam;
            b.qParam += Band.signedOf(bitCode);
            b.kParam = Band.predictKOf(b.kParam, bitCode, 0);
            if (b.kParam > 7) throw new IOException("The file is damaged.");
        }
        b.param.next(b.buf);
        if (b.width <= 0) return;
        int[] buf = b.buf;
        if (q != null) {
            long base = (long) q.width() * subbandRow(b, b.param.line - 1);
            for (int i = 0; i < b.colStart; i++) buf[i] *= quant(b, q, base);
            for (int i = b.colStart; i < b.width - b.colEnd; i++) buf[i] *= quant(b, q, base + ((i - b.colStart) >> b.levelShift));
            int last = (b.width - b.colEnd - b.colStart - 1) >> b.levelShift;
            for (int i = b.width - b.colEnd; i < b.width; i++) buf[i] *= quant(b, q, base + last);
        } else {
            int scale = Q_STEP[Math.max(0, b.qParam % 6)] >> (6 - b.qParam / 6);
            if (b.qParam / 6 >= 6) scale = Q_STEP[b.qParam % 6] * (1 << (b.qParam / 6 + 26));
            if (scale != 1) for (int i = 0; i < b.width; i++) buf[i] *= scale;
        }
    }

    private static int quant(Sub b, QStep q, long index) {
        long i = index < 0 ? 0 : Math.min(index, q.maxIndex());
        int v = b.qStepBase + (int) (((q.table()[q.start() + (int) i] & 0xFFFFFFFFL) * b.qStepMult) >> 3);
        return Math.max(1, Math.min(0x168000, v));
    }

    /** Die Ebene einer Kachel mit ihren Wavelet-Stufen. */
    private static final class Planes {
        final Comp comp;
        final int flag;
        final Wave[] waves;
        final QStep[] q;

        Planes(Comp comp, int flag, Tile t, int levels, QStep[] q) {
            this.comp = comp;
            this.flag = flag;
            this.q = q;
            waves = new Wave[levels];
            for (int level = 0; level < levels; level++) {
                Wave w = new Wave();
                int band = 3 * level + 1;
                int width;
                if (level >= levels - 1) {
                    w.height = t.height;
                    width = t.width;
                } else {
                    w.height = comp.subs[band + 3].height;
                    width = comp.subs[band + 4].width;
                }
                w.width = width;
                for (int i = 0; i < 8; i++) w.lineBuf[i] = new int[width + 2];
                w.s1 = comp.subs[band].buf;
                w.s2 = comp.subs[band + 1].buf;
                w.s3 = comp.subs[band + 2].buf;
                waves[level] = w;
            }
            if (levels > 0) waves[0].s0 = comp.subs[0].buf;
        }

        private QStep q(int level) {
            return q == null ? null : q[level];
        }

        int[] getLine(int level) {
            Wave w = waves[level];
            int[] r = w.lineBuf[(w.tap - w.curH + 5) % 5 + 3];
            w.curH--;
            return r;
        }

        void decode(int level) throws IOException {
            Wave w = waves[level];
            if (w.curH != 0) return;
            int s = 3 * level;
            QStep ql = q(level);
            if (w.height - 3 <= w.curLine && (flag & BOTTOM) == 0) {
                if ((w.height & 1) != 0) {
                    if (level > 0) decode(level - 1);
                    else quantizedLine(comp.subs[s], ql);
                    quantizedLine(comp.subs[s + 1], ql);
                }
            } else {
                if (level > 0) decode(level - 1);
                else quantizedLine(comp.subs[s], ql);
                quantizedLine(comp.subs[s + 1], ql);
                quantizedLine(comp.subs[s + 2], ql);
                quantizedLine(comp.subs[s + 3], ql);
            }
        }

        /** Eine Zeile aus L- und H-Band waagerecht zusammensetzen, wie der L-Teil in crxIdwt53FilterTransform. */
        private void horizontal(int[] out, int[] b0, int[] b1, int width) {
            int o = 0, i0 = 0, i1 = 0;
            if (width <= 1) {
                out[0] = b0[0];
                return;
            }
            if ((flag & LEFT) != 0) {
                out[0] = b0[0] - ((b1[0] + b1[1] + 2) >> 2);
                i1++;
            } else {
                out[0] = b0[0] - ((b1[0] + 1) >> 1);
            }
            i0++;
            for (int i = 0; i < width - 3; i += 2) {
                int delta = b0[i0] - ((b1[i1] + b1[i1 + 1] + 2) >> 2);
                out[o + 1] = b1[i1] + ((out[o] + delta) >> 1);
                out[o + 2] = delta;
                i0++;
                i1++;
                o += 2;
            }
            if ((flag & RIGHT) != 0) {
                int delta = b0[i0] - ((b1[i1] + b1[i1 + 1] + 2) >> 2);
                out[o + 1] = b1[i1] + ((out[o] + delta) >> 1);
                if ((width & 1) != 0) out[o + 2] = delta;
            } else if ((width & 1) != 0) {
                int delta = b0[i0] - ((b1[i1] + 1) >> 1);
                out[o + 1] = b1[i1] + ((out[o] + delta) >> 1);
                out[o + 2] = delta;
            } else {
                out[o + 1] = b1[i1] + out[o];
            }
        }

        void transform(int level) throws IOException {
            Wave w = waves[level];
            if (w.curH != 0) return;
            if (w.curLine >= w.height - 3) {
                if ((flag & BOTTOM) == 0) {
                    if ((w.height & 1) != 0) {
                        if (level > 0) {
                            if (waves[level - 1].curH == 0) transform(level - 1);
                            w.s0 = getLine(level - 1);
                        }
                        int[] h0 = w.lineBuf[w.tap + 3];
                        int[] h1 = w.lineBuf[(w.tap + 1) % 5 + 3];
                        int[] h2 = w.lineBuf[(w.tap + 2) % 5 + 3];
                        int[] l0 = w.lineBuf[0];
                        int[] l1 = w.lineBuf[1];
                        w.lineBuf[1] = w.lineBuf[2];
                        w.lineBuf[2] = l1;
                        horizontal(l0, w.s0, w.s1, w.width);
                        l0 = w.lineBuf[0];
                        l1 = w.lineBuf[1];
                        for (int i = 0; i < w.width; i++) {
                            int delta = l0[i] - ((l1[i] + 1) >> 1);
                            h1[i] = l1[i] + ((delta + h0[i]) >> 1);
                            h2[i] = delta;
                        }
                        w.curH += 3;
                        w.curLine += 3;
                        w.tap = (w.tap + 3) % 5;
                    } else {
                        int[] l2 = w.lineBuf[2];
                        int[] h0 = w.lineBuf[w.tap + 3];
                        int[] h1 = w.lineBuf[(w.tap + 1) % 5 + 3];
                        // wie in LibRaw: beide auf die dritte Zeile
                        w.lineBuf[1] = l2;
                        w.lineBuf[2] = w.lineBuf[1];
                        for (int i = 0; i < w.width; i++) h1[i] = h0[i] + l2[i];
                        w.curH += 2;
                        w.curLine += 2;
                        w.tap = (w.tap + 2) % 5;
                    }
                }
                return;
            }
            if (level > 0) {
                if (waves[level - 1].curH == 0) transform(level - 1);
                w.s0 = getLine(level - 1);
            }
            int[] l0 = w.lineBuf[0];
            int[] l1 = w.lineBuf[1];
            int[] h0 = w.lineBuf[w.tap + 3];
            int[] h1 = w.lineBuf[(w.tap + 1) % 5 + 3];
            int[] h2 = w.lineBuf[(w.tap + 2) % 5 + 3];
            w.lineBuf[1] = w.lineBuf[2];
            w.lineBuf[2] = l1;
            if (w.width <= 1) {
                l0[0] = w.s0[0];
                l1[0] = w.s2[0];
            } else {
                horizontal(l0, w.s0, w.s1, w.width);
                horizontal(l1, w.s2, w.s3, w.width);
            }
            l0 = w.lineBuf[0];
            l1 = w.lineBuf[1];
            int[] l2 = w.lineBuf[2];
            for (int i = 0; i < w.width; i++) {
                int delta = l0[i] - ((l2[i] + l1[i] + 2) >> 2);
                h1[i] = l1[i] + ((delta + h0[i]) >> 1);
                h2[i] = delta;
            }
            if (w.curLine >= w.height - 3 && (w.height & 1) != 0) {
                w.curH += 3;
                w.curLine += 3;
                w.tap = (w.tap + 3) % 5;
            } else {
                w.curH += 2;
                w.curLine += 2;
                w.tap = (w.tap + 2) % 5;
            }
        }

        void initialize(int levels) throws IOException {
            for (int level = 0, band = 0; level < levels; level++, band += 3) {
                QStep ql = q(level);
                Wave w = waves[level];
                if (level > 0) w.s0 = getLine(level - 1);
                else quantizedLine(comp.subs[band], ql);
                int[] h0 = w.lineBuf[w.tap + 3];
                if (w.height > 1) {
                    quantizedLine(comp.subs[band + 1], ql);
                    quantizedLine(comp.subs[band + 2], ql);
                    quantizedLine(comp.subs[band + 3], ql);
                    int[] l0 = w.lineBuf[0];
                    int[] l1 = w.lineBuf[1];
                    int[] l2 = w.lineBuf[2];
                    if ((flag & TOP) != 0) {
                        horizontal(l0, w.s0, w.s1, w.width);
                        horizontal(w.lineBuf[1], w.s2, w.s3, w.width);
                        quantizedLine(comp.subs[band + 3], ql);
                        quantizedLine(comp.subs[band + 2], ql);
                        horizontal(l2, w.s2, w.s3, w.width);
                        for (int i = 0; i < w.width; i++) h0[i] = l0[i] - ((l1[i] + l2[i] + 2) >> 2);
                    } else {
                        horizontal(l0, w.s0, w.s1, w.width);
                        horizontal(w.lineBuf[2], w.s2, w.s3, w.width);
                        for (int i = 0; i < w.width; i++) h0[i] = l0[i] - ((l2[i] + 1) >> 1);
                    }
                    decode(level);
                    transform(level);
                } else {
                    quantizedLine(comp.subs[band + 1], ql);
                    horizontal(h0, w.s0, w.s1, w.width);
                    w.curLine++;
                    w.curH++;
                    w.tap = (w.tap + 1) % 5;
                }
            }
        }
    }

    // ---------------------------------------------------------------- Das ganze Bild

    /**
     * Liest das Bild einer Spur.
     *
     * @param at wo die Daten der Spur beginnen: zuerst die Koepfe, mdatHdrSize Byte lang, dann die Kacheln
     * @return die Messwerte als Bayer-Bild, so breit und hoch wie im Kopf
     */
    static short[] decode(byte[] d, Header h, long at, long size) throws IOException {
        if (!h.readable()) throw new IOException(Makers.UNSUPPORTED);
        Makers.size(h.width(), h.height());
        int pw = h.width() / 2;
        int ph = h.height() / 2;
        int tw = h.tileWidth() / 2;
        int th = h.tileHeight() / 2;
        if (tw < 0x16 || th < 0x16) throw new IOException("The file is damaged.");
        int cols = (pw + tw - 1) / tw;
        int rows = (ph + th - 1) / th;
        if (pw - tw * (cols - 1) < 0x16 || ph - th * (rows - 1) < 0x16) throw new IOException("The file is damaged.");
        long data = at + h.headerSize();
        if (at < 0 || data > d.length || size > d.length - at) throw new IOException("The file is damaged.");
        int levels = h.levels();
        int subbands = 3 * levels + 1;

        Tile[] tiles = new Tile[rows * cols];
        int p = (int) at;
        int hdrEnd = (int) data;
        long offset = 0;
        for (int t = 0; t < tiles.length; t++) {
            Tile tile = new Tile();
            tiles[t] = tile;
            boolean lastCol = (t + 1) % cols == 0;
            tile.width = lastCol ? pw - tw * (cols - 1) : tw;
            if (cols > 1) tile.flag = lastCol ? LEFT : RIGHT | (t % cols != 0 ? LEFT : 0);
            boolean lastRow = t >= tiles.length - cols;
            tile.height = lastRow ? ph - th * (rows - 1) : th;
            if (rows > 1) tile.flag |= lastRow ? TOP : BOTTOM | (t >= cols ? TOP : 0);
            if (p + 12 > hdrEnd) throw new IOException("The file is damaged.");
            int sign = u16(d, p);
            int hs = u16(d, p + 2);
            if ((sign != 0xFF01 || hs != 8) && (sign != 0xFF11 || hs != 8 && hs != 16)) throw new IOException("The file is damaged.");
            if (u16(d, p + 8) != t) throw new IOException("The file is damaged.");
            long tileSize = s32(d, p + 4) & 0xFFFFFFFFL;
            tile.offset = offset;
            if (hs == 16) {
                tile.qpSize = s32(d, p + 12) & 0xFFFFFFFFL;
                tile.extra = u16(d, p + 16);
            }
            p += hs + 4;
            offset += tileSize;
            long comps = 0;
            for (int c = 0; c < 4; c++) {
                if (p + 12 > hdrEnd) throw new IOException("The file is damaged.");
                int cs = u16(d, p);
                if (cs != 0xFF02 && cs != 0xFF12 || u16(d, p + 2) != 8 || (d[p + 8] & 0xFF) >> 4 != c) throw new IOException("The file is damaged.");
                Comp comp = new Comp();
                tile.comps[c] = comp;
                comp.size = s32(d, p + 4) & 0xFFFFFFFFL;
                int roundedBits = (d[p + 8] >> 1) & 3;
                comp.partial = (d[p + 8] & 8) != 0;
                if (roundedBits != 0 && (levels > 0 || !comp.partial)) throw new IOException("The file is damaged.");
                comp.rounded = roundedBits == 0 ? 0 : 1 << (roundedBits - 1);
                comp.offset = comps;
                comps += comp.size;
                p += 12;
                comp.subs = new Sub[subbands];
                long subOffset = 0;
                for (int s = 0; s < subbands; s++) {
                    Sub b = new Sub();
                    comp.subs[s] = b;
                    if (p + 4 > hdrEnd) throw new IOException("The file is damaged.");
                    int bs = u16(d, p);
                    int bh = u16(d, p + 2);
                    if (p + bh + 4 > hdrEnd || (bs != 0xFF03 || bh != 8) && (bs != 0xFF13 || bh != 16)) throw new IOException("The file is damaged.");
                    if (s != (d[p + 8] & 0xF0) >> 4) throw new IOException("The file is damaged.");
                    long total = s32(d, p + 4) & 0xFFFFFFFFL;
                    b.offset = subOffset;
                    if (bs == 0xFF03) {
                        int bitData = s32(d, p + 8);
                        b.size = total - (bitData & 0x7FFFF);
                        b.partial = (bitData & 0x8000000) != 0;
                        b.qParam = (bitData >>> 19) & 0xFF;
                    } else {
                        if ((u16(d, p + 8) & 0xFFF) != 0 || u16(d, p + 18) != 0) throw new IOException("The file is damaged.");
                        b.size = total - u16(d, p + 16);
                        b.qStepBase = s32(d, p + 12);
                        b.qStepMult = u16(d, p + 10);
                        b.qParam = 0;
                    }
                    subOffset += total;
                    p += bh + 4;
                }
                processSubbands(h, tile, comp, levels);
            }
        }
        if (h.version() == 0x200 && levels > 0) {
            for (Tile tile : tiles) {
                if (tile.qpSize > 0) tile.qStep = qSteps(d, data + tile.offset, Math.min(tile.qpSize, d.length - data - tile.offset), tile, levels);
            }
        }

        short[] out = new short[h.width() * h.height()];
        int rowSize = h.width();
        int[] base = switch (h.cfa()) {
            case 0 -> new int[]{0, 1, rowSize, rowSize + 1};
            case 1 -> new int[]{1, 0, rowSize + 1, rowSize};
            case 2 -> new int[]{rowSize, rowSize + 1, 0, 1};
            default -> new int[]{rowSize + 1, rowSize, 1, 0};
        };
        int median = 1 << (h.bits() - 1);
        int max = (1 << h.bits()) - 1;
        for (int plane = 0; plane < 4; plane++) {
            int y0 = 0;
            for (int tr = 0; tr < rows; tr++) {
                int x0 = 0;
                for (int tc = 0; tc < cols; tc++) {
                    Tile tile = tiles[tr * cols + tc];
                    Comp comp = tile.comps[plane];
                    long from = data + tile.offset + tile.qpSize + tile.extra + comp.offset;
                    for (int s = 0; s < subbands; s++) {
                        Sub b = comp.subs[s];
                        b.buf = new int[Math.max(1, b.width) + 2];
                        if (b.size > 0) {
                            long start = from + b.offset;
                            boolean partial = comp.partial && s == 0;
                            b.param = new Band(new Bits(d, start, Math.max(0, Math.min(b.size, d.length - start))), b.width, b.height, partial,
                                    partial ? comp.rounded : 0);
                        }
                    }
                    int[] line;
                    if (levels > 0) {
                        Planes planes = new Planes(comp, tile.flag, tile, levels, tile.qStep);
                        planes.initialize(levels);
                        for (int y = 0; y < tile.height; y++) {
                            planes.decode(levels - 1);
                            planes.transform(levels - 1);
                            line = planes.getLine(levels - 1);
                            put(out, base[plane] + 4 * pw * (y0 + y) + 2 * x0, line, tile.width, median, max);
                        }
                    } else if (comp.subs[0].size > 0) {
                        line = new int[tile.width + 2];
                        for (int y = 0; y < tile.height; y++) {
                            comp.subs[0].param.next(line);
                            put(out, base[plane] + 4 * pw * (y0 + y) + 2 * x0, line, tile.width, median, max);
                        }
                    }
                    x0 += tile.width;
                }
                y0 += tiles[tr * cols].height;
            }
        }
        return out;
    }

    private static void put(short[] out, int row, int[] line, int width, int median, int max) {
        for (int x = 0; x < width; x++) out[row + 2 * x] = (short) Math.max(0, Math.min(max, median + line[x]));
    }
}
