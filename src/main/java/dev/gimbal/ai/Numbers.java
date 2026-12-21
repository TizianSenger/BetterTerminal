package dev.gimbal.ai;

import java.util.Arrays;
import java.util.stream.IntStream;

/** Die Rechenschritte ausser der {@link Convolution Faltung}, auf allen Kernen des Prozessors. */
final class Numbers {
    /** Weniger Werte lohnen keine Verteilung auf mehrere Kerne. */
    private static final int BLOCK = 8192;

    private Numbers() {}

    @FunctionalInterface
    interface One {
        float of(float v);
    }

    @FunctionalInterface
    interface Two {
        float of(float a, float b);
    }

    @FunctionalInterface
    interface Whole {
        long of(long a, long b);
    }

    /** Verteilt n Werte in Bloecken auf alle Kerne. */
    private static void blocks(int n, java.util.function.IntBinaryOperator work) {
        IntStream.range(0, (n + BLOCK - 1) / BLOCK).parallel().forEach(b -> work.applyAsInt(b * BLOCK, Math.min(n, (b + 1) * BLOCK)));
    }

    static Tensor each(Tensor in, One f) {
        float[] a = in.floats();
        float[] out = new float[a.length];
        blocks(a.length, (from, to) -> {
            for (int i = from; i < to; i++) out[i] = f.of(a[i]);
            return 0;
        });
        return Tensor.of(out, in.shape);
    }

    static Tensor both(Tensor x, Tensor y, Two f, Whole g) {
        int[] shape = Shapes.broadcast(x.shape, y.shape);
        if (x.whole() && y.whole()) {
            long[] a = Shapes.expand(x, shape).longs();
            long[] b = Shapes.expand(y, shape).longs();
            long[] out = new long[a.length];
            for (int i = 0; i < out.length; i++) out[i] = g.of(a[i], b[i]);
            return Tensor.of(out, shape);
        }
        int n = Tensor.size(shape);
        float[] out = new float[n];
        // Eine einzelne Zahl oder eine je Kanal kommt am haeufigsten vor und braucht kein aufgeblasenes Feld
        int ys = repeats(y.shape, shape);
        int xs = repeats(x.shape, shape);
        float[] a = xs > 0 ? x.floats() : Shapes.expand(x, shape).floats();
        float[] b = ys > 0 ? y.floats() : Shapes.expand(y, shape).floats();
        int stepA = Math.max(1, xs);
        int stepB = Math.max(1, ys);
        blocks(n, (from, to) -> {
            if (b.length == 1 && stepA == 1) for (int i = from; i < to; i++) out[i] = f.of(a[i], b[0]);
            else if (a.length == 1 && stepB == 1) for (int i = from; i < to; i++) out[i] = f.of(a[0], b[i]);
            else if (stepA == 1 && stepB == 1 && a.length == n && b.length == n) for (int i = from; i < to; i++) out[i] = f.of(a[i], b[i]);
            else for (int i = from; i < to; i++) out[i] = f.of(a[i / stepA % a.length], b[i / stepB % b.length]);
            return 0;
        });
        return Tensor.of(out, shape);
    }

    /** So oft hintereinander gilt derselbe Wert; 1 = jeder fuer sich, 0 = so einfach ist es nicht. */
    private static int repeats(int[] own, int... full) {
        int size = Tensor.size(own);
        if (size == Tensor.size(full)) return 1;
        if (size == 1) return Tensor.size(full);
        int missing = full.length - own.length;
        int last = own.length - 1;
        while (last >= 0 && own[last] == 1) last--;
        int first = 0;
        while (first < own.length && own[first] == 1) first++;
        // Zwischen der ersten und der letzten echten Dimension darf nichts wiederholt werden
        for (int d = first; d <= last; d++) if (own[d] != full[d + missing]) return 0;
        return Tensor.size(Arrays.copyOfRange(full, last + 1 + missing, full.length));
    }

    static Tensor where(Tensor condition, Tensor x, Tensor y) {
        int[] shape = Shapes.broadcast(condition.shape, Shapes.broadcast(x.shape, y.shape));
        long[] c = Shapes.expand(condition, shape).longs();
        Tensor a = Shapes.expand(x, shape);
        Tensor b = Shapes.expand(y, shape);
        if (a.whole()) {
            long[] out = b.longs().clone();
            for (int i = 0; i < out.length; i++) if (c[i] != 0) out[i] = a.longs()[i];
            return Tensor.of(out, shape);
        }
        float[] out = b.floats().clone();
        float[] from = a.floats();
        for (int i = 0; i < out.length; i++) if (c[i] != 0) out[i] = from[i];
        return Tensor.of(out, shape);
    }

    /** Matrizen der letzten beiden Dimensionen malnehmen, die vorderen laufen mit. */
    static Tensor multiply(Tensor x, Tensor y) {
        int rx = x.shape.length;
        int ry = y.shape.length;
        int rows = x.shape[rx - 2];
        int inner = x.shape[rx - 1];
        int columns = y.shape[ry - 1];
        int[] front = Shapes.broadcast(Arrays.copyOf(x.shape, rx - 2), Arrays.copyOf(y.shape, ry - 2));
        int count = Tensor.size(front);
        // Gilt eine Matrix fuer alle, reicht sie einmal; sie zu vervielfaeltigen dauerte laenger als das Rechnen
        boolean oneX = x.size() == rows * inner;
        boolean oneY = y.size() == inner * columns;
        float[] a = (oneX ? x : Shapes.expand(x, joined(front, rows, inner))).floats();
        float[] b = (oneY ? y : Shapes.expand(y, joined(front, inner, columns))).floats();
        float[] out = new float[count * rows * columns];
        IntStream.range(0, count * rows).parallel().forEach(task -> {
            int block = oneY ? 0 : task / rows * inner * columns;
            int line = (oneX ? task % rows : task) * inner;
            float[] sum = new float[columns];
            for (int k = 0; k < inner; k++) {
                float v = a[line + k];
                int from = block + k * columns;
                for (int c = 0; c < columns; c++) sum[c] += v * b[from + c];
            }
            System.arraycopy(sum, 0, out, task * columns, columns);
        });
        return Tensor.of(out, joined(front, rows, columns));
    }

    private static int[] joined(int[] front, int... last) {
        return IntStream.concat(Arrays.stream(front), Arrays.stream(last)).toArray();
    }

    /** Je Kanal: Mittelwert abziehen, durch die Streuung teilen, mit Faktor und Versatz neu einstellen. */
    static float[][] normalization(float[] scale, float[] offset, float[] mean, float[] variance, float epsilon) {
        float[] factors = new float[scale.length];
        float[] offsets = new float[scale.length];
        for (int c = 0; c < scale.length; c++) {
            factors[c] = (float) (scale[c] / Math.sqrt(variance[c] + epsilon));
            offsets[c] = offset[c] - mean[c] * factors[c];
        }
        return new float[][]{factors, offsets};
    }

    static Tensor shift(Tensor in, float[] factors, float... offsets) {
        float[] a = in.floats();
        float[] out = new float[a.length];
        int channels = in.shape[1];
        int plane = a.length / in.shape[0] / channels;
        IntStream.range(0, in.shape[0] * channels).parallel().forEach(p -> {
            for (int i = p * plane, end = i + plane; i < end; i++) out[i] = a[i] * factors[p % channels] + offsets[p % channels];
        });
        return Tensor.of(out, in.shape);
    }

    /** Bringt jede Zeile auf Mittelwert 0 und Streuung 1, danach Faktor und Versatz je Spalte. @param offset null = keiner */
    static Tensor normalizeRows(Tensor in, float[] scale, float[] offset, float epsilon) {
        float[] a = in.floats();
        float[] out = new float[a.length];
        int n = scale.length;
        IntStream.range(0, a.length / n).parallel().forEach(row -> {
            int from = row * n;
            double sum = 0;
            for (int i = 0; i < n; i++) sum += a[from + i];
            double mean = sum / n;
            double spread = 0;
            for (int i = 0; i < n; i++) spread += (a[from + i] - mean) * (a[from + i] - mean);
            double factor = 1 / Math.sqrt(spread / n + epsilon);
            for (int i = 0; i < n; i++) out[from + i] = (float) ((a[from + i] - mean) * factor) * scale[i] + (offset == null ? 0 : offset[i]);
        });
        return Tensor.of(out, in.shape);
    }

    /** Macht aus jeder Zeile Anteile, die zusammen 1 ergeben. */
    static Tensor softmax(Tensor in) {
        float[] a = in.floats();
        float[] out = new float[a.length];
        int n = in.shape[in.shape.length - 1];
        IntStream.range(0, a.length / n).parallel().forEach(row -> {
            int from = row * n;
            float max = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < n; i++) max = Math.max(max, a[from + i]);
            double sum = 0;
            for (int i = 0; i < n; i++) sum += out[from + i] = (float) Math.exp(a[from + i] - max);
            for (int i = 0; i < n; i++) out[from + i] /= (float) sum;
        });
        return Tensor.of(out, in.shape);
    }

    /** Naeherung mit einem Fehler unter 2e-7 (Abramowitz und Stegun 7.1.26, hier die genauere Form). */
    static float erf(float x) {
        double t = 1 / (1 + 0.5 * Math.abs(x));
        double r = t * Math.exp(-(double) x * x - 1.26551223 + t * (1.00002368 + t * (0.37409196 + t * (0.09678418 + t * (-0.18628806 + t * (0.27886807
                + t * (-1.13520398 + t * (1.48851587 + t * (-0.82215223 + t * 0.17087277)))))))));
        return (float) (x >= 0 ? 1 - r : r - 1);
    }

    static float sigmoid(float v) {
        return (float) (1 / (1 + Math.exp(-v)));
    }

    /** Der groesste Wert je Feld von kernel mal kernel. */
    static Tensor maxPool(Tensor in, int kernel, int stride) {
        int h = in.shape[2];
        int w = in.shape[3];
        int oh = (h - kernel) / stride + 1;
        int ow = (w - kernel) / stride + 1;
        float[] a = in.floats();
        float[] out = new float[in.shape[1] * oh * ow];
        IntStream.range(0, in.shape[1] * oh).parallel().forEach(task -> {
            int c = task / oh;
            int y = task % oh * stride;
            for (int x = 0; x < ow; x++) {
                float max = Float.NEGATIVE_INFINITY;
                for (int ky = 0; ky < kernel; ky++) for (int kx = 0; kx < kernel; kx++) max = Math.max(max, a[(c * h + y + ky) * w + x * stride + kx]);
                out[task * ow + x] = max;
            }
        });
        return Tensor.of(out, 1, in.shape[1], oh, ow);
    }

    static Tensor average(Tensor in) {
        int channels = in.shape[1];
        float[] a = in.floats();
        int plane = a.length / channels;
        float[] out = new float[channels];
        for (int c = 0; c < channels; c++) {
            double sum = 0;
            for (int i = 0; i < plane; i++) sum += a[c * plane + i];
            out[c] = (float) (sum / plane);
        }
        return Tensor.of(out, 1, channels, 1, 1);
    }

    /** Vergroessert oder verkleinert ein Bild. @param smooth mischt die Nachbarn, Ecken liegen auf Ecken; sonst der naechste Wert */
    static Tensor resize(Tensor in, boolean smooth, int oh, int ow) {
        int h = in.shape[2];
        int w = in.shape[3];
        float[] a = in.floats();
        float[] out = new float[in.shape[1] * oh * ow];
        IntStream.range(0, in.shape[1] * oh).parallel().forEach(task -> {
            int plane = task / oh * h * w;
            int y = task % oh;
            double sy = smooth ? oh == 1 ? 0 : (double) y * (h - 1) / (oh - 1) : (double) ((long) y * h / oh);
            int y0 = (int) sy;
            int y1 = Math.min(h - 1, y0 + 1);
            float fy = (float) (sy - y0);
            for (int x = 0; x < ow; x++) {
                double sx = smooth ? ow == 1 ? 0 : (double) x * (w - 1) / (ow - 1) : (double) ((long) x * w / ow);
                int x0 = (int) sx;
                int x1 = Math.min(w - 1, x0 + 1);
                float fx = (float) (sx - x0);
                float top = a[plane + y0 * w + x0] * (1 - fx) + a[plane + y0 * w + x1] * fx;
                float bottom = a[plane + y1 * w + x0] * (1 - fx) + a[plane + y1 * w + x1] * fx;
                out[task * ow + x] = top * (1 - fy) + bottom * fy;
            }
        });
        return Tensor.of(out, 1, in.shape[1], oh, ow);
    }
}
