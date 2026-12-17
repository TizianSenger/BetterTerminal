package dev.gimbal.editor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bewegungen und Textobjekte von Vim, reine Rechnung auf einem Text mit \n. Positionen sind Zeichen ab 0. */
final class VimText {
    private static final Pattern TAG = Pattern.compile("<(/?)([\\w:.-]+)(?:[^<>\"']|\"[^\"]*\"|'[^']*')*?(/?)>");
    private static final String BRACKETS = "()[]{}";

    private VimText() {}

    /** @param end hinter dem letzten Zeichen; bei linewise irgendwo in der letzten Zeile */
    record Range(int start, int end, boolean linewise) {
        int from(String t) {
            return linewise ? lineStart(t, start) : start;
        }

        int to(String t) {
            return linewise ? lineEnd(t, end) : end;
        }
    }

    static int lineStart(String t, int p) {
        return p <= 0 ? 0 : t.lastIndexOf('\n', p - 1) + 1;
    }

    /** Position des Umbruchs oder Textende. */
    static int lineEnd(String t, int p) {
        int e = t.indexOf('\n', Math.min(p, t.length()));
        return e < 0 ? t.length() : e;
    }

    /** Im Normalmodus steht der Cursor auf einem Zeichen, nie hinter dem letzten. */
    static int clamp(String t, int p) {
        int q = Math.max(0, Math.min(p, t.length()));
        return q > lineStart(t, q) && q == lineEnd(t, q) ? q - 1 : q;
    }

    static int firstNonBlank(String t, int p) {
        int q = lineStart(t, p);
        int end = lineEnd(t, q);
        while (q < end && isBlank(t.charAt(q))) q++;
        return q == end && q > lineStart(t, p) ? q - 1 : q;
    }

    static String indent(String t, int p) {
        int s = lineStart(t, p);
        int q = s;
        while (q < t.length() && isBlank(t.charAt(q))) q++;
        return t.substring(s, q);
    }

    static boolean isBlank(char c) {
        return c == ' ' || c == '\t';
    }

    /** Anfang der Zeile by Zeilen weiter; -1, wenn es sie nicht gibt. */
    static int line(String t, int p, int by) {
        int q = lineStart(t, p);
        for (int i = 0; i < by; i++) {
            q = lineEnd(t, q) + 1;
            if (q > t.length()) return -1;
        }
        for (int i = 0; i > by; i--) {
            if (q == 0) return -1;
            q = lineStart(t, q - 1);
        }
        return q;
    }

    /** @param number ab 1; zu grosse landen in der letzten Zeile */
    static int lineNumber(String t, int number) {
        int q = 0;
        for (int i = 1; i < number; i++) {
            int e = t.indexOf('\n', q);
            if (e < 0) break;
            q = e + 1;
        }
        return q;
    }

    private static int kind(char c, boolean big) {
        if (Character.isWhitespace(c)) return 0;
        return big || Character.isLetterOrDigit(c) || c == '_' ? 1 : 2;
    }

    private static boolean emptyLine(String t, int p) {
        return t.charAt(p) == '\n' && (p == 0 || t.charAt(p - 1) == '\n');
    }

    static int wordForward(String t, int from, boolean big) {
        int p = from;
        if (p >= t.length()) return t.length();
        int k = kind(t.charAt(p), big);
        while (k != 0 && p < t.length() && kind(t.charAt(p), big) == k) p++;
        while (p < t.length() && kind(t.charAt(p), big) == 0) {
            if (p != from && emptyLine(t, p)) return p;
            p++;
        }
        return p;
    }

    static int wordBack(String t, int from, boolean big) {
        int p = from - 1;
        while (p > 0 && kind(t.charAt(p), big) == 0) {
            if (emptyLine(t, p)) return p;
            p--;
        }
        if (p <= 0) return 0;
        int k = kind(t.charAt(p), big);
        while (p > 0 && kind(t.charAt(p - 1), big) == k) p--;
        return p;
    }

    static int wordEnd(String t, int from, boolean big) {
        int p = from + 1;
        while (p < t.length() && kind(t.charAt(p), big) == 0) p++;
        if (p >= t.length()) return Math.max(0, t.length() - 1);
        int k = kind(t.charAt(p), big);
        while (p + 1 < t.length() && kind(t.charAt(p + 1), big) == k) p++;
        return p;
    }

    static int wordEndBack(String t, int from, boolean big) {
        int p = Math.min(from, t.length() - 1);
        if (p <= 0) return 0;
        int k = kind(t.charAt(p), big);
        while (k != 0 && p > 0 && kind(t.charAt(p), big) == k) p--;
        while (p > 0 && kind(t.charAt(p), big) == 0) p--;
        return p;
    }

    /** f, F, t und T. @return -1, wenn es das Zeichen in der Zeile nicht gibt */
    static int findChar(String t, int from, char command, char c, int count) {
        boolean forward = command == 'f' || command == 't';
        boolean till = command == 't' || command == 'T';
        int step = forward ? 1 : -1;
        int limit = forward ? lineEnd(t, from) : lineStart(t, from) - 1;
        int left = count;
        for (int p = from + step; forward ? p < limit : p > limit; p += step) {
            if (t.charAt(p) == c && --left == 0) return till ? p - step : p;
        }
        return -1;
    }

    private static boolean blankLine(String t, int start) {
        return t.substring(start, lineEnd(t, start)).isBlank();
    }

    static int paragraph(String t, int from, boolean forward) {
        int p = lineStart(t, from);
        boolean text = false;
        while (true) {
            if (!blankLine(t, p)) text = true;
            else if (text) return p;
            int next = line(t, p, forward ? 1 : -1);
            if (next < 0) return forward ? t.length() : 0;
            p = next;
        }
    }

    /** Gegenstueck zur naechsten Klammer dieser Zeile, -1 = keins. */
    static int matching(String t, int from) {
        int end = lineEnd(t, from);
        for (int p = from; p < end; p++) {
            int i = BRACKETS.indexOf(t.charAt(p));
            if (i < 0) continue;
            boolean open = i % 2 == 0;
            return partner(t, p, BRACKETS.charAt(i), BRACKETS.charAt(open ? i + 1 : i - 1), open ? 1 : -1);
        }
        return -1;
    }

    private static int partner(String t, int from, char own, char other, int step) {
        int depth = 0;
        for (int p = from; p >= 0 && p < t.length(); p += step) {
            char c = t.charAt(p);
            if (c == own) depth++;
            else if (c == other && --depth == 0) return p;
        }
        return -1;
    }

    /** Textobjekt wie {@code iw}, {@code a"} oder {@code i{}; null, wenn hier keins ist. */
    static Range object(String t, int position, boolean around, char which, int count) {
        int p = clamp(t, position); // mit Auswahl kann er hinter der Zeile stehen
        return switch (which) {
            case 'w', 'W' -> word(t, p, around, which == 'W', count);
            case '"', '\'', '`' -> quotes(t, p, around, which);
            case '(', ')', 'b' -> block(t, p, around, '(', ')', count);
            case '{', '}', 'B' -> block(t, p, around, '{', '}', count);
            case '[', ']' -> block(t, p, around, '[', ']', count);
            case '<', '>' -> block(t, p, around, '<', '>', count);
            case 't' -> tag(t, p, around, count);
            case 'p' -> paragraphObject(t, p, around);
            default -> null;
        };
    }

    private static Range word(String t, int p, boolean around, boolean big, int count) {
        int lineStart = lineStart(t, p);
        int lineEnd = lineEnd(t, p);
        if (lineStart == lineEnd) return new Range(p, p, false);
        int k = kind(t.charAt(p), big);
        int start = p;
        while (start > lineStart && kind(t.charAt(start - 1), big) == k) start--;
        int end = p;
        for (int i = 0; i < count * (around ? 2 : 1) && end < lineEnd; i++) {
            int now = kind(t.charAt(end), big);
            // "aw" nimmt Wort und Leerraum; folgt keiner, zaehlt der davor
            if (around && i % 2 != 0 && now != 0 && k != 0) break;
            while (end < lineEnd && kind(t.charAt(end), big) == now) end++;
        }
        if (around && k != 0 && !isBlank(t.charAt(end - 1))) {
            while (start > lineStart && isBlank(t.charAt(start - 1))) start--;
        }
        return new Range(start, end, false);
    }

    private static Range quotes(String t, int p, boolean around, char quote) {
        int lineEnd = lineEnd(t, p);
        int open = -1;
        for (int i = lineStart(t, p); i < lineEnd; i++) {
            char c = t.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == quote && open < 0) {
                open = i;
            } else if (c == quote) {
                if (i >= p) {
                    if (!around) return new Range(open + 1, i, false);
                    int end = i + 1;
                    while (end < lineEnd && isBlank(t.charAt(end))) end++;
                    return new Range(open, end, false);
                }
                open = -1;
            }
        }
        return null;
    }

    private static Range block(String t, int p, boolean around, char open, char close, int count) {
        int start = p;
        int end = -1;
        for (int i = 0; i < count; i++) {
            start = enclosing(t, i == 0 ? start : start - 1, open, close, i == 0);
            if (start < 0) return null;
            end = partner(t, start, open, close, 1);
            if (end < 0) return null;
        }
        if (around) return new Range(start, end + 1, false);
        int closeLine = lineStart(t, end);
        boolean ownLines = t.startsWith("\n", start + 1) && t.substring(closeLine, end).isBlank() && closeLine > start + 2;
        // Stehen die Klammern auf eigenen Zeilen, sind die Zeilen dazwischen gemeint
        return ownLines ? new Range(start + 2, closeLine - 1, true) : new Range(start + 1, end, false);
    }

    private static int enclosing(String t, int p, char open, char close, boolean onClose) {
        int depth = 0;
        for (int q = Math.min(p, t.length() - 1); q >= 0; q--) {
            char c = t.charAt(q);
            if (c == close && !(onClose && q == p)) depth++;
            else if (c == open && depth-- == 0) return q;
        }
        return -1;
    }

    private static Range tag(String t, int p, boolean around, int count) {
        Deque<int[]> open = new ArrayDeque<>(); // Anfang und Ende des oeffnenden Tags
        Deque<String> names = new ArrayDeque<>();
        List<Range> found = new ArrayList<>();
        Matcher m = TAG.matcher(t);
        while (m.find()) {
            if (!m.group(3).isEmpty()) continue;
            if (m.group(1).isEmpty()) {
                open.push(new int[]{m.start(), m.end()});
                names.push(m.group(2));
                continue;
            }
            if (!names.contains(m.group(2))) continue;
            while (!names.peek().equals(m.group(2))) { // <br> und andere ohne Ende
                names.pop();
                open.pop();
            }
            names.pop();
            int[] start = open.pop();
            if (start[0] <= p && p < m.end()) {
                found.add(around ? new Range(start[0], m.end(), false) : new Range(start[1], m.start(), false));
            }
        }
        return found.size() < count ? null : found.get(count - 1);
    }

    private static Range paragraphObject(String t, int p, boolean around) {
        int start = lineStart(t, p);
        boolean blank = blankLine(t, start);
        for (int q = line(t, start, -1); q >= 0 && blankLine(t, q) == blank; q = line(t, q, -1)) start = q;
        int end = skipLines(t, lineStart(t, p), blank);
        int next = line(t, end, 1);
        if (around && next >= 0) end = skipLines(t, next, !blank);
        return new Range(start, end, true);
    }

    private static int skipLines(String t, int from, boolean blank) {
        int last = from;
        for (int q = line(t, from, 1); q >= 0 && blankLine(t, q) == blank; q = line(t, q, 1)) last = q;
        return last;
    }

    private static String escaped(char c, boolean veryMagic, boolean inClass) {
        if (c == '<' || c == '>') return "\\b";
        if (!veryMagic && c == '=') return "?";
        return !veryMagic && !inClass && "(){|+?".indexOf(c) >= 0 ? String.valueOf(c) : "\\" + c;
    }

    /** Vim-Muster nach Java: Dort sind {@code ( ) | + ? {} erst mit Schraegstrich besonders, nach {@code \v} wie in Java. */
    static Pattern regex(String vim) {
        StringBuilder out = new StringBuilder();
        boolean veryMagic = false;
        Boolean ignoreCase = null;
        boolean inClass = false;
        for (int i = 0; i < vim.length(); i++) {
            char c = vim.charAt(i);
            if (c == '\\' && i + 1 < vim.length()) {
                char n = vim.charAt(++i);
                if (n == 'v') veryMagic = true;
                else if (n == 'c') ignoreCase = true;
                else if (n == 'C') ignoreCase = false;
                else out.append(escaped(n, veryMagic, inClass));
            } else if (!veryMagic && !inClass && "(){}|+?".indexOf(c) >= 0) {
                // die schliessende Klammer von \{2,3} gehoert zum Zaehler
                int brace = c == '}' ? out.lastIndexOf("{") : -1;
                boolean counter = brace >= 0 && (brace == 0 || out.charAt(brace - 1) != '\\') && out.substring(brace + 1).matches("[\\d,]*");
                out.append(counter ? String.valueOf(c) : "\\" + c);
            } else {
                if (c == '[') inClass = true;
                else if (c == ']') inClass = false;
                out.append(c);
            }
        }
        // "smartcase": Grossbuchstaben im Muster heissen, dass es darauf ankommt
        boolean ignore = ignoreCase != null ? ignoreCase : vim.replaceAll("\\\\.", "").chars().noneMatch(Character::isUpperCase);
        int flags = Pattern.MULTILINE | (ignore ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0);
        try {
            return Pattern.compile(out.toString(), flags);
        } catch (java.util.regex.PatternSyntaxException e) {
            return Pattern.compile(Pattern.quote(vim), flags);
        }
    }
}
