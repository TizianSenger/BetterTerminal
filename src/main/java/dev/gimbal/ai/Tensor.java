package dev.gimbal.ai;

import java.util.Arrays;

/**
 * Ein Feld aus Zahlen mit beliebig vielen Dimensionen. Entweder Kommazahlen oder ganze Zahlen (auch fuer Wahrheitswerte).
 * Kommazahlen koennen auf der Grafikkarte liegen; wer sie dort nicht braucht, bekommt sie mit {@link #floats} zurueck.
 */
final class Tensor {
    final int[] shape;
    private float[] floats;
    private final long[] longs;
    /** Dieselben Zahlen auf der Karte; null = nur im Arbeitsspeicher. */
    private OpenCl.Picture picture;

    private Tensor(int[] shape, float[] floats, long[] longs) {
        this.shape = shape;
        this.floats = floats;
        this.longs = longs;
    }

    static Tensor of(float[] values, int... shape) {
        return checked(new Tensor(shape, values, null), values.length);
    }

    static Tensor of(long[] values, int... shape) {
        return checked(new Tensor(shape, null, values), values.length);
    }

    static Tensor of(OpenCl.Picture picture, int... shape) {
        Tensor t = new Tensor(shape, null, null);
        t.picture = picture;
        return t;
    }

    private static Tensor checked(Tensor t, int length) {
        if (size(t.shape) != length) throw new IllegalArgumentException(length + " values don't fit into " + Arrays.toString(t.shape));
        return t;
    }

    static int size(int... shape) {
        int n = 1;
        for (int d : shape) n = Math.multiplyExact(n, d);
        return n;
    }

    int size() {
        return size(shape);
    }

    boolean whole() {
        return longs != null;
    }

    float[] floats() {
        if (longs != null) throw new IllegalStateException("whole numbers where fractions are expected");
        if (floats == null) floats = picture.read();
        return floats;
    }

    long[] longs() {
        if (longs == null) throw new IllegalStateException("fractions where whole numbers are expected");
        return longs;
    }

    /** Fuer Groessen und Achsen, die als Zahlenreihe im Modell stehen. */
    int[] ints() {
        return Arrays.stream(longs()).mapToInt(Math::toIntExact).toArray();
    }

    OpenCl.Picture picture() {
        return picture;
    }

    void keep(OpenCl.Picture on) {
        picture = on;
    }

    /** Dieselben Zahlen in anderer Aufteilung. */
    Tensor reshaped(int... next) {
        return whole() ? of(longs, next) : of(floats(), next);
    }

    /** Gibt den Speicher auf der Karte frei. */
    void release() {
        if (picture != null) picture.close();
        picture = null;
    }

    /** Abstand zum naechsten Wert je Dimension. */
    static int[] strides(int... shape) {
        int[] out = new int[shape.length];
        int step = 1;
        for (int i = shape.length - 1; i >= 0; i--) {
            out[i] = step;
            step *= shape[i];
        }
        return out;
    }
}
