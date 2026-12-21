package dev.gimbal.debug;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Die Bedingung eines Haltepunkts in Java, etwa {@code i == 100 && name != null}. Kein ganzes Java: Vergleiche,
 * {@code && || !} und Klammern; dazwischen Zahlen, Texte und alles, was auch das Feld fuer Ausdruecke versteht. Texte
 * vergleicht {@code ==} nach Inhalt, denn genau das will man hier. Die anderen Sprachen rechnen ihre Bedingungen selbst.
 */
final class Condition {
    /** Liefert den Wert eines Ausdrucks aus dem Programm; leer = kennt es nicht. Ein Wert null steckt als {@link #NULL} darin. */
    interface Lookup extends Function<String, Optional<Object>> {}

    static final Object NULL = new Object() {
        @Override
        public String toString() {
            return "null";
        }
    };

    private static final Pattern TOKEN = Pattern.compile("\\s*(&&|\\|\\||[=!<>]=|[<>!()]|\"(?:[^\"\\\\]|\\\\.)*\"|'(?:[^'\\\\]|\\\\.)'|-?\\d+(?:\\.\\d+)?[LlFfDd]?"
            + "|[\\p{L}_$][\\p{L}\\p{N}_$]*(?:\\.[\\p{L}_$][\\p{L}\\p{N}_$]*|\\(\\)|\\[\\d+])*)");

    private final List<String> tokens = new ArrayList<>();
    private final Lookup lookup;
    private int at;

    private Condition(String text, Lookup lookup) {
        this.lookup = lookup;
        Matcher m = TOKEN.matcher(text);
        int end = 0;
        while (m.find() && m.start() == end) {
            tokens.add(m.group(1));
            end = m.end();
        }
        if (tokens.isEmpty() || !text.substring(end).isBlank()) throw new IllegalArgumentException("can't read “" + text.substring(end).strip() + "”");
    }

    /** @throws IllegalArgumentException mit einem Grund, wenn sich die Bedingung nicht pruefen laesst */
    static boolean holds(String text, Lookup lookup) {
        Condition c = new Condition(text, lookup);
        boolean result = c.or();
        if (c.at < c.tokens.size()) throw new IllegalArgumentException("unexpected “" + c.tokens.get(c.at) + "”");
        return result;
    }

    private String peek() {
        return at < tokens.size() ? tokens.get(at) : "";
    }

    private boolean take(String token) {
        if (!peek().equals(token)) return false;
        at++;
        return true;
    }

    private boolean or() {
        boolean v = and();
        while (take("||")) v |= and(); // beide Seiten lesen, sonst stimmte die Stelle danach nicht
        return v;
    }

    private boolean and() {
        boolean v = single();
        while (take("&&")) v &= single();
        return v;
    }

    private boolean single() {
        if (take("!")) return !single();
        if (take("(")) {
            boolean v = or();
            if (!take(")")) throw new IllegalArgumentException("a “)” is missing");
            return v;
        }
        Object left = operand();
        String operator = peek();
        if (!operator.matches("[=!<>]=|[<>]")) {
            if (left instanceof Boolean b) return b;
            throw new IllegalArgumentException("“" + left + "” is not true or false");
        }
        at++;
        return compare(left, operator, operand());
    }

    private Object operand() {
        String t = peek();
        if (t.isEmpty() || t.matches("\\W+")) throw new IllegalArgumentException(t.isEmpty() ? "something is missing at the end" : "unexpected “" + t + "”");
        at++;
        char first = t.charAt(0);
        if (first == '"' || first == '\'') return t.substring(1, t.length() - 1).replaceAll("\\\\(.)", "$1");
        if (first == '-' || Character.isDigit(first)) return Double.valueOf(t.replaceAll("[LlFfDd]$", ""));
        return switch (t) {
            case "true" -> true;
            case "false" -> false;
            case "null" -> NULL;
            default -> lookup.apply(t).orElseThrow(() -> new IllegalArgumentException("“" + t + "” is unknown here"));
        };
    }

    private static boolean compare(Object left, String operator, Object right) {
        if (left instanceof Number a && right instanceof Number b) {
            // Grosse ganze Zahlen passen nicht genau in double
            int c = left instanceof Long && right instanceof Long ? Long.compare(a.longValue(), b.longValue()) : Double.compare(a.doubleValue(), b.doubleValue());
            return switch (operator) {
                case "==" -> c == 0;
                case "!=" -> c != 0;
                case "<" -> c < 0;
                case "<=" -> c <= 0;
                case ">" -> c > 0;
                default -> c >= 0;
            };
        }
        boolean same = Objects.equals(left, right);
        return switch (operator) {
            case "==" -> same;
            case "!=" -> !same;
            default -> throw new IllegalArgumentException("“" + operator + "” only works with numbers");
        };
    }
}
