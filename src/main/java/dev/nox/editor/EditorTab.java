package dev.nox.editor;

import dev.nox.core.Async;
import dev.nox.core.Settings;
import dev.nox.ext.AppContext;
import dev.nox.ext.Workspace.Tone;
import dev.nox.ui.Dialogs;
import dev.nox.ui.NoxTab;
import dev.nox.ui.Ui;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.util.Duration;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.LineNumberFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/** Code-Editor fuer eine Datei. */
public final class EditorTab extends NoxTab {
    /** Darueber wird nicht mehr gefaerbt, damit Tippen fluessig bleibt. */
    private static final int HIGHLIGHT_LIMIT = 1_500_000;
    private static final String OPEN = "([{\"'`";
    private static final String CLOSE = ")]}\"'`";

    private final AppContext app;
    private final Path file;
    private final Language language;
    private final Highlighter highlighter;
    private final CodeArea area = new CodeArea();
    private final BorderPane root = new BorderPane();
    private final FindBar findBar;
    private final Completion completion;
    private final Label position = Ui.label("", "muted", "small");
    private final Label encoding = Ui.label("", "muted", "small");
    private final PauseTransition highlightDelay = new PauseTransition(Duration.millis(90));
    private final Runnable unsubscribe;

    private TextFile source;
    private int pendingLine;
    private long highlightRun;

    public EditorTab(AppContext app, Path file) {
        super(file.getFileName().toString(), "fth-file-text");
        this.app = app;
        this.file = file;
        language = app.languages.of(file);
        highlighter = new Highlighter(language);
        tooltipProperty().set(file.toString());

        area.getStyleClass().add("code-area");
        area.setParagraphGraphicFactory(LineNumberFactory.get(area));
        area.setEditable(false);
        VirtualizedScrollPane<CodeArea> scroll = new VirtualizedScrollPane<>(area);
        scroll.getStyleClass().add("editor-scroll");
        findBar = new FindBar(area, () -> root.setTop(null));
        completion = new Completion(area, language.keywords());

        Label path = Ui.label(file.toString(), "muted", "small");
        path.setMinWidth(0);
        Label languageName = Ui.label(language.name(), "muted", "small");
        for (Label l : new Label[]{position, encoding, languageName}) l.setMinWidth(Label.USE_PREF_SIZE);
        HBox status = new HBox(16, path, Ui.spacer(), position, encoding, languageName);
        status.setAlignment(Pos.CENTER_LEFT);
        status.getStyleClass().add("editor-status");
        root.setCenter(scroll);
        root.setBottom(status);
        root.getStyleClass().add("editor");

        area.addEventFilter(KeyEvent.KEY_PRESSED, this::onKeyPressed);
        area.addEventFilter(KeyEvent.KEY_TYPED, this::onKeyTyped);
        area.plainTextChanges().subscribe(c -> {
            updateModified();
            highlightDelay.playFromStart();
        });
        area.caretPositionProperty().addListener((o, a, b) -> updatePosition());
        highlightDelay.setOnFinished(e -> highlight());

        applySettings(null);
        unsubscribe = app.settings.onChange(this::applySettings);
        load();
    }

    private void applySettings(Settings ignored) {
        Settings.Editor e = app.prefs().editor;
        area.setStyle("-fx-font-family:\"" + app.prefs().terminal.fontFamily.replace("\"", "") + "\";-fx-font-size:" + e.fontSize + "px;");
        area.setWrapText(e.wordWrap);
    }

    // ---------------------------------------------------------------- Laden und Speichern

    private void load() {
        Async.run(() -> TextFile.load(file), t -> {
            source = t;
            int caret = Math.min(area.getCaretPosition(), t.text().length());
            area.replaceText(t.text());
            area.getUndoManager().forgetHistory();
            area.moveTo(caret);
            area.setEditable(true);
            encoding.setText(t.charset().displayName() + " · " + (t.crlf() ? "CRLF" : "LF"));
            updateModified();
            updatePosition();
            if (pendingLine > 0) goToLine(pendingLine);
        }, t -> {
            app.workspace().toast(file.getFileName() + ": " + message(t), Tone.ERROR);
            app.workspace().closeTab(this);
        });
    }

    private static String message(Throwable t) {
        return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
    }

    private void updateModified() {
        modifiedProperty().set(source != null && area.getLength() != source.text().length()
                || source != null && !area.getText().equals(source.text()));
    }

    /** Liefert false, wenn nicht gespeichert wurde. */
    public boolean save() {
        if (source == null) return false;
        if (source.changedOnDisk(file) && !app.workspace().confirm("Datei wurde außerhalb geändert",
                file.getFileName() + " hat sich seit dem Öffnen auf der Platte geändert. Trotzdem überschreiben?",
                "Überschreiben")) {
            return false;
        }
        if (app.prefs().editor.trimTrailingWhitespace) trimTrailingWhitespace();
        try {
            source = source.save(file, area.getText());
            encoding.setText(source.charset().displayName() + " · " + (source.crlf() ? "CRLF" : "LF"));
            updateModified();
            app.git.refresh();
            return true;
        } catch (IOException e) {
            app.workspace().toast("Speichern fehlgeschlagen: " + message(e), Tone.ERROR);
            return false;
        }
    }

    private void trimTrailingWhitespace() {
        String trimmed = area.getText().replaceAll("(?m)[ \\t]++$", "");
        if (trimmed.equals(area.getText())) return;
        int line = area.getCurrentParagraph();
        int column = area.getCaretColumn();
        area.replaceText(trimmed);
        area.moveTo(line, Math.min(column, area.getParagraphLength(line)));
    }

    /** Aenderungen von aussen uebernehmen, aber nur, wenn hier nichts Ungespeichertes liegt. */
    private void reloadIfChanged() {
        if (source == null || modifiedProperty().get() || !Files.exists(file) || !source.changedOnDisk(file)) return;
        load();
    }

    @Override
    public boolean confirmClose() {
        if (!modifiedProperty().get()) return true;
        return switch (Dialogs.askSave(root.getScene(), file.getFileName().toString())) {
            case SAVE -> save();
            case DISCARD -> true;
            case CANCEL -> false;
        };
    }

    /** Speichert und startet die Datei mit dem Befehl ihrer Sprache. */
    public void run() {
        if (language.run() == null) {
            app.workspace().toast("Für " + language.name() + " ist kein Startbefehl hinterlegt.", Tone.INFO);
            return;
        }
        if (modifiedProperty().get() && !save()) return;
        app.workspace().runInTerminal(file.getParent(),
                shell -> language.run().replace("{file}", shell.quote(file.toString())));
    }

    // ---------------------------------------------------------------- Darstellung

    private void highlight() {
        String text = area.getText();
        if (text.length() > HIGHLIGHT_LIMIT || text.isEmpty()) return;
        long run = ++highlightRun;
        Async.run(() -> highlighter.highlight(text), spans -> {
            // Wurde inzwischen weitergetippt, passt das Ergebnis nicht mehr zum Text.
            if (run == highlightRun && area.getLength() == text.length()) area.setStyleSpans(0, spans);
        });
    }

    private void updatePosition() {
        position.setText("Zeile " + (area.getCurrentParagraph() + 1) + ", Spalte " + (area.getCaretColumn() + 1));
    }

    public void goToLine(int line) {
        if (source == null) {
            pendingLine = line;
            return;
        }
        pendingLine = 0;
        int p = Math.max(0, Math.min(line - 1, area.getParagraphs().size() - 1));
        area.moveTo(p, 0);
        area.showParagraphAtCenter(p);
        area.requestFocus();
    }

    // ---------------------------------------------------------------- Tastatur

    private void onKeyPressed(KeyEvent e) {
        if (completion.handle(e)) {
            e.consume();
            return;
        }
        boolean ctrl = e.isControlDown() && !e.isAltDown();
        boolean alt = e.isAltDown() && !e.isControlDown();
        KeyCode c = e.getCode();
        if (ctrl && !e.isShiftDown() && c == KeyCode.S) save();
        else if (ctrl && !e.isShiftDown() && c == KeyCode.F) showFind(false);
        else if (ctrl && !e.isShiftDown() && c == KeyCode.H) showFind(true);
        else if (ctrl && c == KeyCode.G && !e.isShiftDown()) askLine();
        else if (ctrl && c == KeyCode.SPACE) completion.show();
        else if (ctrl && c == KeyCode.D && !e.isShiftDown()) duplicateLine();
        else if (ctrl && (c == KeyCode.NUMBER_SIGN || c == KeyCode.SLASH || c == KeyCode.DIVIDE)) toggleComment();
        else if (alt && (c == KeyCode.UP || c == KeyCode.DOWN)) moveLines(c == KeyCode.UP ? -1 : 1);
        else if (c == KeyCode.ESCAPE && root.getTop() != null) root.setTop(null);
        else if (c == KeyCode.ENTER && !ctrl && !alt) newLine();
        else if (c == KeyCode.TAB && !ctrl && !alt) indent(e.isShiftDown());
        else if (c == KeyCode.BACK_SPACE && !ctrl && !alt && deletePair()) { /* erledigt */ }
        else return;
        e.consume();
    }

    private void onKeyTyped(KeyEvent e) {
        String ch = e.getCharacter();
        if (!area.isEditable() || ch.length() != 1 || ch.charAt(0) < ' ') return;
        boolean altGr = e.isControlDown() && e.isAltDown();
        if ((e.isControlDown() || e.isAltDown()) && !altGr) return;
        if (app.prefs().editor.autoCloseBrackets && typePair(ch.charAt(0))) {
            e.consume();
        } else if (app.prefs().editor.autoComplete) {
            completion.scheduleAfterTyping(ch.charAt(0));
        }
    }

    /** Klammern und Anfuehrungszeichen paarweise setzen, Auswahl umschliessen, schliessende ueberspringen. */
    private boolean typePair(char ch) {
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
        area.insertText(caret, "" + ch + close);
        area.moveTo(caret + 1);
        return true;
    }

    private boolean deletePair() {
        int caret = area.getCaretPosition();
        if (!app.prefs().editor.autoCloseBrackets || area.getSelection().getLength() > 0
                || caret == 0 || caret >= area.getLength()) return false;
        String around = area.getText(caret - 1, caret + 1);
        int i = OPEN.indexOf(around.charAt(0));
        if (i < 0 || CLOSE.charAt(i) != around.charAt(1)) return false;
        area.deleteText(caret - 1, caret + 1);
        return true;
    }

    private String indentUnit() {
        Settings.Editor e = app.prefs().editor;
        return e.insertSpaces ? " ".repeat(e.tabSize) : "\t";
    }

    /** Einrueckung uebernehmen und nach einer oeffnenden Klammer vertiefen. */
    private void newLine() {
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
        return area.offsetToPosition(area.getSelection().getStart(), org.fxmisc.richtext.model.TwoDimensional.Bias.Forward).getMajor();
    }

    private int lastSelectedLine() {
        int first = firstSelectedLine();
        var end = area.offsetToPosition(area.getSelection().getEnd(), org.fxmisc.richtext.model.TwoDimensional.Bias.Forward);
        // Endet die Auswahl am Zeilenanfang, gehoert diese Zeile nicht mehr dazu.
        return end.getMinor() == 0 && end.getMajor() > first ? end.getMajor() - 1 : end.getMajor();
    }

    private interface LineEdit {
        String apply(String line);
    }

    private void editLines(LineEdit edit) {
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

    private void indent(boolean back) {
        if (!area.isEditable()) return;
        String unit = indentUnit();
        if (back) {
            editLines(l -> l.startsWith("\t") ? l.substring(1)
                    : l.substring(Math.min(app.prefs().editor.tabSize, leadingWhitespace(l).length())));
        } else if (area.getSelectedText().contains("\n")) {
            editLines(l -> l.isBlank() ? l : unit + l);
        } else {
            area.replaceSelection(unit);
        }
    }

    private void toggleComment() {
        String mark = language.lineComment();
        if (mark == null || !area.isEditable()) return;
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

    private void duplicateLine() {
        if (!area.isEditable()) return;
        int line = area.getCurrentParagraph();
        int column = area.getCaretColumn();
        area.insertText(line, area.getParagraphLength(line), "\n" + area.getText(line));
        area.moveTo(line + 1, column);
    }

    private void moveLines(int direction) {
        if (!area.isEditable()) return;
        int first = firstSelectedLine();
        int last = lastSelectedLine();
        int other = direction < 0 ? first - 1 : last + 1;
        if (other < 0 || other >= area.getParagraphs().size()) return;
        String moved = area.getText(first, 0, last, area.getParagraphLength(last));
        String neighbour = area.getText(other);
        int column = area.getCaretColumn();
        int line = area.getCurrentParagraph();
        int from = Math.min(first, other);
        int to = Math.max(last, other);
        area.replaceText(from, 0, to, area.getParagraphLength(to),
                direction < 0 ? moved + "\n" + neighbour : neighbour + "\n" + moved);
        area.moveTo(line + direction, Math.min(column, area.getParagraphLength(line + direction)));
    }

    private void showFind(boolean replace) {
        root.setTop(findBar);
        findBar.open(area.getSelectedText(), replace);
    }

    private void askLine() {
        app.workspace().prompt("Gehe zu Zeile", "1 bis " + area.getParagraphs().size(), "").ifPresent(s -> {
            try {
                goToLine(Integer.parseInt(s.trim()));
            } catch (NumberFormatException ignored) {
                // keine Zahl eingegeben
            }
        });
    }

    // ---------------------------------------------------------------- Tab

    @Override
    public Node content() { return root; }

    @Override
    public String key() { return "file:" + file; }

    public Path file() { return file; }

    @Override
    public Optional<Path> directory() { return Optional.ofNullable(file.getParent()); }

    @Override
    public void onShown() {
        reloadIfChanged();
        area.requestFocus();
    }

    @Override
    public void onHidden() {
        completion.hide();
    }

    @Override
    public void dispose() {
        unsubscribe.run();
        completion.hide();
        area.dispose();
    }
}
