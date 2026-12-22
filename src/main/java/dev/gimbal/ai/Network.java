package dev.gimbal.ai;

import dev.gimbal.ai.OnnxFile.Node;
import dev.gimbal.ai.OpenCl.Picture;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

/**
 * Fuehrt ein Modell aus, ganz in Java. Grosse Faltungen und was direkt an ihnen haengt, laufen auf der Grafikkarte, wenn
 * es eine gibt; alles andere auf dem Prozessor. Beides liefert dasselbe Ergebnis. Nur ein Lauf gleichzeitig.
 */
final class Network implements AutoCloseable {
    /** Kleinere Faltungen sind auf dem Prozessor fertig, bevor die Zahlen auf der Karte sind. */
    private static final long WORTH_IT = 20_000_000;
    private static final Set<String> SHAPE_ONLY = Set.of("Shape", "ConstantOfShape", "Range");

    private final List<Node> nodes = new ArrayList<>();
    private final Map<String, Tensor> constants;
    private final List<String> inputs;
    private final List<String> outputs;
    /** null = nur der Prozessor. */
    private final OpenCl card;
    private final Map<Tensor, OpenCl.Weights> onCard = new IdentityHashMap<>();
    /** Wie oft ein Zwischenergebnis noch gebraucht wird; danach wird sein Speicher frei. */
    private final Map<String, Integer> uses = new HashMap<>();
    /** Aufwand je Schritt, damit der Fortschritt gleichmaessig laeuft; aus dem vorigen Lauf. */
    private long[] costs;

    /** @param card null = nur der Prozessor */
    Network(OnnxFile file, OpenCl card) {
        this.card = card;
        constants = new HashMap<>(file.constants());
        inputs = file.inputs();
        outputs = file.outputs();
        // Was nur von festen Zahlen abhaengt, gleich ausrechnen
        for (Node n : file.nodes()) {
            if (!SHAPE_ONLY.contains(n.op()) && n.inputs().stream().allMatch(i -> i.isEmpty() || constants.containsKey(i)) || "Constant".equals(n.op())) {
                List<Tensor> done = compute(n, constants);
                for (int i = 0; i < done.size(); i++) constants.put(n.outputs().get(i), done.get(i));
            } else {
                nodes.add(n);
            }
        }
        for (Node n : nodes) for (String i : n.inputs()) uses.merge(i, 1, Integer::sum);
        for (String o : outputs) uses.merge(o, 1, Integer::sum);
        Set<String> needed = new HashSet<>(uses.keySet());
        constants.keySet().retainAll(needed);
    }

    static Network load(Path file, OpenCl card) throws IOException {
        return new Network(OnnxFile.read(file), card);
    }

    List<String> inputs() {
        return inputs;
    }

    /**
     * Rechnet einmal durch. Blockiert.
     *
     * @param progress Anteil, der fertig ist, von 0 bis 1
     * @throws CancellationException sobald cancelled wahr ist
     */
    Map<String, Tensor> run(Map<String, Tensor> given, DoubleConsumer progress, BooleanSupplier cancelled) {
        Map<String, Tensor> values = new HashMap<>(constants);
        values.putAll(given);
        Map<String, Integer> left = new HashMap<>(uses);
        long[] spent = new long[nodes.size()];
        double total = costs == null ? nodes.size() : Arrays.stream(costs).sum();
        double done = 0;
        try {
            for (int i = 0; i < nodes.size(); i++) {
                if (cancelled.getAsBoolean()) throw new CancellationException();
                Node n = nodes.get(i);
                long start = System.nanoTime();
                List<Tensor> made = compute(n, values);
                for (int k = 0; k < made.size(); k++) values.put(n.outputs().get(k), made.get(k));
                for (String name : n.inputs()) free(name, values, left);
                spent[i] = System.nanoTime() - start;
                done += costs == null ? 1 : costs[i];
                progress.accept(Math.min(1, done / total));
            }
            costs = spent;
            Map<String, Tensor> out = new HashMap<>();
            for (String name : outputs) {
                Tensor t = values.get(name);
                if (!t.whole()) t.floats(); // von der Karte holen, bevor sie aufgeraeumt wird
                out.put(name, t);
            }
            return out;
        } finally {
            values.values().forEach(Tensor::release);
        }
    }

    private void free(String name, Map<String, Tensor> values, Map<String, Integer> left) {
        if (left.merge(name, -1, Integer::sum) > 0 || constants.containsKey(name)) return;
        Tensor gone = values.remove(name);
        // Umgeformte Felder teilen sich denselben Speicher; frei wird nur, was niemand sonst haelt
        if (gone != null && gone.picture() != null && values.values().stream().noneMatch(t -> t.picture() == gone.picture())) gone.release();
    }

    @Override
    public void close() {
        onCard.values().forEach(OpenCl.Weights::close);
        onCard.clear();
    }

    // ---------------------------------------------------------------- Ein Schritt

    private List<Tensor> compute(Node n, Map<String, Tensor> values) {
        Tensor[] in = n.inputs().stream().map(values::get).toArray(Tensor[]::new);
        try {
            if ("Split".equals(n.op())) return Shapes.split(in[0], (int) n.number("axis", 0), n.outputs().size(), in.length > 1 && in[1] != null ? in[1].ints() : n.numbers("split"));
            Tensor fast = card == null ? null : onCard(n, in);
            return List.of(fast == null ? compute(n, in) : fast);
        } catch (IllegalArgumentException | IndexOutOfBoundsException | NullPointerException e) {
            throw new IllegalStateException("Step " + n.op() + " " + n.outputs() + " with " + Arrays.stream(in).map(t -> t == null ? "-" : Arrays.toString(t.shape)).toList(), e);
        }
    }

    private static Tensor compute(Node n, Tensor... in) {
        return switch (n.op()) {
            case "Constant" -> (Tensor) n.attributes().get("value");
            case "Identity" -> in[0];
            case "Conv" -> {
                Convolution c = Convolution.of(n, in[1].shape);
                float[] out = c.run(in[0].floats(), in[0].shape[2], in[0].shape[3], in[1].floats(), in.length > 2 && in[2] != null ? in[2].floats() : null);
                yield Tensor.of(out, 1, c.outputs(), c.outHeight(in[0].shape[2]), c.outWidth(in[0].shape[3]));
            }
            case "ConvTranspose" -> Convolution.of(n, in[1].shape).spread(in[0], in[1].floats(), in.length > 2 && in[2] != null ? in[2].floats() : null, n.numbers("output_padding", 0, 0));
            case "BatchNormalization" -> {
                float[][] f = Numbers.normalization(in[1].floats(), in[2].floats(), in[3].floats(), in[4].floats(), n.fraction("epsilon", 1e-5f));
                yield Numbers.shift(in[0], f[0], f[1]);
            }
            case "LayerNormalization" -> Numbers.normalizeRows(in[0], in[1].floats(), in.length > 2 && in[2] != null ? in[2].floats() : null, n.fraction("epsilon", 1e-5f));
            case "MatMul", "Einsum" -> Numbers.multiply(in[0], in[1]);
            case "Softmax" -> Numbers.softmax(in[0]);
            case "MaxPool" -> Numbers.maxPool(in[0], n.numbers("kernel_shape")[0], n.numbers("strides", 1)[0]);
            case "GlobalAveragePool" -> Numbers.average(in[0]);
            case "Resize" -> {
                int[] to = target(in[0], in);
                yield Numbers.resize(in[0], "linear".equals(n.text("mode", "nearest")), to[0], to[1]);
            }
            case "Cast" -> cast(in[0], n.number("to", 1));
            case "Add", "Sub", "Mul", "Div", "Mod", "Equal", "Sum" -> two(n.op(), in);
            case "Where" -> Numbers.where(in[0], in[1], in[2]);
            case "Relu", "LeakyRelu", "PRelu", "Sigmoid", "Sqrt", "Sin", "Cos", "Neg", "Erf", "Floor", "Not", "Clip" -> one(n, in);
            default -> shape(n, in);
        };
    }

    private static Tensor two(String op, Tensor... in) {
        Tensor out = in[0];
        for (int i = 1; i < in.length; i++) {
            out = switch (op) {
                case "Sub" -> Numbers.both(out, in[i], (a, b) -> a - b, (a, b) -> a - b);
                case "Mul" -> Numbers.both(out, in[i], (a, b) -> a * b, (a, b) -> a * b);
                case "Div" -> Numbers.both(out, in[i], (a, b) -> a / b, (a, b) -> a / b);
                case "Mod" -> Numbers.both(out, in[i], (a, b) -> a % b, Math::floorMod);
                case "Equal" -> cast(Numbers.both(out, in[i], (a, b) -> a == b ? 1 : 0, (a, b) -> a == b ? 1 : 0), 7);
                default -> Numbers.both(out, in[i], Float::sum, Long::sum);
            };
        }
        return out;
    }

    private static Tensor one(Node n, Tensor... in) {
        Tensor x = in[0];
        return switch (n.op()) {
            case "Relu" -> Numbers.each(x, v -> v < 0 ? 0 : v);
            case "LeakyRelu" -> {
                float slope = n.fraction("alpha", 0.01f);
                yield Numbers.each(x, v -> v < 0 ? v * slope : v);
            }
            case "PRelu" -> Numbers.both(x, in[1], (v, slope) -> v < 0 ? v * slope : v, (a, b) -> a);
            case "Sigmoid" -> Numbers.each(x, Numbers::sigmoid);
            case "Sqrt" -> Numbers.each(x, v -> (float) Math.sqrt(v));
            case "Sin" -> Numbers.each(x, v -> (float) Math.sin(v));
            case "Cos" -> Numbers.each(x, v -> (float) Math.cos(v));
            case "Neg" -> x.whole() ? Numbers.both(Tensor.of(new long[]{0}, 1), x, (a, b) -> a - b, (a, b) -> a - b) : Numbers.each(x, v -> -v);
            case "Erf" -> Numbers.each(x, Numbers::erf);
            case "Floor" -> Numbers.each(x, v -> (float) Math.floor(v));
            case "Not" -> Tensor.of(Arrays.stream(x.longs()).map(v -> 1 - v).toArray(), x.shape);
            default -> { // Clip
                Tensor low = in.length > 1 ? in[1] : null;
                Tensor high = in.length > 2 ? in[2] : null;
                if (x.whole()) {
                    long a = low == null ? Long.MIN_VALUE : low.longs()[0];
                    long b = high == null ? Long.MAX_VALUE : high.longs()[0];
                    yield Tensor.of(Arrays.stream(x.longs()).map(v -> Math.max(a, Math.min(b, v))).toArray(), x.shape);
                }
                float a = low == null ? Float.NEGATIVE_INFINITY : low.floats()[0];
                float b = high == null ? Float.POSITIVE_INFINITY : high.floats()[0];
                yield Numbers.each(x, v -> Math.max(a, Math.min(b, v)));
            }
        };
    }

    private static Tensor cast(Tensor x, long type) {
        if (OnnxFile.fractional(type)) {
            if (!x.whole()) return x;
            long[] from = x.longs();
            float[] out = new float[from.length];
            for (int i = 0; i < out.length; i++) out[i] = from[i];
            return Tensor.of(out, x.shape);
        }
        if (x.whole()) return x;
        float[] from = x.floats();
        long[] out = new long[from.length];
        for (int i = 0; i < out.length; i++) out[i] = (long) from[i];
        return Tensor.of(out, x.shape);
    }

    private static Tensor shape(Node n, Tensor... in) {
        int axis = (int) n.number("axis", 0);
        return switch (n.op()) {
            case "Shape" -> Tensor.of(Arrays.stream(in[0].shape).asLongStream().toArray(), in[0].shape.length);
            case "Reshape" -> Shapes.reshape(in[0], in[1].ints());
            case "Transpose" -> Shapes.transpose(in[0], n.numbers("perm"));
            case "Unsqueeze" -> Shapes.unsqueeze(in[0], in.length > 1 && in[1] != null ? in[1].ints() : n.numbers("axes"));
            case "Squeeze" -> Shapes.squeeze(in[0], in.length > 1 && in[1] != null ? in[1].ints() : n.numbers("axes"));
            case "Concat" -> Shapes.concat(List.of(in), axis);
            case "Gather" -> Shapes.gather(in[0], in[1], axis);
            case "GatherND" -> Shapes.gatherNd(in[0], in[1], (int) n.number("batch_dims", 0));
            case "ScatterND" -> Shapes.scatterNd(in[0], in[1], in[2]);
            case "Expand" -> Shapes.expand(in[0], Shapes.broadcast(in[0].shape, in[1].ints()));
            case "Slice" -> Shapes.slice(in[0], in[1].ints(), in[2].longs(), in.length > 3 && in[3] != null ? in[3].ints() : null, in.length > 4 && in[4] != null ? in[4].ints() : null);
            case "Pad" -> Shapes.pad(in[0], "reflect".equals(n.text("mode", "constant")), in.length > 2 && in[2] != null ? in[2].floats()[0] : 0, in[1].ints());
            case "Range" -> {
                boolean whole = in[0].whole();
                double from = whole ? in[0].longs()[0] : in[0].floats()[0];
                double to = whole ? in[1].longs()[0] : in[1].floats()[0];
                double step = whole ? in[2].longs()[0] : in[2].floats()[0];
                int count = (int) Math.max(0, Math.ceil((to - from) / step));
                Tensor t = Tensor.of(java.util.stream.IntStream.range(0, count).mapToLong(i -> (long) (from + i * step)).toArray(), count);
                if (whole) yield t;
                float[] out = new float[count];
                for (int i = 0; i < count; i++) out[i] = (float) (from + i * step);
                yield Tensor.of(out, count);
            }
            case "ConstantOfShape" -> {
                int[] shape = in[0].ints();
                Tensor value = n.attributes().get("value") instanceof Tensor t ? t : Tensor.of(new float[]{0}, 1);
                yield Shapes.pick(value, shape, i -> 0);
            }
            default -> throw new IllegalArgumentException("Gimbal doesn't know the step " + n.op());
        };
    }

    /** Hoehe und Breite nach dem Aendern der Groesse: als Faktoren oder als fertige Zahlen. */
    private static int[] target(Tensor picture, Tensor... in) {
        if (in.length > 3 && in[3] != null) return Arrays.copyOfRange(in[3].ints(), 2, 4);
        float[] f = in[2].floats();
        return new int[]{(int) Math.floor(picture.shape[2] * f[2]), (int) Math.floor(picture.shape[3] * f[3])};
    }

    // ---------------------------------------------------------------- Auf der Grafikkarte

    /** @return null, wenn dieser Schritt nicht auf die Karte passt oder sich dort nicht lohnt */
    private Tensor onCard(Node n, Tensor... in) {
        if (in.length == 0 || in[0] == null || in[0].whole() || in[0].shape.length != 4 || in[0].shape[0] != 1) return null;
        if ("Conv".equals(n.op())) return convolve(n, in);
        // Alles andere nur, wenn das Bild sowieso schon dort liegt
        Picture p = in[0].picture();
        if (p == null) return null;
        Picture out = switch (n.op()) {
            case "Relu" -> card.leaky(p, 0);
            case "LeakyRelu" -> card.leaky(p, n.fraction("alpha", 0.01f));
            case "PRelu" -> in[1].size() == p.channels ? card.prelu(p, in[1].floats()) : null;
            case "BatchNormalization" -> {
                float[][] f = Numbers.normalization(in[1].floats(), in[2].floats(), in[3].floats(), in[4].floats(), n.fraction("epsilon", 1e-5f));
                yield card.shift(p, f[0], f[1]);
            }
            case "Mul" -> in[1].size() == 1 ? card.scale(p, in[1].floats()[0]) : null;
            case "Add" -> in[1].picture() != null && Arrays.equals(in[0].shape, in[1].shape) ? card.add(p, 1, in[1].picture()) : null;
            case "Concat" -> concat(n, in);
            case "Resize" -> {
                int[] to = target(in[0], in);
                boolean whole = to[0] % p.height == 0 && to[1] % p.width == 0 && to[0] / p.height == to[1] / p.width;
                yield whole && "nearest".equals(n.text("mode", "nearest")) ? card.enlarge(p, to[0] / p.height) : null;
            }
            default -> null;
        };
        return out == null ? null : Tensor.of(out, 1, out.channels, out.height, out.width);
    }

    private Tensor convolve(Node n, Tensor... in) {
        Convolution c = Convolution.of(n, in[1].shape);
        int h = in[0].shape[2];
        int w = in[0].shape[3];
        if (c.groups() != 1 || in[0].picture() == null && c.work(h, w) < WORTH_IT) return null;
        if (in[0].picture() == null) in[0].keep(card.upload(in[0].floats(), in[0].shape[1], h, w));
        OpenCl.Weights weights = onCard.computeIfAbsent(in[1], t -> card.new Weights(t.floats(), in.length > 2 && in[2] != null ? in[2].floats() : null, c));
        Picture out = card.convolve(in[0].picture(), weights, c);
        return Tensor.of(out, 1, out.channels, out.height, out.width);
    }

    private Picture concat(Node n, Tensor... in) {
        if (n.number("axis", 0) != 1) return null;
        List<Picture> parts = Arrays.stream(in).map(Tensor::picture).toList();
        for (int i = 0; i < parts.size(); i++) if (parts.get(i) == null || i < parts.size() - 1 && parts.get(i).channels % 4 != 0) return null;
        return card.concat(parts);
    }
}
