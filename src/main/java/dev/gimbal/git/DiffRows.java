package dev.gimbal.git;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Macht aus einem gewoehnlichen Diff Zeilenpaare: links der alte, rechts der neue Stand. */
final class DiffRows {
    private static final Pattern HUNK = Pattern.compile("^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@.*");

    enum Kind { SAME, CHANGED, HEAD }

    /** @param left und right: Text oder null, wenn es die Zeile auf dieser Seite nicht gibt; Nummern ab 1, 0 = keine */
    record Row(Kind kind, int leftNumber, String left, int rightNumber, String right) {}

    private DiffRows() {}

    static List<Row> parse(String diff) {
        List<Row> rows = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        List<String> added = new ArrayList<>();
        int left = 0;
        int right = 0;
        int leftOpen = 0; // so viele Zeilen gehoeren noch zum Abschnitt; "--- x" kann auch geloeschter Text sein
        int rightOpen = 0;
        for (String l : diff.split("\n", -1)) {
            boolean inside = leftOpen > 0 || rightOpen > 0;
            char c = l.isEmpty() ? ' ' : l.charAt(0);
            if (inside && c == '-') {
                if (!added.isEmpty()) flush(rows, removed, added, left, right);
                removed.add(l.substring(1));
                left++;
                leftOpen--;
            } else if (inside && c == '+') {
                added.add(l.substring(1));
                right++;
                rightOpen--;
            } else if (inside && c == ' ') {
                flush(rows, removed, added, left, right);
                String text = l.isEmpty() ? "" : l.substring(1);
                left++;
                right++;
                leftOpen--;
                rightOpen--;
                rows.add(new Row(Kind.SAME, left, text, right, text));
            } else if (c != '\\') { // "\ No newline at end of file" sagt hier nichts
                flush(rows, removed, added, left, right);
                Matcher m = HUNK.matcher(l);
                if (m.matches()) {
                    left = Integer.parseInt(m.group(1)) - 1;
                    right = Integer.parseInt(m.group(3)) - 1;
                    leftOpen = m.group(2) == null ? 1 : Integer.parseInt(m.group(2));
                    rightOpen = m.group(4) == null ? 1 : Integer.parseInt(m.group(4));
                    if (leftOpen == 0) left++; // bei neuen Dateien steht dort Zeile 0
                    if (rightOpen == 0) right++;
                }
                if (!l.isEmpty()) rows.add(new Row(Kind.HEAD, 0, l, 0, ""));
            }
        }
        flush(rows, removed, added, left, right);
        return rows;
    }

    /** Geloeschtes und Neues eines Blocks nebeneinander; was uebrig ist, bekommt gegenueber eine Luecke. */
    private static void flush(List<Row> rows, List<String> removed, List<String> added, int left, int right) {
        for (int i = 0; i < Math.max(removed.size(), added.size()); i++) {
            boolean old = i < removed.size();
            boolean now = i < added.size();
            rows.add(new Row(Kind.CHANGED, old ? left - removed.size() + i + 1 : 0, old ? removed.get(i) : null,
                    now ? right - added.size() + i + 1 : 0, now ? added.get(i) : null));
        }
        removed.clear();
        added.clear();
    }
}
