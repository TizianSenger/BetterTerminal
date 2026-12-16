package dev.nox.editor;

import dev.nox.core.Async;
import dev.nox.core.Settings;
import dev.nox.core.Settings.MarkdownMode;
import dev.nox.core.Texts;
import dev.nox.ext.AppContext;
import dev.nox.ext.Workspace.Tone;
import dev.nox.lsp.TextEdits;
import dev.nox.ui.Dialogs;
import dev.nox.ui.NoxTab;
import dev.nox.ui.Ui;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.eclipse.lsp4j.TextEdit;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.LineNumberFactory;
import org.fxmisc.richtext.MultiChangeBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntFunction;

/** Code-Editor fuer eine Datei. */
public final class EditorTab extends NoxTab {
    /** Darueber wird nicht mehr gefaerbt, damit Tippen fluessig bleibt. */
    private static final int HIGHLIGHT_LIMIT = 1_500_000;

    private final AppContext app;
    private final Path file;
    private final Language language;
    private final Highlighter highlighter;
    private final CodeArea area = new CodeArea();
    private final BorderPane root = new BorderPane();
    private final FindBar findBar;
    private final EditorIntelligence intelligence;
    private final VBox top = new VBox();
    private final LanguageSupportView support;
    private final TypingAssist typing;
    private final Label position = Ui.label("", "muted", "small");
    private final Label encoding = Ui.label("", "muted", "small");
    private final PauseTransition highlightDelay = new PauseTransition(Duration.millis(90));
    private final Runnable unsubscribe;

    private TextFile source;
    private int pendingLine;
    private long highlightRun;
    private Map<Integer, String> gutterMarks = Map.of();
    private final IntFunction<Node> lineNumbers = LineNumberFactory.get(area);

    public EditorTab(AppContext app, Path file) {
        super(file.getFileName().toString(), "fth-file-text");
        this.app = app;
        this.file = file;
        language = app.languages.of(file);
        highlighter = new Highlighter(language);
        tooltipProperty().set(file.toString());

        area.getStyleClass().add("code-area");
        area.setEditable(false);
        VirtualizedScrollPane<CodeArea> scroll = new VirtualizedScrollPane<>(area);
        scroll.getStyleClass().add("editor-scroll");
        findBar = new FindBar(area, this::hideFind);
        intelligence = new EditorIntelligence(app, this, area, file, language, this::highlight);
        area.setParagraphGraphicFactory(this::gutter);
        typing = new TypingAssist(area, language, () -> app.prefs().editor);
        support = new LanguageSupportView(app, intelligence, top);

        Label path = Ui.label(file.toString(), "muted", "small");
        path.setMinWidth(0);
        Label languageName = Ui.label(language.name(), "muted", "small");
        for (Label l : new Label[]{position, encoding, languageName}) l.setMinWidth(Label.USE_PREF_SIZE);
        HBox status = new HBox(16, path, Ui.spacer(), support.problems(), support.state(), position, encoding, languageName);
        path.visibleProperty().bind(status.widthProperty().greaterThan(560));
        encoding.visibleProperty().bind(status.widthProperty().greaterThan(420));
        encoding.managedProperty().bind(encoding.visibleProperty());
        status.setAlignment(Pos.CENTER_LEFT);
        status.getStyleClass().add("editor-status");
        root.setTop(top);
        root.setCenter(language.id().equals("markdown") ? markdown(scroll) : scroll);
        root.setBottom(status);
        root.getStyleClass().add("editor");

        area.setContextMenu(contextMenu());
        area.addEventHandler(MouseEvent.MOUSE_CLICKED, e -> {
            if (e.isControlDown() && e.getButton() == MouseButton.PRIMARY && intelligence.available()) {
                intelligence.definition(area.hit(e.getX(), e.getY()).getInsertionIndex());
            }
        });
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

    /** Quelltext und Vorschau nebeneinander, mit Umschalter. */
    private Node markdown(Node source) {
        MarkdownView preview = new MarkdownView(app, file.getParent());
        PauseTransition delay = new PauseTransition(Duration.millis(200));
        delay.setOnFinished(e -> preview.show(area.getText()));
        area.plainTextChanges().subscribe(c -> delay.playFromStart());

        SplitPane split = new SplitPane();
        ToggleGroup group = new ToggleGroup();
        HBox modes = new HBox(2);
        modes.getStyleClass().add("mode-bar");
        modes.setAlignment(Pos.CENTER_RIGHT);
        for (MarkdownMode m : MarkdownMode.values()) {
            ToggleButton b = new ToggleButton(switch (m) {
                case SOURCE -> "Quelltext";
                case SPLIT -> "Geteilt";
                case PREVIEW -> "Vorschau";
            });
            b.getStyleClass().add("mode-button");
            b.setToggleGroup(group);
            b.setFocusTraversable(false);
            b.selectedProperty().addListener((o, a, on) -> {
                if (!on) return;
                split.getItems().setAll(switch (m) {
                    case SOURCE -> List.of(source);
                    case SPLIT -> List.of(source, preview);
                    case PREVIEW -> List.of(preview);
                });
                if (app.prefs().editor.markdownMode != m) app.settings.updateQuietly(s -> s.editor.markdownMode = m);
            });
            modes.getChildren().add(b);
            if (m == app.prefs().editor.markdownMode) b.setSelected(true);
        }
        group.selectedToggleProperty().addListener((o, a, b) -> {
            if (b == null && a != null) a.setSelected(true);
        });
        top.getChildren().add(modes);
        return split;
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
            intelligence.loaded();
            if (pendingLine > 0) goToLine(pendingLine);
            else if (caret == 0) area.showParagraphAtTop(0); // sonst bleibt die Ansicht am Textende stehen
        }, t -> {
            app.workspace().toast(file.getFileName() + ": " + Texts.message(t), Tone.ERROR);
            app.workspace().closeTab(this);
        });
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
            intelligence.saved();
            app.git.refresh();
            return true;
        } catch (IOException e) {
            app.workspace().toast("Speichern fehlgeschlagen: " + Texts.message(e), Tone.ERROR);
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
            if (run != highlightRun || area.getLength() != text.length()) return;
            area.setStyleSpans(0, intelligence.decorate(spans));
            refreshGutter();
        });
    }

    /** Zeilennummer mit farbigem Strich, wenn in der Zeile ein Problem steckt. */
    private Node gutter(int line) {
        Node number = lineNumbers.apply(line);
        Region mark = new Region();
        mark.getStyleClass().add("gutter-mark");
        String style = line < area.getParagraphs().size() ? intelligence.gutterStyle(line) : null;
        if (style != null) mark.getStyleClass().add(style);
        return new HBox(mark, number);
    }

    private void refreshGutter() {
        Map<Integer, String> now = new HashMap<>();
        for (int i = 0; i < area.getParagraphs().size(); i++) {
            String s = intelligence.gutterStyle(i);
            if (s != null) now.put(i, s);
        }
        Set<Integer> changed = new HashSet<>(now.keySet());
        changed.addAll(gutterMarks.keySet());
        changed.removeIf(i -> Objects.equals(now.get(i), gutterMarks.get(i)) || i >= area.getParagraphs().size());
        gutterMarks = now;
        changed.forEach(area::recreateParagraphGraphic);
    }

    // ---------------------------------------------------------------- Sprachserver

    private ContextMenu contextMenu() {
        ContextMenu m = new ContextMenu(
                item("Korrekturen und Umbauten …", "Alt+Enter", intelligence::actions),
                item("Umbenennen …", "F2", intelligence::rename),
                item("Zur Definition", "F12", () -> intelligence.definition(area.getCaretPosition())),
                item("Verwendungen suchen", "Umschalt+F12", intelligence::references),
                item("Formatieren", "Umschalt+Alt+F", intelligence::format),
                item("Imports ordnen", "Umschalt+Alt+O", intelligence::organizeImports),
                new SeparatorMenuItem(),
                item("Ausschneiden", "Strg+X", area::cut),
                item("Kopieren", "Strg+C", area::copy),
                item("Einfügen", "Strg+V", area::paste));
        return m;
    }

    private static MenuItem item(String text, String keys, Runnable action) {
        Label l = new Label(text);
        l.setMinWidth(210);
        MenuItem i = new CustomMenuItem(new HBox(l, Ui.label(keys, "muted")), true);
        i.setOnAction(e -> action.run());
        return i;
    }

    /** Fuer Befehlspalette und Erweiterungen: rename, actions, definition, references, format, imports, symbols, next, previous. */
    public void command(String name) {
        switch (name) {
            case "rename" -> intelligence.rename();
            case "actions" -> intelligence.actions();
            case "definition" -> intelligence.definition(area.getCaretPosition());
            case "references" -> intelligence.references();
            case "format" -> intelligence.format();
            case "imports" -> intelligence.organizeImports();
            case "symbols" -> intelligence.symbols();
            case "next" -> intelligence.nextProblem(1);
            case "previous" -> intelligence.nextProblem(-1);
            default -> throw new IllegalArgumentException(name);
        }
    }

    /** Aenderungen des Sprachservers als ein zusammenhaengender Schritt; der Cursor bleibt an seiner Stelle. */
    void applyEdits(List<? extends TextEdit> edits) {
        if (edits.isEmpty() || !area.isEditable()) return;
        String text = area.getText();
        int caret = area.getCaretPosition();
        int shift = 0;
        MultiChangeBuilder<Collection<String>, String, Collection<String>> change = area.createMultiChange(edits.size());
        for (TextEdits.Replacement r : TextEdits.replacements(text, edits)) {
            change.replaceTextAbsolutely(r.start(), r.end(), r.text());
            if (r.end() <= caret) shift += r.text().length() - (r.end() - r.start());
        }
        change.commit();
        area.moveTo(Math.max(0, Math.min(area.getLength(), caret + shift)));
    }

    /** Vor dem Umbenennen der Datei: alles auf die Platte, ohne Rueckfragen. */
    boolean saveForMove() {
        return !modifiedProperty().get() || save();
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
        if (intelligence.handleKey(e)) {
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
        else if (ctrl && c == KeyCode.SPACE) intelligence.completeNow();
        else if (alt && c == KeyCode.ENTER || ctrl && c == KeyCode.PERIOD) intelligence.actions();
        else if (c == KeyCode.F2) intelligence.rename();
        else if (c == KeyCode.F12 && e.isShiftDown()) intelligence.references();
        else if (c == KeyCode.F12) intelligence.definition(area.getCaretPosition());
        else if (c == KeyCode.F8) intelligence.nextProblem(e.isShiftDown() ? -1 : 1);
        else if (alt && e.isShiftDown() && c == KeyCode.F) intelligence.format();
        else if (alt && e.isShiftDown() && c == KeyCode.O) intelligence.organizeImports();
        else if (ctrl && c == KeyCode.D && !e.isShiftDown()) typing.duplicateLine();
        else if (ctrl && (c == KeyCode.NUMBER_SIGN || c == KeyCode.SLASH || c == KeyCode.DIVIDE)) typing.toggleComment();
        else if (alt && (c == KeyCode.UP || c == KeyCode.DOWN)) typing.moveLines(c == KeyCode.UP ? -1 : 1);
        else if (c == KeyCode.ESCAPE && top.getChildren().contains(findBar)) hideFind();
        else if (c == KeyCode.ENTER && !ctrl && !alt) typing.newLine();
        else if (c == KeyCode.TAB && !ctrl && !alt) typing.indent(e.isShiftDown());
        else if (c == KeyCode.BACK_SPACE && !ctrl && !alt && typing.deletePair()) { /* erledigt */ }
        else {
            if (c == KeyCode.BACK_SPACE) intelligence.erased();
            return;
        }
        e.consume();
    }

    private void onKeyTyped(KeyEvent e) {
        String ch = e.getCharacter();
        if (!area.isEditable() || ch.length() != 1 || ch.charAt(0) < ' ') return;
        boolean altGr = e.isControlDown() && e.isAltDown();
        if ((e.isControlDown() || e.isAltDown()) && !altGr) return;
        if (typing.typePair(ch.charAt(0))) {
            e.consume();
        }
        intelligence.typed(ch.charAt(0));
    }

    private void showFind(boolean replace) {
        if (!top.getChildren().contains(findBar)) top.getChildren().add(findBar);
        findBar.open(area.getSelectedText(), replace);
    }

    private void hideFind() {
        top.getChildren().remove(findBar);
        area.requestFocus();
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
        intelligence.connect(); // vielleicht wurde inzwischen ein Sprachserver installiert
        area.requestFocus();
    }

    @Override
    public void onHidden() {
        intelligence.hidePopups();
    }

    @Override
    public void dispose() {
        unsubscribe.run();
        intelligence.dispose();
        area.dispose();
    }
}
