package dev.gimbal.editor;

import org.fxmisc.richtext.CodeArea;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Einklappen von Abschnitten nach der Einrueckung: Zu einer Zeile gehoert alles darunter, was weiter eingerueckt ist.
 * Das passt fuer alle Sprachen; in Markdown zaehlen dazu die Ueberschriften.
 */
final class Folding {
    private final CodeArea area;
    private final boolean markdown;
    /** Anfangszeile -> letzte Zeile des Abschnitts. */
    private Map<Integer, Integer> regions = Map.of();
    private boolean closing;

    Folding(CodeArea area, Language language) {
        this.area = area;
        markdown = "markdown".equals(language.id());
    }

    void update() {
        regions = regions(area.getParagraphs().stream().map(p -> p.getText()).toList(), markdown);
    }

    boolean starts(int line) {
        return regions.containsKey(line);
    }

    /** Ob der Abschnitt, der hier beginnt, zugeklappt ist. */
    boolean closed(int line) {
        return line + 1 < area.getParagraphs().size() && !area.isFolded(line) && area.isFolded(line + 1);
    }

    /** Klappt den Abschnitt auf oder zu, der hier beginnt; sonst den, in dem die Zeile liegt. @return seine erste Zeile, -1 = keiner */
    int toggle(int line) {
        update();
        if (closed(line)) {
            area.unfoldParagraphs(line);
            return line;
        }
        int start = regions.containsKey(line) ? line : enclosing(line);
        if (start >= 0) close(start);
        return start;
    }

    private int enclosing(int line) {
        return regions.entrySet().stream().filter(r -> r.getKey() < line && line <= r.getValue())
                .mapToInt(Map.Entry::getKey).max().orElse(-1);
    }

    @SuppressWarnings("PMD.UnusedAssignment") // waehrend des Einklappens liest reveal das Feld
    private void close(int start) {
        int end = regions.get(start);
        int caret = area.getCurrentParagraph();
        if (caret > start && caret <= end) area.moveTo(start, area.getParagraphLength(start));
        closing = true; // der Cursor wandert dabei kurz hindurch, das soll nichts aufklappen
        try {
            area.foldParagraphs(start, end);
        } finally {
            closing = false;
        }
    }

    /** Alles Aeussere zu; was darin liegt, bleibt beim Aufklappen offen. */
    void closeAll() {
        update();
        int done = -1;
        for (int line = 0; line < area.getParagraphs().size(); line++) {
            if (line <= done || !regions.containsKey(line)) continue;
            close(line);
            done = regions.get(line);
        }
    }

    void openAll() {
        for (int line = 0; line < area.getParagraphs().size(); line++) {
            if (closed(line)) area.unfoldParagraphs(line);
        }
    }

    /** Oeffnet, was die Zeile verbirgt, etwa nach einem Sprung zu einem Suchtreffer. @return erste Zeile, -1 = war offen */
    int reveal(int line) {
        if (closing || line >= area.getParagraphs().size() || !area.isFolded(line)) return -1;
        int start = line;
        while (start > 0 && area.isFolded(start)) start--;
        area.unfoldParagraphs(start);
        return start;
    }

    /** Naechste sichtbare Zeile hinter einem eingeklappten Abschnitt; -1, wenn daneben nichts eingeklappt ist. */
    int beyond(int line, int by) {
        int next = line + by;
        if (next < 0 || next >= area.getParagraphs().size() || !area.isFolded(next)) return -1;
        while (next >= 0 && next < area.getParagraphs().size() && area.isFolded(next)) next += by;
        return next >= 0 && next < area.getParagraphs().size() ? next : line;
    }

    static Map<Integer, Integer> regions(List<String> lines, boolean markdown) {
        Map<Integer, Integer> found = new HashMap<>();
        // Offene Abschnitte: Zeile und Tiefe; die zuletzt gesehene Textzeile beendet sie
        java.util.ArrayDeque<int[]> open = new java.util.ArrayDeque<>();
        int lastText = -1;
        boolean code = false;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (l.isBlank()) continue;
            if (markdown && l.startsWith("```")) code = !code;
            int depth = markdown ? headingDepth(l, code) : indent(l);
            while (!open.isEmpty() && depth <= open.peek()[1]) end(found, open.pop()[0], lastText);
            if (!markdown || depth < 100) open.push(new int[]{i, depth});
            lastText = i;
        }
        while (!open.isEmpty()) end(found, open.pop()[0], lastText);
        return found;
    }

    private static void end(Map<Integer, Integer> found, int start, int last) {
        if (last > start) found.put(start, last);
    }

    /** 1 bis 6 fuer Ueberschriften, sonst tiefer als jede. */
    private static int headingDepth(String l, boolean code) {
        int n = 0;
        while (n < l.length() && l.charAt(n) == '#') n++;
        return !code && n > 0 && n <= 6 && n < l.length() && l.charAt(n) == ' ' ? n : 100;
    }

    private static int indent(String l) {
        int n = 0;
        for (int i = 0; i < l.length(); i++) {
            if (l.charAt(i) == '\t') n += 4;
            else if (l.charAt(i) == ' ') n++;
            else break;
        }
        return n;
    }
}
