package dev.gimbal.editor;

import dev.gimbal.core.TextChange;

import java.util.ArrayList;
import java.util.List;

/**
 * Zeilenweiser Unterschied zweier Texte als Aenderungen an den Stellen, die sich wirklich unterscheiden. So bleiben
 * beim Nachladen einer von aussen geaenderten Datei Haltepunkte, Cursor und Ansicht dort, wo nichts passiert ist.
 */
final class LineDiff {
    /** Darueber waere die Tabelle zu gross; dann gilt der Bereich zwischen gleichem Anfang und Ende als eine Aenderung. */
    static final long MAX_CELLS = 4_000_000;

    private LineDiff() {}

    /** @return Aenderungen am alten Text, aufsteigend und ohne Ueberlappung */
    static List<TextChange> changes(String old, String now) {
        List<String> a = lines(old);
        List<String> b = lines(now);
        int head = 0;
        while (head < a.size() && head < b.size() && a.get(head).equals(b.get(head))) head++;
        int tail = 0;
        while (tail < a.size() - head && tail < b.size() - head && a.get(a.size() - 1 - tail).equals(b.get(b.size() - 1 - tail))) tail++;
        int n = a.size() - head - tail;
        int m = b.size() - head - tail;
        int[] offsets = offsets(a);
        List<TextChange> result = new ArrayList<>();
        if (n == 0 && m == 0) return result;
        if ((long) (n + 1) * (m + 1) > MAX_CELLS) {
            result.add(change(a, b, offsets, head, head + n, head, head + m));
            return result;
        }
        // Laengste gemeinsame Folge der mittleren Zeilen, von hinten gerechnet
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = a.get(head + i).equals(b.get(head + j)) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        int i = 0;
        int j = 0;
        int fromA = 0;
        int fromB = 0;
        while (i < n || j < m) {
            if (i < n && j < m && a.get(head + i).equals(b.get(head + j))) {
                if (fromA < i || fromB < j) result.add(change(a, b, offsets, head + fromA, head + i, head + fromB, head + j));
                i++;
                j++;
                fromA = i;
                fromB = j;
            } else if (j < m && (i == n || lcs[i][j + 1] >= lcs[i + 1][j])) {
                j++;
            } else {
                i++;
            }
        }
        if (fromA < n || fromB < m) result.add(change(a, b, offsets, head + fromA, head + n, head + fromB, head + m));
        return result;
    }

    /** Zeilen samt ihrem Umbruch; die letzte ohne, und leer, wenn der Text mit einem Umbruch endet. */
    private static List<String> lines(String text) {
        List<String> lines = new ArrayList<>();
        int start = 0;
        for (int k = text.indexOf('\n'); k >= 0; k = text.indexOf('\n', start)) {
            lines.add(text.substring(start, k + 1));
            start = k + 1;
        }
        if (start < text.length()) lines.add(text.substring(start));
        return lines;
    }

    private static int[] offsets(List<String> lines) {
        int[] at = new int[lines.size() + 1];
        for (int k = 0; k < lines.size(); k++) at[k + 1] = at[k] + lines.get(k).length();
        return at;
    }

    private static TextChange change(List<String> a, List<String> b, int[] offsets, int a0, int a1, int b0, int b1) {
        return new TextChange(offsets[a0], offsets[a1], String.join("", b.subList(b0, b1)));
    }
}
