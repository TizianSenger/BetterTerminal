package dev.gimbal.ai;

import dev.gimbal.ai.OnnxFile.Node;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Die Recheneinheit an kleinen, von Hand nachgerechneten Netzen; Prozessor und Grafikkarte muessen uebereinstimmen. */
class NetworkTest {
    private static Tensor f(int[] shape, float... v) {
        return Tensor.of(v, shape);
    }

    private static Tensor l(long... v) {
        return Tensor.of(v, v.length);
    }

    private static int[] s(int... shape) {
        return shape;
    }

    private static Tensor random(long seed, int... shape) {
        Random r = new Random(seed);
        float[] v = new float[Tensor.size(shape)];
        for (int i = 0; i < v.length; i++) v[i] = (float) r.nextGaussian();
        return Tensor.of(v, shape);
    }

    /** Ein einzelner Schritt; die Eingaben sind keine festen Zahlen, damit er wirklich beim Lauf gerechnet wird. */
    private static Tensor step(String op, Map<String, Object> attributes, Tensor... in) {
        Map<String, Tensor> given = new HashMap<>();
        for (int i = 0; i < in.length; i++) if (in[i] != null) given.put("i" + i, in[i]);
        List<String> names = java.util.stream.IntStream.range(0, in.length).mapToObj(i -> in[i] == null ? "" : "i" + i).toList();
        try (Network n = new Network(new OnnxFile(List.of(new Node(op, names, List.of("o"), attributes)), Map.of(), List.copyOf(given.keySet()), List.of("o")), null)) {
            return n.run(given, p -> { }, () -> false).get("o");
        }
    }

    private static void assertFloats(Tensor actual, int[] shape, float... expected) {
        assertArrayEquals(shape, actual.shape, Arrays.toString(actual.shape));
        assertArrayEquals(expected, actual.floats(), 1e-5f);
    }

    private static void assertLongs(Tensor actual, int[] shape, long... expected) {
        assertArrayEquals(shape, actual.shape, Arrays.toString(actual.shape));
        assertArrayEquals(expected, actual.longs());
    }

    @Test
    void convolves() {
        Tensor picture = f(s(1, 1, 3, 3), 1, 2, 3, 4, 5, 6, 7, 8, 9);
        assertFloats(step("Conv", Map.of(), picture, f(s(1, 1, 2, 2), 1, 0, 0, 1), f(s(1), 10)), s(1, 1, 2, 2), 16, 18, 22, 24);
        assertFloats(step("Conv", Map.of("pads", new long[]{1, 1, 1, 1}, "strides", new long[]{2, 2}), picture, f(s(1, 1, 3, 3), 0, 0, 0, 0, 1, 0, 0, 0, 1)), s(1, 1, 2, 2), 6, 3, 7, 9);
        assertFloats(step("Conv", Map.of("dilations", new long[]{2, 2}), picture, f(s(1, 1, 2, 2), 1, 1, 1, 1)), s(1, 1, 1, 1), 20);
        Tensor two = f(s(1, 2, 1, 2), 1, 2, 3, 4);
        assertFloats(step("Conv", Map.of("group", 2L), two, f(s(2, 1, 1, 1), 10, 100)), s(1, 2, 1, 2), 10, 20, 300, 400);
        assertFloats(step("Conv", Map.of(), two, f(s(1, 2, 1, 1), 1, 1)), s(1, 1, 1, 2), 4, 6);
        // Vergroessern: Jeder Wert verteilt sich auf ein Quadrat
        assertFloats(step("ConvTranspose", Map.of("strides", new long[]{2, 2}), f(s(1, 1, 1, 2), 1, 2), f(s(1, 1, 2, 2), 1, 1, 1, 1), f(s(1), 5)), s(1, 1, 2, 4), 6, 6, 7, 7, 6, 6, 7, 7);
        assertArrayEquals(s(1, 1, 6, 6), step("ConvTranspose", Map.of("strides", new long[]{2, 2}, "pads", new long[]{1, 1, 1, 1}, "output_padding", new long[]{1, 1}),
                picture, f(s(1, 1, 3, 3), new float[9])).shape);
    }

    @Test
    void calculates() {
        Tensor x = f(s(1, 2, 1, 2), 1, -2, 3, -4);
        assertFloats(step("Add", Map.of(), x, f(s(), 1)), x.shape, 2, -1, 4, -3);
        assertFloats(step("Sub", Map.of(), f(s(1), 1), x), x.shape, 0, 3, -2, 5);
        assertFloats(step("Mul", Map.of(), x, f(s(2, 1, 1), 10, 100)), x.shape, 10, -20, 300, -400);
        assertFloats(step("Div", Map.of(), x, f(s(1, 1, 1, 2), 1, 2)), x.shape, 1, -1, 3, -2);
        assertFloats(step("Sum", Map.of(), x, x, x), x.shape, 3, -6, 9, -12);
        assertLongs(step("Mod", Map.of(), l(5, -1, 7), l(3)), s(3), 2, 2, 1);
        assertLongs(step("Equal", Map.of(), l(1, 2), l(1, 3)), s(2), 1, 0);
        assertLongs(step("Equal", Map.of(), f(s(2), 1, 2), f(s(2), 1, 3)), s(2), 1, 0);
        assertLongs(step("Div", Map.of(), l(7, 9), l(2)), s(2), 3, 4);
        assertFloats(step("Relu", Map.of(), x), x.shape, 1, 0, 3, 0);
        assertFloats(step("LeakyRelu", Map.of("alpha", 0.5f), x), x.shape, 1, -1, 3, -2);
        assertFloats(step("PRelu", Map.of(), x, f(s(2, 1, 1), 0.5f, 0.25f)), x.shape, 1, -1, 3, -1);
        assertFloats(step("Neg", Map.of(), x), x.shape, -1, 2, -3, 4);
        assertLongs(step("Neg", Map.of(), l(1, -2)), s(2), -1, 2);
        assertLongs(step("Not", Map.of(), l(1, 0)), s(2), 0, 1);
        assertFloats(step("Clip", Map.of(), x, f(s(), -1), f(s(), 2)), x.shape, 1, -1, 2, -1);
        assertLongs(step("Clip", Map.of(), l(-5, 5), l(0), null), s(2), 0, 5);
        assertFloats(step("Sigmoid", Map.of(), f(s(1), 0)), s(1), 0.5f);
        assertFloats(step("Erf", Map.of(), f(s(3), 0, 0.5f, -2)), s(3), 0, 0.5204999f, -0.9953223f);
        assertFloats(step("Sqrt", Map.of(), f(s(1), 9)), s(1), 3);
        assertFloats(step("Sin", Map.of(), f(s(1), 1)), s(1), 0.841471f);
        assertFloats(step("Cos", Map.of(), f(s(1), 1)), s(1), 0.5403023f);
        assertFloats(step("Floor", Map.of(), f(s(2), 1.7f, -1.2f)), s(2), 1, -2);
        assertFloats(step("Cast", Map.of("to", 1L), l(3)), s(1), 3);
        assertLongs(step("Cast", Map.of("to", 7L), f(s(2), 3.9f, -3.9f)), s(2), 3, -3);
        assertFloats(step("Where", Map.of(), l(1, 0), f(s(2), 1, 2), f(s(1), 9)), s(2), 1, 9);
        assertLongs(step("Where", Map.of(), l(1, 0), l(1, 2), l(8, 9)), s(2), 1, 9);
        assertFloats(step("MatMul", Map.of(), f(s(2, 2), 1, 2, 3, 4), f(s(2, 1), 5, 6)), s(2, 1), 17, 39);
        assertFloats(step("MatMul", Map.of(), f(s(2, 1, 2), 1, 2, 3, 4), f(s(2, 2, 1), 5, 6, 7, 8)), s(2, 1, 1), 17, 53);
        assertFloats(step("MatMul", Map.of(), f(s(1, 2), 1, 2), f(s(2, 2, 1), 5, 6, 7, 8)), s(2, 1, 1), 17, 23);
        assertFloats(step("Softmax", Map.of(), f(s(1, 2), 1000, 1000)), s(1, 2), 0.5f, 0.5f);
        assertFloats(step("BatchNormalization", Map.of("epsilon", 0f), x, f(s(2), 1, 2), f(s(2), 0, 1), f(s(2), 1, 1), f(s(2), 4, 1)), x.shape, 0, -1.5f, 5, -9);
        assertFloats(step("LayerNormalization", Map.of("epsilon", 0f), f(s(1, 2), 1, 3), f(s(2), 1, 2), f(s(2), 0, 5)), s(1, 2), -1, 7);
        assertFloats(step("GlobalAveragePool", Map.of(), x), s(1, 2, 1, 1), -0.5f, -0.5f);
        assertFloats(step("MaxPool", Map.of("kernel_shape", new long[]{2, 2}, "strides", new long[]{2, 2}), f(s(1, 1, 2, 4), 1, 2, 3, 4, 5, 6, 7, 1)), s(1, 1, 1, 2), 6, 7);
        assertFloats(step("Resize", Map.of("mode", "nearest"), x, null, f(s(4), 1, 1, 2, 2)), s(1, 2, 2, 4), 1, 1, -2, -2, 1, 1, -2, -2, 3, 3, -4, -4, 3, 3, -4, -4);
        assertFloats(step("Resize", Map.of("mode", "linear"), f(s(1, 1, 1, 2), 0, 2), null, null, l(1, 1, 1, 3)), s(1, 1, 1, 3), 0, 1, 2);
    }

    @Test
    void rearranges() {
        Tensor x = f(s(2, 3), 1, 2, 3, 4, 5, 6);
        assertFloats(step("Transpose", Map.of("perm", new long[]{1, 0}), x), s(3, 2), 1, 4, 2, 5, 3, 6);
        assertFloats(step("Reshape", Map.of(), x, l(0, -1, 1)), s(2, 3, 1), 1, 2, 3, 4, 5, 6);
        assertFloats(step("Unsqueeze", Map.of(), x, l(0, -1)), s(1, 2, 3, 1), 1, 2, 3, 4, 5, 6);
        assertFloats(step("Squeeze", Map.of(), f(s(1, 2, 1), 1, 2)), s(2), 1, 2);
        assertFloats(step("Squeeze", Map.of("axes", new long[]{0}), f(s(1, 2, 1), 1, 2)), s(2, 1), 1, 2);
        assertFloats(step("Concat", Map.of("axis", 1L), x, f(s(2, 1), 7, 8)), s(2, 4), 1, 2, 3, 7, 4, 5, 6, 8);
        assertLongs(step("Concat", Map.of("axis", 0L), l(1), l(2, 3)), s(3), 1, 2, 3);
        assertFloats(step("Gather", Map.of("axis", 1L), x, l(2, -3)), s(2, 2), 3, 1, 6, 4);
        assertFloats(step("Gather", Map.of(), x, Tensor.of(new long[]{1})), s(3), 4, 5, 6);
        assertFloats(step("Slice", Map.of(), x, l(1), l(Long.MAX_VALUE), l(1)), s(2, 2), 2, 3, 5, 6);
        assertFloats(step("Slice", Map.of(), x, l(-1), l(Long.MIN_VALUE + 9), l(1), l(-2)), s(2, 2), 3, 1, 6, 4);
        assertFloats(step("Expand", Map.of(), f(s(2, 1), 1, 2), l(1, 2, 2)), s(1, 2, 2), 1, 1, 2, 2);
        assertFloats(step("Pad", Map.of("mode", "reflect"), f(s(1, 3), 1, 2, 3), l(0, 2, 0, 1)), s(1, 6), 3, 2, 1, 2, 3, 2);
        assertFloats(step("Pad", Map.of(), f(s(1, 1), 1), l(0, 1, 0, 0), f(s(), 9)), s(1, 2), 9, 1);
        assertFloats(step("GatherND", Map.of("batch_dims", 1L), x, Tensor.of(new long[]{2, 0}, 2, 1)), s(2), 3, 4);
        assertFloats(step("GatherND", Map.of(), x, Tensor.of(new long[]{1}, 1, 1)), s(1, 3), 4, 5, 6);
        assertFloats(step("ScatterND", Map.of(), x, Tensor.of(new long[]{0}, 1, 1), f(s(1, 3), 7, 8, 9)), x.shape, 7, 8, 9, 4, 5, 6);
        assertLongs(step("ScatterND", Map.of(), l(1, 2), Tensor.of(new long[]{-1}, 1, 1), l(5)), s(2), 1, 5);
        assertLongs(step("Shape", Map.of(), x), s(2), 2, 3);
        assertLongs(step("Range", Map.of(), Tensor.of(new long[]{1}), Tensor.of(new long[]{7}), Tensor.of(new long[]{3})), s(2), 1, 4);
        assertFloats(step("Range", Map.of(), f(s(), 0), f(s(), 1), f(s(), 0.5f)), s(2), 0, 0.5f);
        assertFloats(step("ConstantOfShape", Map.of("value", f(s(1), 7)), l(2)), s(2), 7, 7);
        assertSame(Shapes.expand(x, 2, 3), x);
        // Grosse Felder gehen in Bloecken ueber mehrere Kerne
        Tensor big = random(1, 7, 100, 200);
        assertArrayEquals(big.floats(), Shapes.transpose(Shapes.transpose(big, 2, 0, 1), 1, 2, 0).floats());
        List<Tensor> parts = Shapes.split(big, 1, 2, 30, 70);
        assertArrayEquals(big.floats(), Shapes.concat(parts, 1).floats());
    }

    /** Alles, was die Karte kann, in einem Netz hintereinander. */
    private static OnnxFile everything() {
        Map<String, Tensor> c = new HashMap<>(Map.of("w1", random(2, 8, 3, 3, 3), "b1", random(3, 8), "w2", random(4, 6, 8, 3, 3), "slopes", random(5, 8, 1, 1),
                "half", f(s(), 0.5f), "sizes", f(s(4), 1, 1, 2, 2), "w3", random(6, 5, 22, 1, 1)));
        c.putAll(Map.of("scale", random(7, 6), "offset", random(8, 6), "mean", random(9, 6), "variance", f(s(6), 1, 2, 3, 4, 5, 6)));
        Map<String, Object> pads = Map.of("pads", new long[]{1, 1, 1, 1});
        return new OnnxFile(List.of(
                new Node("Conv", List.of("in", "w1", "b1"), List.of("a"), pads),
                new Node("PRelu", List.of("a", "slopes"), List.of("b"), Map.of()),
                new Node("LeakyRelu", List.of("a"), List.of("c"), Map.of("alpha", 0.2f)),
                new Node("Mul", List.of("c", "half"), List.of("d"), Map.of()),
                new Node("Add", List.of("b", "d"), List.of("e"), Map.of()),
                new Node("Conv", List.of("e", "w2"), List.of("g"), pads),
                new Node("BatchNormalization", List.of("g", "scale", "offset", "mean", "variance"), List.of("h"), Map.of()),
                new Node("Relu", List.of("h"), List.of("i"), Map.of()),
                new Node("Identity", List.of("i"), List.of("same"), Map.of()),
                new Node("Concat", List.of("e", "a", "same"), List.of("j"), Map.of("axis", 1L)),
                new Node("Resize", List.of("j", "", "sizes"), List.of("k"), Map.of("mode", "nearest")),
                new Node("Conv", List.of("k", "w3"), List.of("out"), Map.of("strides", new long[]{2, 1}))), c, List.of("in"), List.of("out"));
    }

    @Test
    void cardAndProcessorAgree() {
        OpenCl card = OpenCl.open().orElse(null);
        assumeTrue(card != null, "keine Grafikkarte zum Rechnen");
        assertFalse(card.name().isBlank());
        Tensor in = random(10, 1, 3, 200, 180);
        try (Network slow = new Network(everything(), null); Network fast = new Network(everything(), card)) {
            Tensor a = slow.run(Map.of("in", in), p -> { }, () -> false).get("out");
            for (int turn = 0; turn < 2; turn++) { // beim zweiten Mal liegen die Gewichte schon auf der Karte
                Tensor b = fast.run(Map.of("in", Tensor.of(in.floats(), in.shape)), p -> { }, () -> false).get("out");
                assertArrayEquals(s(1, 5, 200, 360), b.shape);
                assertArrayEquals(a.floats(), b.floats(), 2e-3f);
            }
        } finally {
            card.close();
        }
    }

    @Test
    void reportsProgressAndStops() {
        try (Network n = new Network(everything(), null)) {
            Map<String, Tensor> in = Map.of("in", random(1, 1, 3, 20, 20));
            double[] last = {0};
            for (int turn = 0; turn < 2; turn++) {
                last[0] = 0;
                n.run(in, p -> {
                    assertTrue(p >= last[0]);
                    last[0] = p;
                }, () -> false);
                assertEquals(1, last[0], 1e-9);
            }
            assertThrows(CancellationException.class, () -> n.run(in, p -> { }, () -> true));
            assertEquals(List.of("in"), n.inputs());
        }
        String message = assertThrows(IllegalStateException.class, () -> step("GibtEsNicht", Map.of(), f(s(1), 1))).getMessage();
        assertTrue(message.contains("GibtEsNicht"), message);
        assertThrows(IllegalStateException.class, () -> step("Add", Map.of(), f(s(2), 1, 2), f(s(3), 1, 2, 3)));
        assertThrows(IllegalStateException.class, () -> l(1).floats());
        assertThrows(IllegalStateException.class, () -> f(s(1), 1).longs());
        assertThrows(IllegalArgumentException.class, () -> f(s(3), 1));
    }

    // ---------------------------------------------------------------- Dateien

    /** Schreibt das Protobuf-Format von Hand. */
    private static final class Message {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        private void varint(long v) {
            long rest = v;
            while ((rest & ~0x7FL) != 0) {
                out.write((int) (rest & 0x7F | 0x80));
                rest >>>= 7;
            }
            out.write((int) rest);
        }

        Message number(int field, long v) {
            varint((long) field << 3);
            varint(v);
            return this;
        }

        Message bytes(int field, byte... v) {
            varint((long) field << 3 | 2);
            varint(v.length);
            out.writeBytes(v);
            return this;
        }

        Message text(int field, String v) {
            return bytes(field, v.getBytes(StandardCharsets.UTF_8));
        }

        Message fraction(int field, float v) {
            varint((long) field << 3 | 5);
            out.writeBytes(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(v).array());
            return this;
        }

        Message part(int field, Message m) {
            return bytes(field, m.out.toByteArray());
        }
    }

    private static Message tensor(String name, int type, byte[] raw, long... dims) {
        Message m = new Message();
        for (long d : dims) m.number(1, d);
        return m.number(2, type).text(8, name).bytes(9, raw);
    }

    @Test
    void readsModelFiles(@TempDir Path dir) throws Exception {
        byte[] halves = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putShort(Float.floatToFloat16(1.5f)).putShort(Float.floatToFloat16(-2)).array();
        byte[] floats = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putFloat(3).putFloat(4).array();
        byte[] doubles = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).putDouble(3).putDouble(4).array();
        byte[] longs = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(-7).array();
        byte[] ints = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(-8).array();
        Message graph = new Message()
                .part(1, new Message().text(1, "x").text(1, "halb").text(2, "y").text(4, "Mul"))
                .part(1, new Message().text(1, "y").text(2, "z").text(4, "Probe")
                        .part(5, new Message().text(1, "alpha").fraction(2, 0.25f))
                        .part(5, new Message().text(1, "axis").number(3, -1))
                        .part(5, new Message().text(1, "mode").text(4, "nearest"))
                        .part(5, new Message().text(1, "pads").number(8, 1).number(8, 2))
                        .part(5, new Message().text(1, "gepackt").bytes(8, (byte) 5, (byte) 6))
                        .part(5, new Message().text(1, "value").part(5, tensor("", 7, longs, 1))))
                .part(5, tensor("halb", 10, halves, 2)).part(5, tensor("ganz", 1, floats, 2)).part(5, tensor("genau", 11, doubles, 2)).part(5, tensor("int", 6, ints, 1))
                .part(5, tensor("byte", 3, new byte[]{-1}, 1)).part(5, tensor("wahr", 9, new byte[]{1}, 1))
                .part(5, new Message().number(1, 2).number(2, 1).text(8, "einzeln").bytes(4, floats))
                .part(5, new Message().number(1, 2).number(2, 7).text(8, "reihe").bytes(7, (byte) 3, (byte) 4))
                .part(5, new Message().number(1, 1).number(2, 10).text(8, "halbeinzeln").bytes(5, (byte) 0x80, (byte) 0x78))
                .part(11, new Message().text(1, "x")).part(11, new Message().text(1, "halb")).part(12, new Message().text(1, "z"));
        Path file = dir.resolve("m.onnx");
        Files.write(file, new Message().number(1, 8).text(2, "Test").part(7, graph).out.toByteArray());
        OnnxFile m = OnnxFile.read(file);
        assertEquals(List.of("x"), m.inputs(), "gelernte Zahlen sind keine Eingabe");
        assertEquals(List.of("z"), m.outputs());
        Node n = m.nodes().get(1);
        assertEquals(0.25f, n.fraction("alpha", 0));
        assertEquals(-1, n.number("axis", 0));
        assertEquals("nearest", n.text("mode", ""));
        assertArrayEquals(s(1, 2), n.numbers("pads"));
        assertArrayEquals(s(5, 6), n.numbers("gepackt"));
        assertArrayEquals(s(9), n.numbers("fehlt", 9));
        assertEquals(-7, ((Tensor) n.attributes().get("value")).longs()[0]);
        assertArrayEquals(new float[]{1.5f, -2}, m.constants().get("halb").floats());
        for (String name : new String[]{"ganz", "genau", "einzeln"}) assertArrayEquals(new float[]{3, 4}, m.constants().get(name).floats(), name);
        assertEquals(-8, m.constants().get("int").longs()[0]);
        assertEquals(-1, m.constants().get("byte").longs()[0]);
        assertEquals(1, m.constants().get("wahr").longs()[0]);
        assertArrayEquals(new long[]{3, 4}, m.constants().get("reihe").longs());
        assertEquals(1, m.constants().get("halbeinzeln").floats()[0]);
        for (String broken : new String[]{"kein Modell", "", "\u0012\u007Fabc"}) {
            Files.writeString(file, broken);
            assertThrows(IOException.class, () -> OnnxFile.read(file), broken);
        }
    }
}
