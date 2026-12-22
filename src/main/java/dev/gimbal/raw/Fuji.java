package dev.gimbal.raw;

import dev.gimbal.raw.Tiff.Folder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * RAF von Fujifilm. Ein eigener Kopf zeigt auf das Vorschaubild, auf Angaben zum Sensor und auf die Messwerte; die
 * stehen in einem kleinen TIFF. X-Trans-Sensoren haben ein Farbmuster von sechs mal sechs Feldern. Komprimierte RAF
 * (ab etwa der X-T3 waehlbar) liest Gimbal noch nicht, dann bleibt das Bild der Kamera.
 */
final class Fuji {
    static final String MAGIC = "FUJIFILMCCD-RAW";
    /** Bei 12 Bit: drei Bytes fuer zwei Werte, das niederwertige zuerst; an X-A1 und X-E1 gegen das Bild der Kamera geprueft. */
    static boolean bigPacked = false;

    private Fuji() {}

    static boolean is(byte[] data) {
        return data.length > 108 && new String(data, 0, MAGIC.length(), StandardCharsets.US_ASCII).equals(MAGIC);
    }

    private static int u32(byte[] d, int at) {
        return (d[at] & 0xFF) << 24 | (d[at + 1] & 0xFF) << 16 | (d[at + 2] & 0xFF) << 8 | d[at + 3] & 0xFF;
    }

    private static int u16(byte[] d, int at) {
        return (d[at] & 0xFF) << 8 | d[at + 1] & 0xFF;
    }

    static Shot read(byte[] data) throws IOException {
        String model = new String(data, 28, 32, StandardCharsets.US_ASCII).replace("\0", "").strip();
        int header = u32(data, 92);
        int raw = u32(data, 100);
        if (header <= 0 || raw <= 0 || raw + 8 > data.length) throw new IOException("The file is damaged.");

        // Angaben zum Sensor: Eintraege aus Nummer, Laenge und Inhalt
        int top = 0, left = 0, cropH = 0, cropW = 0;
        int[] xtrans = null;
        double[] headerBalance = null;
        int count = u32(data, header);
        for (int i = 0, p = header + 4; i < count && p + 4 <= data.length; i++) {
            int tag = u16(data, p);
            int len = u16(data, p + 2);
            int v = p + 4;
            switch (tag) {
                case 0x110 -> {
                    top = u16(data, v);
                    left = u16(data, v + 2);
                }
                case 0x111 -> {
                    cropH = u16(data, v);
                    cropW = u16(data, v + 2);
                }
                case 0x131 -> {
                    if (len >= 36) {
                        xtrans = new int[36];
                        for (int c = 0; c < 36; c++) xtrans[35 - c] = data[v + c] & 3;
                    }
                }
                case 0x2ff0 -> {
                    if (len >= 8 && u16(data, v) > 0) headerBalance = new double[]{(double) u16(data, v + 2) / u16(data, v), 1, (double) u16(data, v + 6) / u16(data, v)};
                }
                default -> { }
            }
            p = v + len;
        }

        // Die Messwerte: ein TIFF, dessen Verzeichnis 0xF000 auf die eigentlichen Angaben zeigt
        Tiff.Bytes b = new Tiff.Bytes(data, data[raw] == 'I');
        Folder outer = Tiff.folder(b, raw + b.u32(raw + 4), raw);
        Tiff.Entry inner = outer.get(0xF000);
        if (inner == null) throw new IOException(Makers.UNSUPPORTED);
        Folder f = Tiff.folder(b, raw + inner.whole(0), raw);
        int w = f.whole(0xF001, 0);
        int h = f.whole(0xF002, 0);
        Makers.size(w, h);
        int bits = f.whole(0xF003, 14);
        int at = raw + f.whole(0xF007, 0);
        long length = f.whole(0xF008, 0) & 0xFFFFFFFFL;
        short[] values;
        if (FujiCompressed.is(data, at)) {
            // Komprimiert, verlustfrei oder verlustbehaftet: eigener Kopf mit Groesse und Tiefe
            FujiCompressed.Header ch = FujiCompressed.header(data, at);
            w = ch.width();
            h = ch.height();
            bits = ch.bits();
            values = FujiCompressed.decode(data, at, ch, xtrans != null ? xtrans : Makers.RGGB);
        } else if (length >= 2L * w * h) {
            values = sixteen(data, at, w, h, b.little());
        } else if (bits == 12 && length >= 3L * w * h / 2) {
            values = twelve(data, at, w, h);
        } else {
            throw new IOException(Makers.UNSUPPORTED);
        }

        double[] blacks = f.numbers(0xF00A);
        double black = blacks == null || blacks.length == 0 ? 0 : blacks[0];
        double[] wb = f.numbers(0xF00E);
        double[] balance = wb != null && wb.length >= 3 && wb[0] > 0 ? new double[]{wb[1] / wb[0], 1, wb[2] / wb[0]} : headerBalance;
        int[] pattern = xtrans != null ? xtrans : Makers.RGGB.clone();
        int[] crop = cropW > 2 && cropH > 2 ? new int[]{left, top, cropW, cropH} : new int[]{0, 0, w, h};
        Cameras.Camera camera = Cameras.find("Fujifilm", model);
        if (camera == null) throw new IOException(Makers.UNSUPPORTED);
        return new Shot(Sensor.of(w, h, 1, values, pattern, Makers.same(black), Makers.white(values, (1 << bits) - 1), crop),
                balance, camera.matrix(), 1);
    }

    private static short[] sixteen(byte[] data, int at, int w, int h, boolean little) throws IOException {
        if (at + 2L * w * h > data.length) throw new IOException("The file ends too early.");
        short[] out = new short[w * h];
        for (int i = 0; i < out.length; i++) {
            int a = data[at + 2 * i] & 0xFF;
            int c = data[at + 2 * i + 1] & 0xFF;
            out[i] = (short) (little ? a | c << 8 : a << 8 | c);
        }
        return out;
    }

    private static short[] twelve(byte[] data, int at, int w, int h) throws IOException {
        if (at + 3L * w * h / 2 > data.length) throw new IOException("The file ends too early.");
        short[] out = new short[w * h];
        for (int i = 0, o = at; i + 1 < out.length; i += 2, o += 3) {
            int a = data[o] & 0xFF;
            int c = data[o + 1] & 0xFF;
            int d = data[o + 2] & 0xFF;
            if (bigPacked) {
                out[i] = (short) (a << 4 | c >> 4);
                out[i + 1] = (short) ((c & 0xF) << 8 | d);
            } else {
                out[i] = (short) (a | (c & 0xF) << 8);
                out[i + 1] = (short) (c >> 4 | d << 4);
            }
        }
        return out;
    }
}
