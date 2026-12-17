package dev.gimbal.lsp;

import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.TextEdit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Umrechnung zwischen LSP-Positionen (Zeile, Spalte) und Zeichenpositionen in einem Text mit \n. */
public final class TextEdits {
    private TextEdits() {}

    public static int offset(String text, Position p) {
        int at = 0;
        for (int line = 0; line < p.getLine(); line++) {
            int next = text.indexOf('\n', at);
            if (next < 0) return text.length();
            at = next + 1;
        }
        int end = text.indexOf('\n', at);
        return Math.min(at + p.getCharacter(), end < 0 ? text.length() : end);
    }

    public static Position position(String text, int offset) {
        int line = 0;
        int start = 0;
        for (int next; (next = text.indexOf('\n', start)) >= 0 && next < offset; start = next + 1) line++;
        return new Position(line, offset - start);
    }

    /** @param start Zeichenposition im Ausgangstext */
    public record Replacement(int start, int end, String text) {}

    /** Von hinten nach vorne sortiert, damit fruehere Positionen beim Anwenden gueltig bleiben. */
    public static List<Replacement> replacements(String text, List<? extends TextEdit> edits) {
        List<Replacement> list = new ArrayList<>();
        for (TextEdit e : edits) {
            list.add(new Replacement(offset(text, e.getRange().getStart()), offset(text, e.getRange().getEnd()),
                    e.getNewText().replace("\r\n", "\n")));
        }
        List<Replacement> sorted = new ArrayList<>(list);
        // Gleiche Stelle: Reihenfolge des Servers erhalten, also beim Rueckwaertslauf umdrehen
        java.util.Collections.reverse(sorted);
        sorted.sort(Comparator.comparingInt(Replacement::start).reversed());
        return sorted;
    }

    public static String apply(String text, List<? extends TextEdit> edits) {
        StringBuilder out = new StringBuilder(text);
        for (Replacement r : replacements(text, edits)) out.replace(r.start, r.end, r.text);
        return out.toString();
    }

    /**
     * Loest Platzhalter wie {@code ${1:name}} auf.
     *
     * @param from Beginn der ersten Stelle zum Weitertippen
     * @param to   ihr Ende; gleich {@code from}, wenn nichts ausgewaehlt werden soll
     */
    public record Snippet(String text, int from, int to) {}

    public static Snippet snippet(String source) {
        StringBuilder out = new StringBuilder();
        int from = -1;
        int to = -1;
        int best = Integer.MAX_VALUE;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '\\' && i + 1 < source.length() && "\\$}".indexOf(source.charAt(i + 1)) >= 0) {
                out.append(source.charAt(++i));
            } else if (c == '$' && i + 1 < source.length() && (Character.isDigit(source.charAt(i + 1)) || source.charAt(i + 1) == '{')) {
                boolean braces = source.charAt(i + 1) == '{';
                int j = i + (braces ? 2 : 1);
                int digits = j;
                while (j < source.length() && j - digits < 6 && Character.isDigit(source.charAt(j))) j++;
                if (j == digits) { // Variable wie ${TM_FILENAME}
                    out.append(c);
                    continue;
                }
                int number = Integer.parseInt(source.substring(digits, j));
                int start = out.length();
                if (braces) {
                    int close = matchingBrace(source, j);
                    String inner = source.substring(Math.min(j, close), close);
                    if (inner.startsWith(":")) out.append(snippet(inner.substring(1)).text);
                    else if (inner.startsWith("|")) out.append(inner.substring(1).split("[,|]", 2)[0]);
                    i = close;
                } else {
                    i = j - 1;
                }
                int order = number == 0 ? Integer.MAX_VALUE - 1 : number; // $0 ist das Ende
                if (order < best) {
                    best = order;
                    from = start;
                    to = out.length();
                }
            } else {
                out.append(c);
            }
        }
        return from < 0 ? new Snippet(out.toString(), out.length(), out.length()) : new Snippet(out.toString(), from, to);
    }

    private static int matchingBrace(String s, int from) {
        int depth = 1;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') i++;
            else if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return i;
        }
        return s.length();
    }
}
