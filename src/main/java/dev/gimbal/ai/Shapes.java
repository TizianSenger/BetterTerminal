package dev.gimbal.ai;

import java.util.Arrays;
import java.util.List;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

/** Umordnen, Ausschneiden und Zusammensetzen von Zahlenfeldern. Gerechnet wird hier nichts. */
final class Shapes {
    /** So viele Werte kopiert ein Kern am Stueck. */
    private static final int BLOCK = 32_768;

    private Shapes() {}

    static int axis(long axis, int rank) {
        return (int) (axis < 0 ? axis + rank : axis);
    }

    /** Baut ein Feld, dessen Wert i von der Stelle source(i) kommt. source wird von mehreren Kernen zugleich gefragt. */
    static Tensor pick(Tensor in, int[] shape, IntUnaryOperator source) {
        return copy(in, shape, (from, to, move) -> {
            for (int i = from; i < to; i++) move.accept(source.applyAsInt(i), i);
        });
    }

    /** Wie {@link #pick}, wenn die Quelle je Dimension um einen festen Schritt weiterrueckt; das geht ohne Umrechnen jeder Stelle. */
    private static Tensor walk(Tensor in, int[] shape, int[] steps, int start) {
        int[] strides = Tensor.strides(shape);
        int last = shape.length - 1;
        return copy(in, shape, (from, to, move) -> {
            int[] at = new int[shape.length];
            int position = start;
            for (int d = 0; d <= last; d++) {
                at[d] = from / strides[d] % shape[d];
                position += at[d] * steps[d];
            }
            for (int i = from; i < to; i++) {
                move.accept(position, i);
                for (int d = last; d >= 0; d--) {
                    position += steps[d];
                    if (++at[d] < shape[d]) break;
                    position -= steps[d] * shape[d];
                    at[d] = 0;
                }
            }
        });
    }

    /** Bringt einen Wert von einer Stelle der Quelle an eine Stelle des Ziels. */
    @FunctionalInterface
    private interface Move {
        void accept(int source, int target);
    }

    @FunctionalInterface
    private interface Block {
        void copy(int from, int to, Move move);
    }

    private static Tensor copy(Tensor in, int[] shape, Block block) {
        int n = Tensor.size(shape);
        IntStream blocks = IntStream.range(0, (n + BLOCK - 1) / BLOCK).parallel();
        if (in.whole()) {
            long[] from = in.longs();
            long[] out = new long[n];
            blocks.forEach(b -> block.copy(b * BLOCK, Math.min(n, (b + 1) * BLOCK), (s, t) -> out[t] = from[s]));
            return Tensor.of(out, shape);
        }
        float[] from = in.floats();
        float[] out = new float[n];
        blocks.forEach(b -> block.copy(b * BLOCK, Math.min(n, (b + 1) * BLOCK), (s, t) -> out[t] = from[s]));
        return Tensor.of(out, shape);
    }

    static Tensor transpose(Tensor in, int... order) {
        int rank = in.shape.length;
        int[] strides = Tensor.strides(in.shape);
        int[] shape = new int[rank];
        int[] steps = new int[rank];
        for (int d = 0; d < rank; d++) {
            shape[d] = in.shape[order[d]];
            steps[d] = strides[order[d]];
        }
        return walk(in, shape, steps, 0);
    }

    /** Die gemeinsame Form zweier Felder; wo eins nur einen Wert hat, gilt der fuer alle. */
    static int[] broadcast(int[] a, int... b) {
        int[] out = new int[Math.max(a.length, b.length)];
        for (int i = 1; i <= out.length; i++) {
            int x = i > a.length ? 1 : a[a.length - i];
            int y = i > b.length ? 1 : b[b.length - i];
            if (x != y && x != 1 && y != 1) throw new IllegalArgumentException(Arrays.toString(a) + " and " + Arrays.toString(b) + " don't fit together");
            out[out.length - i] = x == 1 ? y : x;
        }
        return out;
    }

    static Tensor expand(Tensor in, int... shape) {
        if (Arrays.equals(in.shape, shape)) return in;
        int[] strides = Tensor.strides(in.shape);
        int[] steps = new int[shape.length];
        int missing = shape.length - in.shape.length;
        for (int d = missing; d < shape.length; d++) steps[d] = in.shape[d - missing] == 1 ? 0 : strides[d - missing];
        return walk(in, shape, steps, 0);
    }

    /** @param wanted 0 = wie bisher, -1 = was uebrig bleibt */
    static Tensor reshape(Tensor in, int... wanted) {
        int[] shape = wanted.clone();
        int known = 1;
        int open = -1;
        for (int i = 0; i < shape.length; i++) {
            if (shape[i] == 0) shape[i] = in.shape[i];
            if (shape[i] == -1) open = i;
            else known *= shape[i];
        }
        if (open >= 0) shape[open] = in.size() / Math.max(1, known);
        return in.reshaped(shape);
    }

    static Tensor unsqueeze(Tensor in, int... axes) {
        int rank = in.shape.length + axes.length;
        int[] shape = new int[rank];
        for (int a : axes) shape[axis(a, rank)] = 1;
        int next = 0;
        for (int i = 0; i < rank; i++) if (shape[i] == 0) shape[i] = in.shape[next++];
        return in.reshaped(shape);
    }

    /** @param axes leer = alle Dimensionen mit nur einem Wert */
    static Tensor squeeze(Tensor in, int... axes) {
        int rank = in.shape.length;
        boolean[] gone = new boolean[rank];
        for (int a : axes) gone[axis(a, rank)] = true;
        int[] shape = IntStream.range(0, rank).filter(i -> axes.length == 0 ? in.shape[i] != 1 : !gone[i]).map(i -> in.shape[i]).toArray();
        return in.reshaped(shape);
    }

    static Tensor concat(List<Tensor> parts, int axis) {
        Tensor first = parts.get(0);
        int at = axis(axis, first.shape.length);
        int[] shape = first.shape.clone();
        shape[at] = parts.stream().mapToInt(p -> p.shape[at]).sum();
        int before = Tensor.size(Arrays.copyOf(shape, at));
        int after = Tensor.size(Arrays.copyOfRange(shape, at + 1, shape.length));
        Object out = first.whole() ? new long[Tensor.size(shape)] : new float[Tensor.size(shape)];
        int offset = 0;
        for (Tensor p : parts) {
            int length = p.shape[at] * after;
            Object from = first.whole() ? p.longs() : p.floats();
            for (int i = 0; i < before; i++) System.arraycopy(from, i * length, out, i * shape[at] * after + offset, length);
            offset += length;
        }
        return out instanceof long[] l ? Tensor.of(l, shape) : Tensor.of((float[]) out, shape);
    }

    /** @param axes null = der Reihe nach. @param steps null = jeder Wert */
    static Tensor slice(Tensor in, int[] starts, long[] ends, int[] axes, int... steps) {
        int rank = in.shape.length;
        int[] shape = in.shape.clone();
        int[] strides = Tensor.strides(in.shape);
        int[] moves = strides.clone();
        int start = 0;
        for (int i = 0; i < starts.length; i++) {
            int d = axes == null ? i : axis(axes[i], rank);
            int step = steps == null || steps.length == 0 ? 1 : steps[i];
            int size = in.shape[d];
            long from = starts[i] < 0 ? (long) starts[i] + size : starts[i];
            long to = ends[i] < 0 ? ends[i] + size : ends[i];
            from = Math.max(0, Math.min(step > 0 ? size : size - 1, from));
            to = Math.max(step > 0 ? 0 : -1, Math.min(size, to));
            shape[d] = (int) Math.max(0, step > 0 ? (to - from + step - 1) / step : (from - to - step - 1) / -step);
            start += (int) from * strides[d];
            moves[d] = strides[d] * step;
        }
        return walk(in, shape, moves, start);
    }

    static Tensor gather(Tensor in, Tensor indices, int axis) {
        int at = axis(axis, in.shape.length);
        int[] chosen = indices.ints();
        int size = in.shape[at];
        int after = Tensor.size(Arrays.copyOfRange(in.shape, at + 1, in.shape.length));
        int[] shape = new int[in.shape.length - 1 + indices.shape.length];
        System.arraycopy(in.shape, 0, shape, 0, at);
        System.arraycopy(indices.shape, 0, shape, at, indices.shape.length);
        System.arraycopy(in.shape, at + 1, shape, at + indices.shape.length, in.shape.length - at - 1);
        int block = chosen.length * after;
        return pick(in, shape, i -> {
            int index = chosen[i % block / after];
            return (i / block * size + (index < 0 ? index + size : index)) * after + i % after;
        });
    }

    /** Ein Rand um das Feld. @param reflect gespiegelt statt mit value gefuellt. @param pads erst alle Anfaenge, dann alle Enden */
    static Tensor pad(Tensor in, boolean reflect, float value, int... pads) {
        int rank = in.shape.length;
        int[] shape = new int[rank];
        for (int d = 0; d < rank; d++) shape[d] = in.shape[d] + pads[d] + pads[d + rank];
        int[] inside = Tensor.strides(in.shape);
        int[] outside = Tensor.strides(shape);
        float[] from = in.floats();
        float[] out = new float[Tensor.size(shape)];
        IntStream.range(0, out.length).parallel().forEach(i -> {
            int source = 0;
            for (int d = 0; d < rank; d++) {
                int p = i / outside[d] % shape[d] - pads[d];
                int size = in.shape[d];
                if (p < 0 || p >= size) {
                    if (!reflect) {
                        out[i] = value;
                        return;
                    }
                    p = p < 0 ? -p : 2 * (size - 1) - p;
                }
                source += p * inside[d];
            }
            out[i] = from[source];
        });
        return Tensor.of(out, shape);
    }

    /** Teilt in gleich grosse oder angegebene Stuecke. @param sizes leer = gleich gross */
    static List<Tensor> split(Tensor in, int axis, int parts, int... sizes) {
        int at = axis(axis, in.shape.length);
        List<Tensor> out = new java.util.ArrayList<>();
        int from = 0;
        for (int i = 0; i < parts; i++) {
            int size = sizes.length > 0 ? sizes[i] : (in.shape[at] + parts - 1) / parts;
            out.add(slice(in, new int[]{from}, new long[]{from + size}, new int[]{at}));
            from += size;
        }
        return out;
    }

    /** Holt Bloecke, deren Stelle in indices steht. @param batch so viele vordere Dimensionen gehoeren zusammen */
    static Tensor gatherNd(Tensor in, Tensor indices, int batch) {
        int depth = indices.shape[indices.shape.length - 1];
        int[] at = indices.ints();
        int[] strides = Tensor.strides(in.shape);
        int block = Tensor.size(Arrays.copyOfRange(in.shape, batch + depth, in.shape.length));
        int batches = Tensor.size(Arrays.copyOf(in.shape, batch));
        int perBatch = at.length / depth / batches;
        int batchSize = in.size() / batches;
        int[] shape = IntStream.concat(Arrays.stream(indices.shape, 0, indices.shape.length - 1), Arrays.stream(in.shape, batch + depth, in.shape.length)).toArray();
        return pick(in, shape, i -> {
            int tuple = i / block;
            int source = tuple / perBatch * batchSize + i % block;
            for (int d = 0; d < depth; d++) {
                int index = at[tuple * depth + d];
                source += (index < 0 ? index + in.shape[batch + d] : index) * strides[batch + d];
            }
            return source;
        });
    }

    /** Eine Kopie, in der einzelne Bloecke ersetzt sind. */
    static Tensor scatterNd(Tensor in, Tensor indices, Tensor updates) {
        int depth = indices.shape[indices.shape.length - 1];
        int[] at = indices.ints();
        int[] strides = Tensor.strides(in.shape);
        int block = Tensor.size(Arrays.copyOfRange(in.shape, depth, in.shape.length));
        Object out = in.whole() ? in.longs().clone() : in.floats().clone();
        Object from = in.whole() ? updates.longs() : updates.floats();
        for (int t = 0; t < at.length / depth; t++) {
            int target = 0;
            for (int d = 0; d < depth; d++) target += Math.floorMod(at[t * depth + d], in.shape[d]) * strides[d];
            System.arraycopy(from, t * block, out, target, block);
        }
        return out instanceof long[] l ? Tensor.of(l, in.shape) : Tensor.of((float[]) out, in.shape);
    }
}
