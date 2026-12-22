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
            return (version == 0x100 || version == 0x200) && planes == 4 && levels == 0 && encoding == 0 && bits > 8 && bits <= 14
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

    // ---------------------------------------------------------------- Das ganze Bild

    /**
     * Liest das Bild einer Spur.
     *
     * @param at   wo die Daten der Spur beginnen: zuerst die Koepfe, mdatHdrSize Byte lang, dann die Kacheln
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
        long data = at + h.headerSize();
        if (at < 0 || data > d.length || size > d.length - at) throw new IOException("The file is damaged.");

        // Koepfe: je Kachel einer, darin je Ebene einer, darin das eine Teilband
        int p = (int) at;
        int hdrEnd = (int) data;
        int tiles = rows * cols;
        long[] tileOffset = new long[tiles];
        long[] tileExtra = new long[tiles];
        long[][] compOffset = new long[tiles][4];
        long[][] bandSize = new long[tiles][4];
        boolean[][] partial = new boolean[tiles][4];
        int[][] rounded = new int[tiles][4];
        long offset = 0;
        for (int t = 0; t < tiles; t++) {
            if (p + 12 > hdrEnd) throw new IOException("The file is damaged.");
            int sign = u16(d, p);
            int hs = u16(d, p + 2);
            if ((sign != 0xFF01 || hs != 8) && (sign != 0xFF11 || hs != 8 && hs != 16)) throw new IOException("The file is damaged.");
            if (u16(d, p + 8) != t) throw new IOException("The file is damaged.");
            long tileSize = s32(d, p + 4) & 0xFFFFFFFFL;
            tileOffset[t] = offset;
            if (hs == 16) tileExtra[t] = (s32(d, p + 12) & 0xFFFFFFFFL) + u16(d, p + 16);
            p += hs + 4;
            offset += tileSize;
            long comps = 0;
            for (int c = 0; c < 4; c++) {
                if (p + 12 > hdrEnd) throw new IOException("The file is damaged.");
                int cs = u16(d, p);
                if (cs != 0xFF02 && cs != 0xFF12 || u16(d, p + 2) != 8 || (d[p + 8] & 0xFF) >> 4 != c) throw new IOException("The file is damaged.");
                long compSize = s32(d, p + 4) & 0xFFFFFFFFL;
                int roundedBits = (d[p + 8] >> 1) & 3;
                partial[t][c] = (d[p + 8] & 8) != 0;
                rounded[t][c] = roundedBits == 0 ? 0 : 1 << (roundedBits - 1);
                compOffset[t][c] = comps;
                comps += compSize;
                p += 12;
                // das einzige Teilband ohne Wavelets
                if (p + 12 > hdrEnd) throw new IOException("The file is damaged.");
                int bs = u16(d, p);
                int bh = u16(d, p + 2);
                long bandTotal = s32(d, p + 4) & 0xFFFFFFFFL;
                if (bs == 0xFF03 && bh == 8) {
                    int bitData = s32(d, p + 8);
                    bandSize[t][c] = bandTotal - (bitData & 0x7FFFF);
                } else if (bs == 0xFF13 && bh == 16) {
                    bandSize[t][c] = bandTotal - u16(d, p + 16);
                } else {
                    throw new IOException("The file is damaged.");
                }
                p += bh + 4;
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
                int height = tr < rows - 1 ? th : ph - th * (rows - 1);
                for (int tc = 0; tc < cols; tc++) {
                    int t = tr * cols + tc;
                    int width = tc < cols - 1 ? tw : pw - tw * (cols - 1);
                    long from = data + tileOffset[t] + tileExtra[t] + compOffset[t][plane];
                    long length = bandSize[t][plane];
                    if (length > 0) {
                        Band band = new Band(new Bits(d, from, Math.min(length, d.length - from)), width, height, partial[t][plane], rounded[t][plane]);
                        int[] line = new int[width];
                        for (int y = 0; y < height; y++) {
                            band.next(line);
                            int row = base[plane] + 4 * pw * (y0 + y) + 2 * x0;
                            for (int x = 0; x < width; x++) out[row + 2 * x] = (short) Math.max(0, Math.min(max, median + line[x]));
                        }
                    }
                    x0 += width;
                }
                y0 += height;
            }
        }
        return out;
    }
}
