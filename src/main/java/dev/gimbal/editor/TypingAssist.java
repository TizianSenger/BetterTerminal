package dev.gimbal.editor;

import dev.gimbal.core.Settings;
import javafx.scene.input.KeyEvent;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.model.TwoDimensional.Bias;

import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/** Schreibhilfen, die ohne Sprachserver auskommen: Klammern, Einrueckung, Kommentare, Zeilen verschieben. */
final class TypingAssist {
    private static final String OPEN = "([{\"'`";
    private static final String CLOSE = ")]}\"'`";

    private final CodeArea area;
    private final Language language;
    private final Supplier<Settings.Editor> prefs;

    TypingAssist(CodeArea area, Language language, Supplier<Settings.Editor> prefs) {
        this.area = area;
        this.language = language;
        this.prefs = prefs;
    }

    /** Ob die Taste ein Zeichen schreibt und kein Kuerzel ist; AltGr meldet Windows als Strg+Alt. */
    static boolean isText(KeyEvent e) {
        String ch = e.getCharacter();
        return ch.length() == 1 && ch.charAt(0) >= ' ' && e.isControlDown() == e.isAltDown();
    }

    /** @return true, wenn hier schon alles erledigt ist */
    boolean typed(KeyEvent e) {
        return isText(e) && typePair(e.getCharacter().charAt(0));
    }

    /** Klammern und Anfuehrungszeichen paarweise setzen, Auswahl umschliessen, schliessende ueberspringen. */
    boolean typePair(char ch) {
        if (!prefs.get().autoCloseBrackets) return false;
        int caret = area.getCaretPosition();
        char next = caret < area.getLength() ? area.getText(caret, caret + 1).charAt(0) : ' ';
        if (area.getSelection().getLength() == 0 && next == ch && CLOSE.indexOf(ch) >= 0) {
            area.moveTo(caret + 1);
            return true;
        }
        int i = OPEN.indexOf(ch);
        if (i < 0) return false;
        char close = CLOSE.charAt(i);
        if (area.getSelection().getLength() > 0) {
            int start = area.getSelection().getStart();
            String selected = area.getSelectedText();
            area.replaceSelection(ch + selected + close);
            area.selectRange(start + 1, start + 1 + selected.length());
            return true;
        }
        char before = caret > 0 ? area.getText(caret - 1, caret).charAt(0) : ' ';
        boolean quote = ch == close;
        if (quote && (Character.isLetterOrDigit(before) || before == ch)) return false;
        if (!Character.isWhitespace(next) && ")]},;".indexOf(next) < 0) return false;
        area.insertText(caret, String.valueOf(new char[]{ch, close}));
        area.moveTo(caret + 1);
        return true;
    }

    boolean deletePair() {
        int caret = area.getCaretPosition();
        if (!prefs.get().autoCloseBrackets || area.getSelection().getLength() > 0
                || caret == 0 || caret >= area.getLength()) return false;
        String around = area.getText(caret - 1, caret + 1);
        int i = OPEN.indexOf(around.charAt(0));
        if (i < 0 || CLOSE.charAt(i) != around.charAt(1)) return false;
        area.deleteText(caret - 1, caret + 1);
        return true;
    }

    String indentUnit() {
        Settings.Editor e = prefs.get();
        return e.insertSpaces ? " ".repeat(e.tabSize) : "\t";
    }

    /** Einrueckung uebernehmen und nach einer oeffnenden Klammer vertiefen. */
    void newLine() {
        if (!area.isEditable()) return;
        area.replaceSelection("");
        int caret = area.getCaretPosition();
        String before = area.getText(area.getCurrentParagraph(), 0, area.getCurrentParagraph(), area.getCaretColumn());
        String indent = leadingWhitespace(before);
        String trimmed = before.stripTrailing();
        char last = trimmed.isEmpty() ? ' ' : trimmed.charAt(trimmed.length() - 1);
        boolean opens = "{[(".indexOf(last) >= 0 || last == ':' && "python".equals(language.id());
        char next = caret < area.getLength() ? area.getText(caret, caret + 1).charAt(0) : ' ';
        String insert = "\n" + indent + (opens ? indentUnit() : "");
        if (opens && "}])".indexOf(next) >= 0) {
            area.insertText(caret, insert + "\n" + indent);
            area.moveTo(caret + insert.length());
        } else {
            area.insertText(caret, insert);
        }
        area.requestFollowCaret();
    }

    private static String leadingWhitespace(String s) {
        int i = 0;
        while (i < s.length() && (s.charAt(i) == ' ' || s.charAt(i) == '\t')) i++;
        return s.substring(0, i);
    }

    private int firstSelectedLine() {
        return area.offsetToPosition(area.getSelection().getStart(), Bias.Forward).getMajor();
    }

    private int lastSelectedLine() {
        int first = firstSelectedLine();
        var end = area.offsetToPosition(area.getSelection().getEnd(), Bias.Forward);
        // Endet die Auswahl am Zeilenanfang, gehoert diese Zeile nicht mehr dazu.
        return end.getMinor() == 0 && end.getMajor() > first ? end.getMajor() - 1 : end.getMajor();
    }

    private void editLines(UnaryOperator<String> edit) {
        int first = firstSelectedLine();
        int last = lastSelectedLine();
        int start = area.getAbsolutePosition(first, 0);
        int end = area.getAbsolutePosition(last, area.getParagraphLength(last));
        StringBuilder out = new StringBuilder();
        for (int i = first; i <= last; i++) {
            if (i > first) out.append('\n');
            out.append(edit.apply(area.getText(i)));
        }
        boolean selected = area.getSelection().getLength() > 0;
        int fromEnd = area.getLength() - area.getCaretPosition();
        area.replaceText(start, end, out.toString());
        if (selected) area.selectRange(start, start + out.length());
        else area.moveTo(Math.max(start, Math.min(start + out.length(), area.getLength() - fromEnd)));
    }

    void indent(boolean back) {
        if (!area.isEditable()) return;
        String unit = indentUnit();
        if (back) {
            editLines(l -> l.startsWith("\t") ? l.substring(1)
                    : l.substring(Math.min(prefs.get().tabSize, leadingWhitespace(l).length())));
        } else if (area.getSelectedText().contains("\n")) {
            editLines(l -> l.isBlank() ? l : unit + l);
        } else {
            area.replaceSelection(unit);
        }
    }

    void toggleComment() {
        String mark = language.lineComment();
        if (!area.isEditable()) return;
        if (mark == null) {
            if (!language.blockComment().isEmpty()) toggleBlockComment(language.blockComment().get(0), language.blockComment().get(1));
            return;
        }
        boolean allCommented = true;
        int indent = Integer.MAX_VALUE;
        for (int i = firstSelectedLine(); i <= lastSelectedLine(); i++) {
            String l = area.getText(i);
            if (l.isBlank()) continue;
            allCommented &= l.stripLeading().startsWith(mark);
            indent = Math.min(indent, leadingWhitespace(l).length());
        }
        int column = indent == Integer.MAX_VALUE ? 0 : indent;
        if (allCommented && indent != Integer.MAX_VALUE) {
            editLines(l -> {
                int at = l.indexOf(mark);
                if (at < 0) return l;
                int end = at + mark.length();
                if (end < l.length() && l.charAt(end) == ' ') end++;
                return l.substring(0, at) + l.substring(end);
            });
        } else {
            editLines(l -> l.isBlank() ? l : l.substring(0, column) + mark + " " + l.substring(column));
        }
    }

    /** Ohne Auswahl gilt die Zeile; die Einrueckung bleibt davor. */
    private void toggleBlockComment(String open, String close) {
        int start = area.getSelection().getStart();
        int end = area.getSelection().getEnd();
        if (start == end) {
            start = area.getAbsolutePosition(area.getCurrentParagraph(), 0);
            end = start + area.getParagraphLength(area.getCurrentParagraph());
        }
        String text = area.getText(start, end);
        String inner = text.strip();
        if (inner.isEmpty()) return;
        int from = start + text.indexOf(inner);
        boolean commented = inner.startsWith(open) && inner.endsWith(close) && inner.length() >= open.length() + close.length();
        if (!commented && inner.contains(close)) return; // verschachteln geht nicht
        String now = commented ? inner.substring(open.length(), inner.length() - close.length()).strip() : open + " " + inner + " " + close;
        boolean selected = area.getSelection().getLength() > 0;
        area.replaceText(from, from + inner.length(), now);
        if (selected) area.selectRange(from, from + now.length());
        else area.moveTo(from + now.length());
    }

    /** Verdoppelt die Auswahl, sonst die Zeile. */
    void duplicateLine() {
        if (!area.isEditable()) return;
        if (area.getSelection().getLength() > 0) {
            int end = area.getSelection().getEnd();
            String text = area.getSelectedText();
            area.insertText(end, text);
            area.selectRange(end, end + text.length());
            return;
        }
        int line = area.getCurrentParagraph();
        int column = area.getCaretColumn();
        area.insertText(line, area.getParagraphLength(line), "\n" + area.getText(line));
        area.moveTo(line + 1, column);
    }

    /** Fuer Tests. */
    void selectFirstLines(int count) {
        area.selectRange(0, 0, count - 1, area.getParagraphLength(count - 1));
    }

    void moveLines(int direction) {
        if (!area.isEditable()) return;
        int first = firstSelectedLine();
        int last = lastSelectedLine();
        int other = direction < 0 ? first - 1 : last + 1;
        if (other < 0 || other >= area.getParagraphs().size()) return;
        String moved = area.getText(first, 0, last, area.getParagraphLength(last));
        String neighbour = area.getText(other);
        boolean selected = area.getSelection().getLength() > 0;
        int column = area.getCaretColumn();
        int line = area.getCurrentParagraph();
        int from = Math.min(first, other);
        int to = Math.max(last, other);
        area.replaceText(from, 0, to, area.getParagraphLength(to),
                direction < 0 ? moved + "\n" + neighbour : neighbour + "\n" + moved);
        if (selected) { // ausgewaehlt lassen, damit man weiterschieben kann
            area.selectRange(first + direction, 0, last + direction, area.getParagraphLength(last + direction));
        } else {
            area.moveTo(line + direction, Math.min(column, area.getParagraphLength(line + direction)));
        }
    }
}
