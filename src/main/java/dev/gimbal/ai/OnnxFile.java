package dev.gimbal.ai;

import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Liest ein Modell im ONNX-Format: eine Liste von Rechenschritten und die gelernten Zahlen. Das ist reiner Inhalt, es
 * wird nichts daraus ausgefuehrt. Gelesen wird nur, was {@link Network} braucht.
 */
record OnnxFile(List<Node> nodes, Map<String, Tensor> constants, List<String> inputs, List<String> outputs) {
    /** Ein Rechenschritt. Leere Namen stehen fuer weggelassene Eingaben. */
    record Node(String op, List<String> inputs, List<String> outputs, Map<String, Object> attributes) {
        long number(String name, long fallback) {
            return attributes.get(name) instanceof Long v ? v : fallback;
        }

        float fraction(String name, float fallback) {
            return attributes.get(name) instanceof Float v ? v : fallback;
        }

        String text(String name, String fallback) {
            return attributes.get(name) instanceof String v ? v : fallback;
        }

        int[] numbers(String name, int... fallback) {
            return attributes.get(name) instanceof long[] v ? java.util.Arrays.stream(v).mapToInt(Math::toIntExact).toArray() : fallback;
        }
    }

    // Zahlenarten in ONNX
    private static final int FLOAT = 1;
    private static final int UINT8 = 2;
    private static final int INT8 = 3;
    private static final int INT32 = 6;
    private static final int INT64 = 7;
    private static final int BOOL = 9;
    private static final int FLOAT16 = 10;
    private static final int DOUBLE = 11;

    static OnnxFile read(Path file) throws IOException {
        try {
            return parse(ByteBuffer.wrap(Files.readAllBytes(file)));
        } catch (BufferUnderflowException | IllegalArgumentException e) {
            throw new IOException("The model file is damaged: " + file.getFileName(), e);
        }
    }

    static OnnxFile parse(ByteBuffer model) {
        for (Reader r = new Reader(model); r.next(); ) if (r.field == 7) return graph(r.bytes());
        throw new IllegalArgumentException("no graph");
    }

    /** Geht durch die Felder einer Nachricht im Protobuf-Format. */
    private static final class Reader {
        private final ByteBuffer in;
        private int field;
        private int kind;

        Reader(ByteBuffer in) {
            this.in = in.duplicate().order(ByteOrder.LITTLE_ENDIAN);
            skipped = true;
        }

        private boolean skipped;

        /** @return false am Ende. Ein nicht gelesenes Feld wird uebersprungen. */
        boolean next() {
            if (!skipped) skip();
            if (!in.hasRemaining()) return false;
            int tag = (int) varint();
            field = tag >>> 3;
            kind = tag & 7;
            skipped = false;
            return true;
        }

        private void skip() {
            switch (kind) {
                case 0 -> varint();
                case 1 -> in.position(in.position() + 8);
                case 2 -> bytes();
                case 5 -> in.position(in.position() + 4);
                default -> throw new IllegalArgumentException("unknown field kind " + kind);
            }
            skipped = true;
        }

        private long varint() {
            long value = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                byte b = in.get();
                value |= (long) (b & 0x7F) << shift;
                if (b >= 0) return value;
            }
            throw new IllegalArgumentException("number too long");
        }

        long number() {
            skipped = true;
            return varint();
        }

        float fraction() {
            skipped = true;
            return in.getFloat();
        }

        ByteBuffer bytes() {
            skipped = true;
            int length = Math.toIntExact(varint());
            if (length < 0 || length > in.remaining()) throw new IllegalArgumentException("field too long");
            ByteBuffer part = in.slice(in.position(), length).order(ByteOrder.LITTLE_ENDIAN);
            in.position(in.position() + length);
            return part;
        }

        String text() {
            return StandardCharsets.UTF_8.decode(bytes()).toString();
        }

        /** Zahlenreihen stehen gepackt in einem Feld oder einzeln hintereinander. */
        void numbers(List<Long> into) {
            if (kind == 0) {
                into.add(number());
                return;
            }
            Reader packed = new Reader(bytes());
            while (packed.in.hasRemaining()) into.add(packed.varint());
        }
    }

    private static OnnxFile graph(ByteBuffer graph) {
        List<Node> nodes = new ArrayList<>();
        Map<String, Tensor> constants = new HashMap<>();
        List<String> inputs = new ArrayList<>();
        List<String> outputs = new ArrayList<>();
        for (Reader r = new Reader(graph); r.next(); ) {
            switch (r.field) {
                case 1 -> nodes.add(node(r.bytes()));
                case 5 -> {
                    Named t = tensor(r.bytes());
                    constants.put(t.name(), t.value());
                }
                case 11 -> inputs.add(name(r.bytes()));
                case 12 -> outputs.add(name(r.bytes()));
                default -> { }
            }
        }
        inputs.removeAll(constants.keySet()); // aeltere Dateien fuehren auch die gelernten Zahlen als Eingabe
        return new OnnxFile(List.copyOf(nodes), constants, List.copyOf(inputs), List.copyOf(outputs));
    }

    private static String name(ByteBuffer valueInfo) {
        for (Reader r = new Reader(valueInfo); r.next(); ) if (r.field == 1) return r.text();
        return "";
    }

    private static Node node(ByteBuffer node) {
        List<String> inputs = new ArrayList<>();
        List<String> outputs = new ArrayList<>();
        Map<String, Object> attributes = new HashMap<>();
        String op = "";
        for (Reader r = new Reader(node); r.next(); ) {
            switch (r.field) {
                case 1 -> inputs.add(r.text());
                case 2 -> outputs.add(r.text());
                case 4 -> op = r.text();
                case 5 -> attribute(r.bytes(), attributes);
                default -> { }
            }
        }
        return new Node(op, List.copyOf(inputs), List.copyOf(outputs), Map.copyOf(attributes));
    }

    private static void attribute(ByteBuffer attribute, Map<String, Object> into) {
        String name = "";
        Object value = null;
        List<Long> numbers = new ArrayList<>();
        for (Reader r = new Reader(attribute); r.next(); ) {
            switch (r.field) {
                case 1 -> name = r.text();
                case 2 -> value = r.fraction();
                case 3 -> value = r.number();
                case 4 -> value = r.text();
                case 5 -> value = tensor(r.bytes()).value();
                case 8 -> r.numbers(numbers);
                default -> { }
            }
        }
        if (!numbers.isEmpty()) value = numbers.stream().mapToLong(Long::longValue).toArray();
        if (value != null) into.put(name, value);
    }

    private record Named(String name, Tensor value) {}

    private static Named tensor(ByteBuffer tensor) {
        String name = "";
        int type = 0;
        List<Long> dims = new ArrayList<>();
        List<Long> numbers = new ArrayList<>();
        ByteBuffer raw = null;
        ByteBuffer fractions = null;
        for (Reader r = new Reader(tensor); r.next(); ) {
            switch (r.field) {
                case 1 -> r.numbers(dims);
                case 2 -> type = (int) r.number();
                case 4 -> fractions = r.bytes();
                case 5, 7 -> r.numbers(numbers);
                case 8 -> name = r.text();
                case 9 -> raw = r.bytes();
                default -> { }
            }
        }
        int[] shape = dims.stream().mapToInt(Math::toIntExact).toArray();
        int size = Tensor.size(shape);
        if (raw == null && fractions != null) raw = fractions;
        if (raw != null) return new Named(name, raw(raw, type, size, shape));
        if (numbers.size() < size) throw new IllegalArgumentException("values of " + name + " are missing");
        if (type == FLOAT16) {
            float[] out = new float[size];
            for (int i = 0; i < size; i++) out[i] = Float.float16ToFloat(numbers.get(i).shortValue());
            return new Named(name, Tensor.of(out, shape));
        }
        return new Named(name, Tensor.of(numbers.stream().limit(size).mapToLong(Long::longValue).toArray(), shape));
    }

    private static Tensor raw(ByteBuffer raw, int type, int size, int... shape) {
        if (type == FLOAT || type == FLOAT16 || type == DOUBLE) {
            float[] out = new float[size];
            for (int i = 0; i < size; i++) out[i] = type == FLOAT ? raw.getFloat() : type == DOUBLE ? (float) raw.getDouble() : Float.float16ToFloat(raw.getShort());
            return Tensor.of(out, shape);
        }
        long[] out = new long[size];
        for (int i = 0; i < size; i++) {
            out[i] = switch (type) {
                case INT64 -> raw.getLong();
                case INT32 -> raw.getInt();
                case INT8 -> raw.get();
                case UINT8, BOOL -> raw.get() & 0xFF;
                default -> throw new IllegalArgumentException("unknown number type " + type);
            };
        }
        return Tensor.of(out, shape);
    }

    /** True, wenn eine Umwandlung in diese Zahlenart Kommazahlen ergibt. */
    static boolean fractional(long type) {
        return type == FLOAT || type == FLOAT16 || type == DOUBLE;
    }
}
