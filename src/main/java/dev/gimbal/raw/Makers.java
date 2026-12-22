package dev.gimbal.raw;

import dev.gimbal.raw.Cameras.Camera;
import dev.gimbal.raw.Tiff.Entry;
import dev.gimbal.raw.Tiff.Folder;

import java.io.IOException;
import java.util.Locale;

/** Erkennt, von wem eine Datei ist, und was den Lesern der Hersteller gemeinsam ist. */
final class Makers {
    static final String UNSUPPORTED = "Gimbal can't read the sensor data of this camera yet.";
    static final int MAKER_NOTE = 0x927C;
    static final int COMPRESSION = 0x103;
    static final int[] RGGB = {0, 1, 1, 2};
    /** So nennt TIFF Bilder, in denen jeder Punkt nur eine Farbe hat, und solche mit fertigen Farben, aber ohne Weissabgleich. */
    private static final int FILTERS = 32803;
    private static final int LINEAR = 34892;

    private Makers() {}

    static Shot read(byte[] data) throws IOException {
        try {
            if (Fuji.is(data)) return Fuji.read(data);
            if (Cr3.is(data)) return Cr3.read(data);
        } catch (IndexOutOfBoundsException | NegativeArraySizeException e) {
            throw new IOException("The file is damaged.", e);
        }
        Tiff t = Tiff.read(data);
        try {
            if (t.first().has(Dng.VERSION)) return Dng.read(t);
            return switch (t.first().text(0x10F).toLowerCase(Locale.ROOT).split("[ _]")[0]) {
                case "canon" -> Canon.read(t);
                case "nikon" -> Nikon.read(t);
                case "sony" -> Sony.read(t);
                case "panasonic" -> Panasonic.read(t);
                case "olympus", "om" -> Olympus.read(t);
                default -> throw new IOException(UNSUPPORTED);
            };
        } catch (IndexOutOfBoundsException | NegativeArraySizeException e) {
            throw new IOException("The file is damaged.", e);
        }
    }

    /** So viele Bildpunkte hat kein Sensor; mehr steht nur in kaputten Dateien und haette den ganzen Speicher verlangt. */
    private static final long MOST_PIXELS = 400_000_000L;

    /** Prueft die Groesse aus der Datei, bevor dafuer Speicher angelegt wird. */
    static void size(int width, int height) throws IOException {
        if (width < 2 || height < 2 || (long) width * height > MOST_PIXELS) throw new IOException("The file is damaged.");
    }

    static Camera camera(Folder first) throws IOException {
        Camera c = Cameras.find(first.text(0x10F), first.text(0x110));
        if (c == null) throw new IOException(UNSUPPORTED);
        return c;
    }

    /** Das Verzeichnis mit den Messwerten: das groesste, das welche hat. */
    static Folder sensorFolder(Tiff t) throws IOException {
        Folder best = null;
        for (Folder f : t.folders()) {
            int kind = f.whole(0x106, 0);
            if ((kind == FILTERS || kind == LINEAR) && (best == null || f.whole(0x100, 0) > best.whole(0x100, 0))) best = f;
        }
        if (best == null) throw new IOException(UNSUPPORTED);
        return best;
    }

    static double[] same(double v) {
        return new double[]{v, v, v, v};
    }

    /** Kameras saettigen oft etwas frueher, als es die Zahl der Bits zuliesse. */
    static double white(short[] values, double most) {
        int seen = 0;
        for (short v : values) seen = Math.max(seen, v & 0xFFFF);
        return seen > most * 0.75 && seen < most ? seen : most;
    }

    /** Die Farben der Filter, wie TIFF sie angibt. */
    static int[] pattern(Folder f, int tag) throws IOException {
        Entry e = f.get(tag);
        if (e == null) return RGGB;
        if (e.count() != 4) throw new IOException(UNSUPPORTED); // etwa X-Trans mit sechs mal sechs Feldern
        int[] out = new int[4];
        for (int i = 0; i < 4; i++) {
            out[i] = (int) e.whole(i);
            if (out[i] > 2) throw new IOException(UNSUPPORTED);
        }
        return out;
    }

    /** Der Ausschnitt aus der Datei, bezogen auf area; ohne Angabe area selbst. */
    static int[] crop(Folder f, int[] area, int origin, int size) throws IOException {
        double[] from = f.numbers(origin);
        double[] to = f.numbers(size);
        if (from == null || to == null || from.length < 2 || to.length < 2 || to[0] < 2 || to[1] < 2) return area;
        return new int[]{area[0] + (int) from[0], area[1] + (int) from[1], (int) to[0], (int) to[1]};
    }
}
