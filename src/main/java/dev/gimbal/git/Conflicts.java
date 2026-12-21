package dev.gimbal.git;

import java.util.ArrayList;
import java.util.List;

/**
 * Merge-Konflikte in einer Datei: liest die Marken, die Git hineinschreibt, und setzt die Datei nach den
 * Entscheidungen wieder zusammen. Kennt auch die Form mit Basis ({@code merge.conflictStyle=diff3} oder {@code zdiff3}).
 *
 * <pre>
 * &lt;&lt;&lt;&lt;&lt;&lt;&lt; HEAD
 * unsere Zeilen
 * ||||||| base
 * Zeilen der gemeinsamen Basis
 * =======
 * ihre Zeilen
 * &gt;&gt;&gt;&gt;&gt;&gt;&gt; feature
 * </pre>
 *
 * Der Text kommt mit {@code \n} als Zeilenende, wie ihn {@code TextFile} liefert.
 */
public final class Conflicts {
    /** Wie ein Konflikt aufgeloest wird; null heisst: noch offen, die Marken bleiben stehen. */
    public enum Choice { OURS, THEIRS, BOTH, BOTH_THEIRS_FIRST, BASE }

    /** Ein Stueck der Datei: unveraenderter Text oder ein Konflikt. */
    public sealed interface Part permits Text, Conflict {}

    public record Text(String text) implements Part {}

    /** Die Seiten enthalten ihre Zeilen samt abschliessendem {@code \n}. @param base null ohne Basis */
    public record Conflict(String ours, String base, String theirs, String oursLabel, String theirsLabel) implements Part {}

    /**
     * Wo ein Konflikt steht, Zeilen ab 0. @param first die Zeile mit den spitzen Klammern
     *
     * @param base   die Zeile mit den senkrechten Strichen; -1 = keine
     * @param middle die Zeile mit den Gleichheitszeichen
     */
    public record Place(int first, int base, int middle, int last, Conflict conflict) {}

    private Conflicts() {}

    public static boolean hasConflicts(String text) {
        return !conflicts(parse(text)).isEmpty();
    }

    public static List<Conflict> conflicts(List<Part> parts) {
        return parts.stream().filter(Conflict.class::isInstance).map(Conflict.class::cast).toList();
    }

    /** Alle Konflikte mit ihrer Stelle im Text. */
    public static List<Place> places(String text) {
        List<Place> places = new ArrayList<>();
        // Die meisten Dateien haben keine, und gefragt wird nach jedem Tippen
        if (text.contains("<<<<<<<")) scan(text, places);
        return places;
    }

    public static List<Part> parse(String text) {
        return scan(text, new ArrayList<>());
    }

    private static List<Part> scan(String text, List<Place> places) {
        List<Part> parts = new ArrayList<>();
        List<String> lines = lines(text);
        StringBuilder plain = new StringBuilder();
        int i = 0;
        while (i < lines.size()) {
            String line = lines.get(i);
            if (!marker(line, '<')) {
                plain.append(line);
                i++;
                continue;
            }
            // Bis zum schliessenden Marker suchen; fehlt er, ist es kein Konflikt, sondern gewoehnlicher Text
            int middle = -1;
            int baseAt = -1;
            int end = -1;
            for (int j = i + 1; j < lines.size(); j++) {
                String l = lines.get(j);
                if (marker(l, '<')) break;
                if (middle < 0 && baseAt < 0 && marker(l, '|')) baseAt = j;
                else if (middle < 0 && marker(l, '=') && l.strip().length() == 7) middle = j;
                else if (middle >= 0 && marker(l, '>')) {
                    end = j;
                    break;
                }
            }
            if (middle < 0 || end < 0) {
                plain.append(line);
                i++;
                continue;
            }
            if (!plain.isEmpty()) {
                parts.add(new Text(plain.toString()));
                plain.setLength(0);
            }
            int oursEnd = baseAt >= 0 ? baseAt : middle;
            Conflict found = new Conflict(join(lines, i + 1, oursEnd), baseAt >= 0 ? join(lines, baseAt + 1, middle) : null,
                    join(lines, middle + 1, end), label(line), label(lines.get(end)));
            parts.add(found);
            places.add(new Place(i, baseAt, middle, end, found));
            i = end + 1;
        }
        if (!plain.isEmpty()) parts.add(new Text(plain.toString()));
        return parts;
    }

    /**
     * Setzt die Datei zusammen. @param choices je Konflikt in Reihenfolge; null = offen, die Marken bleiben, damit
     * nichts verloren geht, wenn man zwischendurch speichert
     */
    public static String resolve(List<Part> parts, List<Choice> choices) {
        StringBuilder out = new StringBuilder();
        int n = 0;
        for (Part p : parts) {
            if (p instanceof Text t) {
                out.append(t.text());
                continue;
            }
            Conflict c = (Conflict) p;
            Choice choice = n < choices.size() ? choices.get(n) : null;
            n++;
            out.append(apply(c, choice));
        }
        return out.toString();
    }

    /** Was an der Stelle des Konflikts steht. */
    public static String apply(Conflict c, Choice choice) {
        if (choice == null) return markers(c);
        return switch (choice) {
            case OURS -> c.ours();
            case THEIRS -> c.theirs();
            case BOTH -> c.ours() + c.theirs();
            case BOTH_THEIRS_FIRST -> c.theirs() + c.ours();
            case BASE -> c.base() == null ? markers(c) : c.base();
        };
    }

    private static String markers(Conflict c) {
        StringBuilder s = new StringBuilder("<<<<<<< ").append(c.oursLabel()).append('\n').append(c.ours());
        if (c.base() != null) s.append("|||||||\n").append(c.base());
        return s.append("=======\n").append(c.theirs()).append(">>>>>>> ").append(c.theirsLabel()).append('\n').toString();
    }

    private static boolean marker(String line, char c) {
        if (line.length() < 7) return false;
        for (int i = 0; i < 7; i++) if (line.charAt(i) != c) return false;
        return line.length() == 7 || line.charAt(7) == ' ' || line.charAt(7) == '\n';
    }

    private static String label(String markerLine) {
        return markerLine.length() > 8 ? markerLine.substring(8).strip() : "";
    }

    /** Zeilen samt ihrem {@code \n}; die letzte ohne, wenn die Datei so endet. */
    private static List<String> lines(String text) {
        List<String> lines = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int nl = text.indexOf('\n', start);
            int end = nl < 0 ? text.length() : nl + 1;
            lines.add(text.substring(start, end));
            start = end;
        }
        return lines;
    }

    private static String join(List<String> lines, int from, int to) {
        StringBuilder s = new StringBuilder();
        for (int i = from; i < to; i++) s.append(lines.get(i));
        // Steht der Konflikt am Dateiende ohne Zeilenumbruch, bekommt die Seite trotzdem einen, damit die Teile zusammenpassen
        if (!s.isEmpty() && s.charAt(s.length() - 1) != '\n') s.append('\n');
        return s.toString();
    }
}
