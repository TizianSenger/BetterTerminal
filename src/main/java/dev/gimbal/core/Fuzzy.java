package dev.gimbal.core;

import java.util.Locale;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

/** Unscharfe Suche: Die Zeichen der Eingabe muessen in Reihenfolge vorkommen. */
public final class Fuzzy {
    private Fuzzy() {}

    private record Hit<T>(T item, int score) {}

    /** Hoeher = besser; -1 = kein Treffer. */
    public static int score(String query, String text) {
        String q = query.toLowerCase(Locale.ROOT);
        String t = text.toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return 0;

        int exact = t.lastIndexOf(q);
        if (exact >= 0) {
            boolean wordStart = exact == 0 || isBoundary(text, exact);
            boolean atEnd = exact + q.length() == t.length();
            return 1000 + (wordStart ? 200 : 0) + (atEnd ? 100 : 0) - Math.min(text.length(), 200);
        }

        int score = 0;
        int from = 0;
        int previous = -2;
        for (int i = 0; i < q.length(); i++) {
            char c = q.charAt(i);
            if (c == ' ') continue;
            int at = t.indexOf(c, from);
            if (at < 0) return -1;
            if (at == previous + 1) score += 15;
            if (at == 0 || isBoundary(text, at)) score += 12;
            score -= Math.min(at - from, 10);
            previous = at;
            from = at + 1;
        }
        return Math.max(0, 300 + score - Math.min(text.length(), 200) / 4);
    }

    private static boolean isBoundary(String text, int i) {
        if (i >= text.length()) return false;
        char before = text.charAt(i - 1);
        return !Character.isLetterOrDigit(before)
                || Character.isUpperCase(text.charAt(i)) && Character.isLowerCase(before);
    }

    public static <T> List<T> filter(String query, List<T> items, Function<T, String> text, int limit) {
        if (query.isBlank()) return items.stream().limit(limit).toList();
        List<Hit<T>> hits = new ArrayList<>();
        for (T item : items) {
            int s = score(query.trim(), text.apply(item));
            if (s >= 0) hits.add(new Hit<>(item, s));
        }
        hits.sort(Comparator.comparingInt((Hit<T> h) -> h.score()).reversed());
        return hits.stream().limit(limit).map(Hit::item).toList();
    }
}
