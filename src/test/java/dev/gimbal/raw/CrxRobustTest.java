package dev.gimbal.raw;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Kaputte Daten fuer die Decoder von CR3 und komprimiertem RAF: Jede Variante liest Zeilen oder meldet eine
 * IOException, nie eine andere Ausnahme und nie endlos. Dabei laufen auch die Zweige, die in keiner Beispieldatei
 * vorkommen (gerundete Zeilen, Zeilen ohne Bezug auf die vorige).
 */
class CrxRobustTest {
    @Test
    @Timeout(60)
    void everyLineVariantSurvivesGarbage() {
        int lines = 0;
        for (int seed = 0; seed < 200; seed++) {
            Random r = new Random(seed);
            byte[] data = new byte[200 + r.nextInt(3000)];
            r.nextBytes(data);
            // manchmal lange Laeufe aus Nullen oder Einsen, damit auch die Laeufe gleicher Werte gelesen werden
            if (seed % 3 == 0) java.util.Arrays.fill(data, r.nextInt(data.length / 2), data.length / 2 + r.nextInt(data.length / 2), (byte) (seed % 2 == 0 ? 0 : -1));
            boolean partial = seed % 4 != 0;
            int rounded = partial ? (seed % 4 == 3 ? 1 << (seed % 3) : 0) : 0;
            int width = 2 + r.nextInt(60);
            try {
                Crx.Band band = new Crx.Band(new Crx.Bits(data, 0, data.length), width, 8, partial, rounded);
                int[] out = new int[width];
                for (int y = 0; y < 8; y++) {
                    band.next(out);
                    lines++;
                }
                assertThrows(IOException.class, () -> band.next(out), "mehr Zeilen als das Band hat");
            } catch (IOException e) {
                // kaputt erkannt: gut so
            }
        }
        assertTrue(lines > 100, "die meisten Zufallsdaten lassen sich als Zeilen lesen: " + lines);
    }

    @Test
    void bitsAtTheEnd() throws Exception {
        Crx.Bits b = new Crx.Bits(new byte[]{0, 0, 0, 1, (byte) 0x80}, 0, 5);
        assertEquals(31, b.zeros(), "31 Nullen bis zur Eins");
        assertEquals(1, b.bits(1));
        assertThrows(IOException.class, () -> new Crx.Bits(new byte[4], 2, 10));
        Crx.Bits few = new Crx.Bits(new byte[]{(byte) 0b1010_0000}, 0, 1);
        assertEquals(0b101, few.bits(3), "weniger als ein Wort: Byte fuer Byte");
    }

    @Test
    void headersThatCannotBeRead() {
        byte[] d = new byte[40];
        d[4] = 1; // Version 0x100
        Crx.Header h = Crx.Header.of(d, 0);
        assertFalse(h.readable(), "ohne Groesse und Ebenen");
        assertThrows(IOException.class, () -> Crx.decode(new byte[64], h, 0, 64));
    }

    @Test
    @Timeout(60)
    void compressedFujifilmSurvivesGarbage() {
        for (int seed = 0; seed < 40; seed++) {
            Random r = new Random(seed);
            boolean xtrans = seed % 2 == 0;
            byte[] data = new byte[40_000];
            r.nextBytes(data);
            // ein gueltiger Kopf: 768 breit, 12 hoch, ein Streifen, zwei Zeilengruppen
            byte[] head = {'I', 'S', (byte) (seed % 4 == 0 ? 0 : 1), (byte) (xtrans ? 16 : 0), 14, 0, 12, 3, 0, 3, 0, 3, 0, 1, 0, 2};
            System.arraycopy(head, 0, data, 0, head.length);
            data[16] = 0;
            data[17] = 0;
            data[18] = (byte) 0x80;
            data[19] = 0;
            try {
                FujiCompressed.Header h = FujiCompressed.header(data, 0);
                int[] pattern = xtrans ? new int[36] : Makers.RGGB;
                short[] out = FujiCompressed.decode(data, 0, h, pattern);
                assertEquals(768 * 12, out.length);
            } catch (IOException e) {
                // kaputt erkannt
            }
        }
        assertThrows(IOException.class, () -> FujiCompressed.header(new byte[16], 0), "ohne Kennung");
        assertFalse(FujiCompressed.is(new byte[4], 0));
    }
}
