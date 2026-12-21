package dev.gimbal.debug;

import com.sun.jdi.AbsentInformationException;
import com.sun.jdi.ArrayReference;
import com.sun.jdi.CharValue;
import com.sun.jdi.ClassNotLoadedException;
import com.sun.jdi.ClassType;
import com.sun.jdi.Field;
import com.sun.jdi.IncompatibleThreadStateException;
import com.sun.jdi.InvalidTypeException;
import com.sun.jdi.InvocationException;
import com.sun.jdi.LocalVariable;
import com.sun.jdi.Method;
import com.sun.jdi.ObjectReference;
import com.sun.jdi.PrimitiveValue;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.StackFrame;
import com.sun.jdi.StringReference;
import com.sun.jdi.ThreadReference;
import com.sun.jdi.Value;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Liest Werte aus einem angehaltenen Programm. Methoden des Programms ruft es nur bei Listen, Mengen und Maps des JDK
 * auf und wenn man es im Ausdruck ausdruecklich verlangt; alles andere koennte Nebenwirkungen haben.
 */
final class Values {
    private static final int MAX_CHILDREN = 200;
    private static final int MAX_TEXT = 300;
    private static final Set<String> BOXES = Set.of("java.lang.Integer", "java.lang.Long", "java.lang.Double", "java.lang.Float",
            "java.lang.Short", "java.lang.Byte", "java.lang.Character", "java.lang.Boolean");
    private static final Pattern EXPRESSION = Pattern.compile("[\\p{L}_$][\\p{L}\\p{N}_$]*(?:\\s*\\.\\s*[\\p{L}_$][\\p{L}\\p{N}_$]*(?:\\(\\))?|\\[\\d{1,9}])*");
    private static final Pattern PART = Pattern.compile("([\\p{L}_$][\\p{L}\\p{N}_$]*)(\\(\\))?|\\[(\\d+)]");

    /** @param handle zum Aufklappen, je nach Verbindung ein ObjectReference oder eine Nummer; null = einfacher Wert */
    record Variable(String name, String type, String value, Object handle) {}

    private Values() {}

    static List<Variable> of(ThreadReference thread, int index) {
        List<Variable> list = new ArrayList<>();
        try {
            StackFrame frame = thread.frame(index);
            ObjectReference self = frame.thisObject();
            if (self != null) list.add(variable("this", self));
            for (LocalVariable v : frame.visibleVariables()) list.add(variable(v.name(), frame.getValue(v)));
        } catch (AbsentInformationException e) {
            list.add(new Variable("No variable names", "", "compiled without debug information", null));
        } catch (IncompatibleThreadStateException e) {
            return list;
        }
        return list;
    }

    private static Variable variable(String name, Value v) {
        boolean opens = v instanceof ObjectReference o && !(v instanceof StringReference) && !BOXES.contains(o.referenceType().name()) && !isEnum(o);
        return new Variable(name, v == null ? "" : shortName(v.type().name()), show(v), opens ? v : null);
    }

    static String shortName(String type) {
        return type.substring(type.lastIndexOf('.') + 1).replace('$', '.');
    }

    private static boolean isEnum(ObjectReference o) {
        return o.referenceType() instanceof ClassType c && c.isEnum();
    }

    /** Wert, wie er in der Liste steht. */
    static String show(Value v) {
        if (v == null) return "null";
        if (v instanceof StringReference s) return "\"" + shorten(s.value()).replace("\\", "\\\\").replace("\n", "\\n").replace("\"", "\\\"") + "\"";
        if (v instanceof CharValue c) return "'" + c.value() + "'";
        if (v instanceof PrimitiveValue p) return p.toString();
        if (v instanceof ArrayReference a) return shortName(a.type().name()).replaceFirst("\\[]", "[" + a.length() + "]");
        if (v instanceof ObjectReference o) {
            String type = o.referenceType().name();
            if (BOXES.contains(type)) return show(o.getValue(o.referenceType().fieldByName("value")));
            if (isEnum(o)) return text(o.getValue(o.referenceType().fieldByName("name")));
            Value size = isCollection(o) ? sizeOf(o) : null;
            return shortName(type) + (size == null ? "@" + Long.toHexString(o.uniqueID()) : " (" + size + ")");
        }
        return v.toString();
    }

    /** Ohne Anfuehrungszeichen. */
    static String text(Value v) {
        return v instanceof StringReference s ? shorten(s.value()) : v == null ? "null" : v.toString();
    }

    private static String shorten(String s) {
        return s.length() <= MAX_TEXT ? s : s.substring(0, MAX_TEXT) + "…";
    }

    private static boolean isCollection(ObjectReference o) {
        return o.referenceType().name().startsWith("java.util.") && o.referenceType() instanceof ClassType c
                && c.allInterfaces().stream().anyMatch(i -> "java.util.Collection".equals(i.name()) || "java.util.Map".equals(i.name()));
    }

    /** Aus dem Feld gelesen, nicht erfragt: Fuer die Liste soll nichts im Programm laufen. */
    private static Value sizeOf(ObjectReference o) {
        Field f = o.referenceType().fieldByName("size");
        return f == null || f.isStatic() ? null : o.getValue(f);
    }

    static List<Variable> children(ThreadReference thread, ObjectReference o) {
        List<Variable> list = new ArrayList<>();
        if (o instanceof ArrayReference a) {
            elements(a, list);
            return list;
        }
        if (isCollection(o)) {
            Value source = isMap(o) ? call(thread, o, "entrySet") : o;
            if (source instanceof ObjectReference s && call(thread, s, "toArray") instanceof ArrayReference a) {
                if (isMap(o)) entries(thread, a, list);
                else elements(a, list);
                return list;
            }
        }
        for (Field f : o.referenceType().allFields()) {
            if (f.isStatic() || f.isSynthetic()) continue;
            if (list.size() >= MAX_CHILDREN) break;
            list.add(variable(f.name(), o.getValue(f)));
        }
        return list;
    }

    private static boolean isMap(ObjectReference o) {
        return o.referenceType() instanceof ClassType c && c.allInterfaces().stream().anyMatch(i -> "java.util.Map".equals(i.name()));
    }

    private static void elements(ArrayReference a, List<Variable> list) {
        int shown = Math.min(MAX_CHILDREN, a.length());
        if (shown > 0) {
            List<Value> values = a.getValues(0, shown);
            for (int i = 0; i < shown; i++) list.add(variable("[" + i + "]", values.get(i)));
        }
        if (a.length() > shown) list.add(new Variable("…", "", a.length() - shown + " more", null));
    }

    private static void entries(ThreadReference thread, ArrayReference entries, List<Variable> list) {
        int shown = Math.min(MAX_CHILDREN, entries.length());
        for (int i = 0; i < shown; i++) {
            if (entries.getValue(i) instanceof ObjectReference e) {
                list.add(variable("[" + show(call(thread, e, "getKey")) + "]", call(thread, e, "getValue")));
            }
        }
        if (entries.length() > shown) list.add(new Variable("…", "", entries.length() - shown + " more", null));
    }

    /** Ruft eine Methode ohne Parameter auf; null auch, wenn sie eine Ausnahme wirft. */
    private static Value call(ThreadReference thread, ObjectReference o, String name) {
        Method m = o.referenceType().methodsByName(name).stream()
                .filter(x -> x.argumentTypeNames().isEmpty() && !x.isAbstract()).findFirst().orElse(null);
        if (m == null) return null;
        try {
            return o.invokeMethod(thread, m, List.of(), ObjectReference.INVOKE_SINGLE_THREADED);
        } catch (InvalidTypeException | ClassNotLoadedException | IncompatibleThreadStateException | InvocationException e) {
            return null;
        }
    }

    static boolean isExpression(String s) {
        return EXPRESSION.matcher(s).matches();
    }

    static Optional<Variable> evaluate(ThreadReference thread, int index, String expression) {
        String text = expression.strip();
        return value(thread, index, text).map(v -> variable(text, v[0]));
    }

    /** Fuer Bedingungen: Zahl, Text oder Wahrheitswert als Java-Objekt, null als {@link Condition#NULL}, anderes als Objekt des Programms. */
    static Optional<Object> plain(ThreadReference thread, String expression) {
        return value(thread, 0, expression).map(v -> switch (v[0]) {
            case null -> Condition.NULL;
            case com.sun.jdi.StringReference s -> s.value();
            case com.sun.jdi.BooleanValue b -> b.value();
            case com.sun.jdi.CharValue c -> String.valueOf(c.value());
            case com.sun.jdi.FloatValue f -> (Object) f.doubleValue();
            case com.sun.jdi.DoubleValue d -> d.value();
            case com.sun.jdi.PrimitiveValue p -> p.longValue();
            default -> boxed(v[0]);
        });
    }

    /** Aus einem Integer wird seine Zahl, sonst waere {@code box == 5} nie wahr. */
    private static Object boxed(Value v) {
        if (v instanceof ObjectReference o && o.referenceType().name().matches("java\\.lang\\.(Integer|Long|Short|Byte|Double|Float|Boolean|Character)")) {
            Value inner = o.getValue(o.referenceType().fieldByName("value"));
            if (inner instanceof com.sun.jdi.BooleanValue b) return b.value();
            if (inner instanceof com.sun.jdi.CharValue c) return String.valueOf(c.value());
            if (inner instanceof com.sun.jdi.PrimitiveValue p) return p.doubleValue();
        }
        return v;
    }

    /** Der Wert darf null sein, deshalb im Feld verpackt. */
    private static Optional<Value[]> value(ThreadReference thread, int index, String text) {
        if (!isExpression(text)) return Optional.empty();
        Matcher m = PART.matcher(text);
        if (!m.find()) return Optional.empty();
        try {
            Optional<Value[]> start = first(thread.frame(index), m.group(1));
            if (start.isEmpty()) return Optional.empty();
            Value v = start.get()[0];
            while (m.find()) {
                if (m.group(3) != null) {
                    int i = Integer.parseInt(m.group(3));
                    if (!(v instanceof ArrayReference a) || i >= a.length()) return Optional.empty();
                    v = a.getValue(i);
                } else if (m.group(2) != null) {
                    if (!(v instanceof ObjectReference o)) return Optional.empty();
                    v = call(thread, o, m.group(1));
                } else if (v instanceof ArrayReference a && "length".equals(m.group(1))) {
                    v = a.virtualMachine().mirrorOf(a.length());
                } else {
                    if (!(v instanceof ObjectReference o)) return Optional.empty();
                    Field f = o.referenceType().fieldByName(m.group(1));
                    if (f == null) return Optional.empty();
                    v = o.getValue(f);
                }
            }
            return Optional.of(new Value[]{v});
        } catch (IncompatibleThreadStateException e) {
            return Optional.empty();
        }
    }

    /** Variable, Feld von {@code this} oder statisches Feld. Der Wert darf null sein, deshalb im Feld verpackt. */
    private static Optional<Value[]> first(StackFrame frame, String name) {
        ObjectReference self = frame.thisObject();
        if ("this".equals(name)) return self == null ? Optional.empty() : Optional.of(new Value[]{self});
        try {
            LocalVariable v = frame.visibleVariableByName(name);
            if (v != null) return Optional.of(new Value[]{frame.getValue(v)});
        } catch (AbsentInformationException e) {
            // ohne Variablennamen uebersetzt; Felder gehen trotzdem
        }
        ReferenceType type = frame.location().declaringType();
        Field f = type.fieldByName(name);
        if (f == null || !f.isStatic() && self == null) return Optional.empty();
        return Optional.of(new Value[]{f.isStatic() ? type.getValue(f) : self.getValue(f)});
    }
}
