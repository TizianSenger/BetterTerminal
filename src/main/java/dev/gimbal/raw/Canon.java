package dev.gimbal.raw;

import dev.gimbal.raw.Cameras.Camera;
import dev.gimbal.raw.Tiff.Entry;
import dev.gimbal.raw.Tiff.Folder;

import java.io.IOException;

/** CR2 von Canon; das neuere CR3 liest {@link Cr3}. */
final class Canon {
    private static final int SLICES = 0xC640;
    private static final int SENSOR_INFO = 0xE0;
    private static final int COLORS = 0x4001;

    private Canon() {}

    static Shot read(Tiff t) throws IOException {
        Folder first = t.first();
        Folder f = t.folders().get(t.folders().size() - 1);
        if (f.whole(Makers.COMPRESSION, 0) != 6 || !f.has(0x111)) throw new IOException(Makers.UNSUPPORTED);
        int at = f.whole(0x111, 0);
        LosslessJpeg j = LosslessJpeg.read(t.bytes().data(), at, Math.min(t.bytes().data().length, at + f.whole(0x117, 0)));
        int w = j.width() * j.parts();
        int h = j.height();
        Entry slices = f.get(SLICES);
        short[] values = slices == null || slices.whole(0) == 0 ? j.values() : unsliced(j.values(), w, h, (int) slices.whole(0), (int) slices.whole(1));

        Entry note = t.exif().get(Makers.MAKER_NOTE);
        Folder maker = note == null ? new Folder() : Tiff.folder(t.bytes(), note.at(), 0);
        Entry info = maker.get(SENSOR_INFO);
        int[] crop = {0, 0, w, h};
        double[] black = Makers.same(0);
        if (info != null && info.count() > 8) {
            int left = (int) info.whole(5);
            int top = (int) info.whole(6);
            crop = new int[]{left, top, (int) info.whole(7) - left + 1, (int) info.whole(8) - top + 1};
            black = darkBorder(values, w, h, left);
        }
        Camera c = Makers.camera(first);
        double white = Makers.white(values, c.white() > 0 ? c.white() : (1 << 14) - 1);
        return new Shot(Sensor.of(w, h, 1, values, Makers.RGGB, black, white, crop), balance(maker.get(COLORS)), c.matrix(), first.whole(0x112, 1));
    }

    /** Canon teilt das Bild in senkrechte Streifen, die nacheinander in der Datei stehen. */
    static short[] unsliced(short[] in, int w, int h, int count, int wide) {
        short[] out = new short[in.length];
        int k = 0;
        for (int s = 0; s <= count; s++) {
            int from = s * wide;
            int length = s < count ? wide : w - from;
            for (int y = 0; y < h; y++, k += length) System.arraycopy(in, k, out, y * w + from, length);
        }
        return out;
    }

    /** Links bekommt der Sensor kein Licht: Was dort steht, ist Schwarz. */
    static double[] darkBorder(short[] values, int w, int h, int left) {
        if (left < 12) return Makers.same(0);
        double[] out = new double[4];
        for (int i = 0; i < 4; i++) {
            // Der mittlere Wert, nicht der Durchschnitt: Ganz aussen stehen bei manchen Kameras andere Daten
            int[] seen = new int[1 << 16];
            int n = 0;
            for (int y = h / 8 & ~1 | i >> 1; y < h * 7 / 8; y += 2) {
                for (int x = 4 + (i & 1); x < left - 4; x += 2, n++) seen[values[y * w + x] & 0xFFFF]++;
            }
            int middle = 0;
            for (int below = seen[0]; below < n / 2; below += seen[middle]) middle++;
            out[i] = middle;
        }
        return out;
    }

    /** Wo der Weissabgleich steht, haengt davon ab, wie viele Farbangaben die Kamera schreibt. */
    static double[] balance(Entry colors) throws IOException {
        if (colors == null) return null;
        // Manche geben die Laenge in Byte an, gemeint sind immer Zahlen mit 16 Bit
        int at = switch (colors.count()) {
            case 582 -> 0x19;
            case 653 -> 0x22;
            case 5120, 1816, 1820, 1824 -> 0x47;
            // nur in CR3: 1D X Mark III, R5, R6 (Version 10) und R3, R6 Mark II, R7, R8, R10, R50 (Version 11), wie in LibRaw
            case 1770, 2024, 3656 -> 0x55;
            case 3973, 3778 -> 0x69;
            default -> 0x3F;
        };
        if (colors.count() < 2 * at) return null;
        double[] rggb = new double[4];
        for (int i = 0; i < 4; i++) rggb[i] = colors.bytes().u16(colors.at() + 2L * (at + i));
        double green = (rggb[1] + rggb[2]) / 2;
        return green <= 0 || rggb[0] <= 0 || rggb[3] <= 0 ? null : new double[]{rggb[0] / green, 1, rggb[3] / green};
    }
}
