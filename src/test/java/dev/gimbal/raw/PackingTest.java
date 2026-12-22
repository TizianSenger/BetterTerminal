package dev.gimbal.raw;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Die Packverfahren von Panasonic Version 5 Wert fuer Wert, mit Bloecken, deren Haelften vertauscht sind. */
class PackingTest {
    private static final int BLOCK = 0x4000;
    private static final int SHIFT = 0x2008;

    /** Legt die Bytes so in die Datei, wie die Kamera es tut: Je Block steht der hintere Teil vorn. */
    private static byte[] swapped(byte[] logical) {
        int blocks = (logical.length + BLOCK - 1) / BLOCK;
        byte[] padded = java.util.Arrays.copyOf(logical, blocks * BLOCK);
        byte[] file = new byte[padded.length];
        int tail = BLOCK - SHIFT;
        for (int b = 0; b < blocks; b++) {
            System.arraycopy(padded, b * BLOCK + SHIFT, file, b * BLOCK, tail);
            System.arraycopy(padded, b * BLOCK, file, b * BLOCK + tail, SHIFT);
        }
        return file;
    }

    @Test
    void panasonicVersion5With12Bits() throws Exception {
        int w = 40;
        int h = 700; // mehr als ein Block
        int[] values = new Random(7).ints(w * h, 0, 4096).toArray();
        byte[] logical = new byte[w * h / 10 * 16];
        for (int g = 0; g < w * h / 10; g++) {
            for (int k = 0; k < 5; k++) {
                int a = values[g * 10 + 2 * k];
                int b = values[g * 10 + 2 * k + 1];
                int o = g * 16 + 3 * k;
                logical[o] = (byte) a;
                logical[o + 1] = (byte) ((a >> 8) & 0xF | (b & 0xF) << 4);
                logical[o + 2] = (byte) (b >> 4);
            }
        }
        short[] read = Panasonic.version5(swapped(logical), 0, w, h, 12);
        for (int i = 0; i < values.length; i++) assertEquals(values[i], read[i], "Wert " + i);
    }

    @Test
    void panasonicPatterns() {
        assertArrayEquals(new int[]{0, 1, 1, 2}, Panasonic.pattern(1));
        assertArrayEquals(new int[]{1, 0, 2, 1}, Panasonic.pattern(2));
        assertArrayEquals(new int[]{1, 2, 0, 1}, Panasonic.pattern(3));
        assertArrayEquals(new int[]{2, 1, 1, 0}, Panasonic.pattern(4));
    }

    @Test
    void xTransColorsRepeatEverySixPoints() {
        int[] pattern = new int[36];
        for (int i = 0; i < 36; i++) pattern[i] = i % 3;
        Sensor s = Sensor.of(12, 12, 1, new short[144], pattern, Makers.same(0), 4095, new int[]{0, 0, 12, 12});
        assertTrue(s.xTrans());
        assertEquals(s.color(1, 2), s.color(7, 8));
        assertEquals(pattern[2 * 6 + 1], s.color(1, 2));
    }
}
