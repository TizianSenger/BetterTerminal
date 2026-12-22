package dev.gimbal.raw;

import java.io.IOException;

/**
 * Komprimiertes RAF von Fujifilm, verlustfrei wie verlustbehaftet, nachgebaut nach LibRaw
 * (src/decoders/fuji_compressed.cpp). Das Bild steht in senkrechten Streifen von 768 Punkten; jeder Streifen in
 * Gruppen von sechs Zeilen, je Farbe eigene Zeilen. Jeder Wert ist ein Fehler zu einer Vorhersage aus den Nachbarn,
 * Golomb-artig kodiert mit einer Laenge, die sich nach dem Verlauf je Gradient richtet.
 */
final class FujiCompressed {
    private static final int R0 = 0, R1 = 1, R2 = 2, R3 = 3, R4 = 4;
    private static final int G0 = 5, G1 = 6, G2 = 7, G3 = 8, G4 = 9, G5 = 10, G6 = 11, G7 = 12;
    private static final int B0 = 13, B1 = 14, B2 = 15, B3 = 16, B4 = 17;
    private static final int LINES = 18;
    private static final int MIN_VALUE = 0x40;

    private FujiCompressed() {}

    /** Der Kopf vor den Daten, 16 Byte. */
    record Header(boolean lossless, int type, int bits, int height, int roundedWidth, int width, int blockSize, int blocks, int lines) {}

    static boolean is(byte[] d, int at) {
        return at >= 0 && at + 16 <= d.length && d[at] == 'I' && d[at + 1] == 'S';
    }

    static Header header(byte[] d, int at) throws IOException {
        if (!is(d, at)) throw new IOException(Makers.UNSUPPORTED);
        Header h = new Header(d[at + 2] != 0, d[at + 3] & 0xFF, d[at + 4] & 0xFF, u16(d, at + 5), u16(d, at + 7), u16(d, at + 9),
                u16(d, at + 11), d[at + 13] & 0xFF, u16(d, at + 14));
        if ((d[at + 2] & 0xFF) > 1 || h.height() > 0x4002 || h.height() < 6 || h.height() % 6 != 0 || h.width() > 0x4200 || h.width() < 0x300
                || h.width() % 24 != 0 || h.roundedWidth() > 0x4200 || h.blockSize() != 0x300 || h.roundedWidth() % h.blockSize() != 0
                || h.roundedWidth() - h.width() >= h.blockSize() || h.blocks() == 0 || h.blocks() > 0x10 || h.blocks() != h.roundedWidth() / h.blockSize()
                || h.lines() == 0 || h.lines() > 0xAAB || h.lines() != h.height() / 6 || h.bits() != 12 && h.bits() != 14 && h.bits() != 16
                || h.type() != 16 && h.type() != 0) {
            throw new IOException(Makers.UNSUPPORTED);
        }
        return h;
    }

    private static int u16(byte[] d, int at) {
        return (d[at] & 0xFF) << 8 | d[at + 1] & 0xFF;
    }

    private static int log2ceil(int v) {
        int r = 0;
        if (v-- != 0) do r++; while ((v >>= 1) != 0);
        return r;
    }

    /** Eine Quantisierungstabelle: Werte von -max bis max auf -4 bis 4. */
    private static final class QTable {
        final byte[] q;
        int qBase;
        int maxGrad;
        int gradMult;
        int totalValues;
        int rawBits;

        QTable(int max) {
            q = new byte[2 * max + 1];
        }

        void lut(int[] p) {
            int i = 0;
            for (int v = -p[4]; v <= p[4]; ++v, ++i) {
                byte x;
                if (v <= -p[3]) x = -4;
                else if (v <= -p[2]) x = -3;
                else if (v <= -p[1]) x = -2;
                else if (v < -p[0]) x = -1;
                else if (v <= p[0]) x = 0;
                else if (v < p[1]) x = 1;
                else if (v < p[2]) x = 2;
                else if (v < p[3]) x = 3;
                else x = 4;
                q[i] = x;
            }
        }
    }

    /** Was alle Streifen teilen; bei verlustbehaftet bekommt jeder Streifen seine eigene Haupttabelle. */
    private static final class Params {
        final int lineWidth;
        final int maxValue;
        int maxBits;
        final QTable[] qt = new QTable[4];

        Params(Header h) {
            lineWidth = h.type() == 16 ? h.blockSize() * 2 / 3 : h.blockSize() >> 1;
            maxValue = (1 << h.bits()) - 1;
            qt[0] = new QTable(maxValue);
            qt[0].qBase = -1;
            if (h.lossless()) {
                mainTable(0);
            } else {
                int[] p = {0, 0, 0, 0, maxValue};
                QTable t = qt[1] = new QTable(maxValue);
                t.qBase = 0;
                t.maxGrad = 5;
                t.gradMult = 3;
                t.totalValues = p[4] + 1;
                t.rawBits = log2ceil(t.totalValues);
                p[1] = p[4] >= 0x12 ? 0x12 : p[0] + 1;
                p[2] = p[4] >= 0x43 ? 0x43 : p[1];
                p[3] = p[4] >= 0x114 ? 0x114 : p[2];
                t.lut(p);
                t = qt[2] = new QTable(maxValue);
                t.qBase = 1;
                t.maxGrad = 6;
                t.gradMult = 3;
                t.totalValues = (p[4] + 2) / 3 + 1;
                t.rawBits = log2ceil(t.totalValues);
                p[0] = 1;
                p[1] = p[4] >= 0x15 ? 0x15 : p[0] + 1;
                p[2] = p[4] >= 0x48 ? 0x48 : p[1];
                p[3] = p[4] >= 0x11B ? 0x11B : p[2];
                t.lut(p);
                t = qt[3] = new QTable(maxValue);
                t.qBase = 2;
                t.maxGrad = 7;
                t.gradMult = 3;
                t.totalValues = (p[4] + 4) / 5 + 1;
                t.rawBits = log2ceil(t.totalValues);
                p[0] = 2;
                p[1] = p[4] >= 0x18 ? 0x18 : p[0] + 1;
                p[2] = p[4] >= 0x4D ? 0x4D : p[1];
                p[3] = p[4] >= 0x122 ? 0x122 : p[2];
                t.lut(p);
            }
        }

        /** Die Haupttabelle fuer diese Grundstufe, wie init_main_qtable. */
        void mainTable(int qBase) {
            QTable t = qt[0];
            int[] p = new int[5];
            int maxVal = maxValue + 1;
            p[0] = qBase;
            p[1] = 3 * qBase + 0x12;
            p[2] = 5 * qBase + 0x43;
            p[3] = 7 * qBase + 0x114;
            p[4] = maxValue;
            if (p[1] >= maxVal || p[1] < qBase + 1) p[1] = qBase + 1;
            if (p[2] < p[1] || p[2] >= maxVal) p[2] = p[1];
            if (p[3] < p[2] || p[3] >= maxVal) p[3] = p[2];
            t.lut(p);
            t.qBase = qBase;
            t.maxGrad = 0;
            t.totalValues = (p[4] + 2 * qBase) / (2 * qBase + 1) + 1;
            t.rawBits = log2ceil(t.totalValues);
            t.gradMult = 9;
            maxBits = 4 * log2ceil(p[4] + 1);
        }
    }

    /** Gradienten-Kontexte: 41 fuer die Haupttabelle, je 5 fuer die drei verlustbehafteten. */
    private static final class Grads {
        final int[][] main = new int[41][2];
        final int[][][] lossy = new int[3][5][2];
    }

    /** Ein Streifen: Bits und Zeilenpuffer. */
    private static final class Block {
        final byte[] d;
        int pos;
        final int end;
        int bit;
        int overrun;
        final int[] buf;
        final int stride;
        final Grads[] even = {new Grads(), new Grads(), new Grads()};
        final Grads[] odd = {new Grads(), new Grads(), new Grads()};

        Block(byte[] d, int from, int size, int lineWidth) {
            this.d = d;
            this.pos = from;
            this.end = Math.min(d.length, from + Math.max(0, size));
            stride = lineWidth + 2;
            buf = new int[LINES * stride];
        }

        int start(int line) {
            return line * stride;
        }

        private int current() throws IOException {
            if (pos < end) return d[pos] & 0xFF;
            // LibRaw fuellt hinter dem Ende einmal mit Nullen auf; mehr ist eine kaputte Datei
            if (++overrun > 0x10000) throw new IOException("The file ends too early.");
            return 0;
        }

        int zeros() throws IOException {
            int count = 0;
            while (true) {
                int zero = (current() >> (7 - bit)) & 1;
                bit = (bit + 1) & 7;
                if (bit == 0) pos++;
                if (zero != 0) return count;
                count++;
            }
        }

        int code(int bits) throws IOException {
            int left = bits;
            int inByte = 8 - (bit & 7);
            int data = 0;
            if (bits == 0) return 0;
            if (bits >= inByte) {
                do {
                    data <<= inByte;
                    left -= inByte;
                    data |= current() & ((1 << inByte) - 1);
                    pos++;
                    inByte = 8;
                } while (left >= 8);
            }
            if (left == 0) {
                bit = (8 - (inByte & 7)) & 7;
                return data;
            }
            data <<= left;
            inByte -= left;
            data |= ((1 << left) - 1) & (current() >> inByte);
            bit = (8 - (inByte & 7)) & 7;
            return data;
        }
    }

    private static void mainGrads(Params p, Block b) {
        int maxDiff = Math.max(2, (p.qt[0].totalValues + 0x20) >> 6);
        for (int j = 0; j < 3; j++) {
            for (int i = 0; i < 41; i++) {
                b.even[j].main[i][0] = maxDiff;
                b.even[j].main[i][1] = 1;
                b.odd[j].main[i][0] = maxDiff;
                b.odd[j].main[i][1] = 1;
            }
        }
    }

    private static int bitDiff(int v1, int v2) {
        int dec = 0;
        if (v2 < v1) while (dec <= 14 && (v2 << ++dec) < v1) { }
        return dec;
    }

    private static int quantGradient(QTable q, int max, int v1, int v2) {
        return q.gradMult * q.q[max + v1] + q.q[max + v2];
    }

    /** Gemeinsamer Teil von fuji_decode_sample_even und _odd: Code lesen, Kontext nachfuehren, Wert setzen. */
    private static void finish(Block b, Params p, QTable qt, int[][] grads, int grad, int interp, int cur, boolean even) throws IOException {
        int gradient = Math.abs(grad);
        int sample = b.zeros();
        int code;
        if (sample < p.maxBits - qt.rawBits - 1) {
            int dec = bitDiff(grads[gradient][0], grads[gradient][1]);
            code = b.code(dec);
            code += sample << dec;
        } else {
            code = b.code(qt.rawBits);
            code++;
        }
        if (code < 0 || code >= qt.totalValues) throw new IOException("The file is damaged.");
        if ((code & 1) != 0) code = -1 - code / 2;
        else code /= 2;
        grads[gradient][0] += Math.abs(code);
        if (grads[gradient][1] == MIN_VALUE) {
            grads[gradient][0] >>= 1;
            grads[gradient][1] >>= 1;
        }
        grads[gradient][1]++;
        int value = even ? interp >> 2 : interp;
        if (grad < 0) value -= code * (2 * qt.qBase + 1);
        else value += code * (2 * qt.qBase + 1);
        if (value < -qt.qBase) value += qt.totalValues * (2 * qt.qBase + 1);
        else if (value > qt.qBase + p.maxValue) value -= qt.totalValues * (2 * qt.qBase + 1);
        b.buf[cur] = value >= 0 ? Math.min(value, p.maxValue) : 0;
    }

    private static void sampleEven(Block b, Params p, int line, int pos, Grads g) throws IOException {
        int[] v = b.buf;
        int lw = p.lineWidth;
        int cur = b.start(line) + 1 + pos;
        int rb = v[cur - 2 - lw];
        int rc = v[cur - 3 - lw];
        int rd = v[cur - 1 - lw];
        int rf = v[cur - 4 - 2 * lw];
        int diffRcRb = Math.abs(rc - rb);
        int diffRfRb = Math.abs(rf - rb);
        int diffRdRb = Math.abs(rd - rb);
        QTable qt = p.qt[0];
        int[][] grads = g.main;
        for (int i = 1; p.qt[0].qBase >= i && i < 4; ++i) {
            if (diffRfRb + diffRcRb <= p.qt[i].maxGrad) {
                qt = p.qt[i];
                grads = g.lossy[i - 1];
                break;
            }
        }
        int grad = quantGradient(qt, p.maxValue, rb - rf, rc - rb);
        int interp;
        if (diffRcRb > diffRfRb && diffRcRb > diffRdRb) interp = rf + rd + 2 * rb;
        else if (diffRdRb > diffRcRb && diffRdRb > diffRfRb) interp = rf + rc + 2 * rb;
        else interp = rd + rc + 2 * rb;
        finish(b, p, qt, grads, grad, interp, cur, true);
    }

    private static void sampleOdd(Block b, Params p, int line, int pos, Grads g) throws IOException {
        int[] v = b.buf;
        int lw = p.lineWidth;
        int cur = b.start(line) + 1 + pos;
        int ra = v[cur - 1];
        int rb = v[cur - 2 - lw];
        int rc = v[cur - 3 - lw];
        int rd = v[cur - 1 - lw];
        int rg = v[cur + 1];
        int diffRcRa = Math.abs(rc - ra);
        int diffRbRc = Math.abs(rb - rc);
        QTable qt = p.qt[0];
        int[][] grads = g.main;
        for (int i = 1; p.qt[0].qBase >= i && i < 4; ++i) {
            if (diffRbRc + diffRcRa <= p.qt[i].maxGrad) {
                qt = p.qt[i];
                grads = g.lossy[i - 1];
                break;
            }
        }
        int grad = quantGradient(qt, p.maxValue, rb - rc, rc - ra);
        int interp = rb > rc && rb > rd || rb < rc && rb < rd ? (rg + ra + 2 * rb) >> 2 : (ra + rg) >> 1;
        finish(b, p, qt, grads, grad, interp, cur, false);
    }

    private static void interpolateEven(Block b, int lw, int line, int pos) {
        int[] v = b.buf;
        int cur = b.start(line) + 1 + pos;
        int rb = v[cur - 2 - lw];
        int rc = v[cur - 3 - lw];
        int rd = v[cur - 1 - lw];
        int rf = v[cur - 4 - 2 * lw];
        int diffRcRb = Math.abs(rc - rb);
        int diffRfRb = Math.abs(rf - rb);
        int diffRdRb = Math.abs(rd - rb);
        if (diffRcRb > diffRfRb && diffRcRb > diffRdRb) v[cur] = (rf + rd + 2 * rb) >> 2;
        else if (diffRdRb > diffRcRb && diffRdRb > diffRfRb) v[cur] = (rf + rc + 2 * rb) >> 2;
        else v[cur] = (rd + rc + 2 * rb) >> 2;
    }

    private static void extend(Block b, int lw, int from, int to) {
        for (int i = from; i <= to; i++) {
            b.buf[b.start(i)] = b.buf[b.start(i - 1) + 1];
            b.buf[b.start(i) + lw + 1] = b.buf[b.start(i - 1) + lw];
        }
    }

    /** Was in einem Durchgang einer Zeilengruppe gelesen oder nur vorhergesagt wird. */
    @FunctionalInterface
    private interface Step {
        void at(int pos) throws IOException;
    }

    private static void xtransBlock(Block b, Params p) throws IOException {
        int lw = p.lineWidth;
        // 1: R2 vorhergesagt, G2 gelesen; ungerade beide gelesen
        xRound(lw, pos -> interpolateEven(b, lw, R2, pos), pos -> sampleEven(b, p, G2, pos, b.even[0]),
                pos -> sampleOdd(b, p, R2, pos, b.odd[0]), pos -> sampleOdd(b, p, G2, pos, b.odd[0]), true);
        extend(b, lw, R2, R4);
        extend(b, lw, G2, G7);
        xRound(lw, pos -> sampleEven(b, p, G3, pos, b.even[1]), pos -> interpolateEven(b, lw, B2, pos),
                pos -> sampleOdd(b, p, G3, pos, b.odd[1]), pos -> sampleOdd(b, p, B2, pos, b.odd[1]), false);
        extend(b, lw, G2, G7);
        extend(b, lw, B2, B4);
        xRound(lw, pos -> {
            if ((pos & 3) != 0) sampleEven(b, p, R3, pos, b.even[2]);
            else interpolateEven(b, lw, R3, pos);
        }, pos -> interpolateEven(b, lw, G4, pos), pos -> sampleOdd(b, p, R3, pos, b.odd[2]), pos -> sampleOdd(b, p, G4, pos, b.odd[2]), true);
        extend(b, lw, R2, R4);
        extend(b, lw, G2, G7);
        xRound(lw, pos -> sampleEven(b, p, G5, pos, b.even[0]), pos -> {
            if ((pos & 3) == 2) interpolateEven(b, lw, B3, pos);
            else sampleEven(b, p, B3, pos, b.even[0]);
        }, pos -> sampleOdd(b, p, G5, pos, b.odd[0]), pos -> sampleOdd(b, p, B3, pos, b.odd[0]), false);
        extend(b, lw, G2, G7);
        extend(b, lw, B2, B4);
        xRound(lw, pos -> {
            if ((pos & 3) == 2) interpolateEven(b, lw, R4, pos);
            else sampleEven(b, p, R4, pos, b.even[1]);
        }, pos -> sampleEven(b, p, G6, pos, b.even[1]), pos -> sampleOdd(b, p, R4, pos, b.odd[1]), pos -> sampleOdd(b, p, G6, pos, b.odd[1]), true);
        extend(b, lw, R2, R4);
        extend(b, lw, G2, G7);
        xRound(lw, pos -> interpolateEven(b, lw, G7, pos), pos -> {
            if ((pos & 3) != 0) sampleEven(b, p, B4, pos, b.even[2]);
            else interpolateEven(b, lw, B4, pos);
        }, pos -> sampleOdd(b, p, G7, pos, b.odd[2]), pos -> sampleOdd(b, p, B4, pos, b.odd[2]), false);
        extend(b, lw, G2, G7);
        extend(b, lw, B2, B4);
    }

    /**
     * Eine Runde mit zwei Zeilen; die Schleife laeuft ueber die gruene, wie in LibRaw.
     *
     * @param greenSecond true = die zweite Zeile ist die gruene (deren Stelle zaehlt), sonst die erste
     */
    private static void xRound(int lw, Step evenA, Step evenB, Step oddA, Step oddB, boolean greenSecond) throws IOException {
        int a = 0, b = 0, ao = 1, bo = 1;
        while (true) {
            int gEven = greenSecond ? b : a;
            int gOdd = greenSecond ? bo : ao;
            if (gEven >= lw && gOdd >= lw) break;
            if (gEven < lw) {
                evenA.at(a);
                a += 2;
                evenB.at(b);
                b += 2;
            }
            if ((greenSecond ? b : a) > 8) {
                oddA.at(ao);
                ao += 2;
                oddB.at(bo);
                bo += 2;
            }
        }
    }

    private static void bayerBlock(Block b, Params p) throws IOException {
        int lw = p.lineWidth;
        int[][] rows = {{R2, G2, 0}, {G3, B2, 1}, {R3, G4, 2}, {G5, B3, 0}, {R4, G6, 1}, {G7, B4, 2}};
        for (int r = 0; r < rows.length; r++) {
            int la = rows[r][0];
            int lb = rows[r][1];
            int k = rows[r][2];
            xRound(lw, pos -> sampleEven(b, p, la, pos, b.even[k]), pos -> sampleEven(b, p, lb, pos, b.even[k]),
                    pos -> sampleOdd(b, p, la, pos, b.odd[k]), pos -> sampleOdd(b, p, lb, pos, b.odd[k]), (r & 1) == 0);
            if ((r & 1) == 0) {
                extend(b, lw, R2, R4);
                extend(b, lw, G2, G7);
            } else {
                extend(b, lw, G2, G7);
                extend(b, lw, B2, B4);
            }
        }
    }

    /**
     * Liest alle Streifen.
     *
     * @param at      Beginn der Daten mit dem Kopf
     * @param pattern Farben des Sensors: 36 fuer X-Trans (6 x 6), sonst 4 (2 x 2); 0 Rot, 1 Gruen, 2 Blau
     * @return die Messwerte, so breit und hoch wie im Kopf
     */
    static short[] decode(byte[] d, int at, Header h, int[] pattern) throws IOException {
        Makers.size(h.width(), h.height());
        Params p = new Params(h);
        if (h.type() == 16 && h.blockSize() % 3 != 0 || h.type() == 0 && (h.blockSize() & 1) != 0) throw new IOException("The file is damaged.");
        int data = at + 16;
        int blocks = h.blocks();
        long[] sizes = new long[blocks];
        if (data + 4L * blocks > d.length) throw new IOException("The file ends too early.");
        for (int i = 0; i < blocks; i++) sizes[i] = Crx.s32(d, data + 4 * i) & 0xFFFFFFFFL;
        long offset = (4L * blocks + 0xF) & ~0xFL;
        int lineStep = (h.lines() + 0xF) & ~0xF;
        int qBases = data + (int) offset;
        if (!h.lossless()) offset += (long) blocks * lineStep;
        long start = data + offset;
        short[] out = new short[h.width() * h.height()];
        int lw = p.lineWidth;
        int stride = lw + 2;
        int[][] move = {{R0, R3}, {R1, R4}, {G0, G6}, {G1, G7}, {B0, B3}, {B1, B4}};
        int[][] clear = {{R2, 3}, {G2, 6}, {B2, 3}};
        for (int block = 0; block < blocks; block++) {
            if (start > d.length) throw new IOException("The file ends too early.");
            Block b = new Block(d, (int) start, (int) Math.min(sizes[block], d.length - start), lw);
            Params own = h.lossless() ? p : new Params(h);
            if (h.lossless()) mainGrads(own, b);
            else initLossyGrads(own, b);
            int width = block + 1 == blocks ? h.width() - h.blockSize() * block : h.blockSize();
            for (int line = 0; line < h.lines(); line++) {
                if (!h.lossless()) {
                    int qBase = d[qBases + block * lineStep + line] & 0xFF;
                    if (line == 0 || qBase != own.qt[0].qBase) {
                        own.mainTable(qBase);
                        mainGrads(own, b);
                    }
                }
                if (h.type() == 16) xtransBlock(b, own);
                else bayerBlock(b, own);
                for (int[] m : move) System.arraycopy(b.buf, b.start(m[1]), b.buf, b.start(m[0]), stride);
                copy(b, h, pattern, out, line, block, width, lw);
                for (int[] c : clear) {
                    java.util.Arrays.fill(b.buf, b.start(c[0]), b.start(c[0]) + c[1] * stride, 0);
                    b.buf[b.start(c[0])] = b.buf[b.start(c[0] - 1) + 1];
                    b.buf[b.start(c[0]) + lw + 1] = b.buf[b.start(c[0] - 1) + lw];
                }
            }
            start += sizes[block];
        }
        return out;
    }

    private static void initLossyGrads(Params p, Block b) {
        for (int k = 0; k < 3; k++) {
            int maxDiff = Math.max(2, (p.qt[k + 1].totalValues + 0x20) >> 6);
            for (int j = 0; j < 3; j++) {
                for (int i = 0; i < 5; i++) {
                    b.even[j].lossy[k][i][0] = maxDiff;
                    b.even[j].lossy[k][i][1] = 1;
                    b.odd[j].lossy[k][i][0] = maxDiff;
                    b.odd[j].lossy[k][i][1] = 1;
                }
            }
        }
    }

    /** Sechs Zeilen des Bildes aus den Farbzeilen, wie copy_line_to_xtrans und copy_line_to_bayer. */
    private static void copy(Block b, Header h, int[] pattern, short[] out, int line, int block, int width, int lw) {
        int[] red = {b.start(R2) + 1, b.start(R3) + 1, b.start(R4) + 1};
        int[] blue = {b.start(B2) + 1, b.start(B3) + 1, b.start(B4) + 1};
        int[] green = new int[6];
        for (int i = 0; i < 6; i++) green[i] = b.start(G2 + i) + 1;
        int base = h.blockSize() * block + 6 * h.width() * line;
        boolean xtrans = h.type() == 16;
        for (int row = 0; row < 6; row++) {
            for (int x = 0; x < width; x++) {
                int color = xtrans ? pattern[row * 6 + x % 6] : pattern.length == 36 ? pattern[(row & 1) * 6 + (x & 1)] : pattern[(row & 1) * 2 + (x & 1)];
                int src = color == 0 ? red[row >> 1] : color == 2 ? blue[row >> 1] : green[row];
                int index = xtrans ? ((x * 2 / 3) & 0x7FFFFFFE | (x % 3) & 1) + ((x % 3) >> 1) : x >> 1;
                out[base + row * h.width() + x] = (short) b.buf[src + index];
            }
        }
    }
}
