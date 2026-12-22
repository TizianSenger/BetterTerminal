package dev.gimbal.editor;

import dev.gimbal.core.Async;
import dev.gimbal.core.Settings;
import dev.gimbal.core.Settings.MarkdownMode;
import dev.gimbal.core.TextChange;
import dev.gimbal.core.TextFile;
import dev.gimbal.core.Texts;
import dev.gimbal.debug.Debugger;
import dev.gimbal.run.TestFinder;
import dev.gimbal.editor.Drafts.Draft;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.git.Conflicts;
import dev.gimbal.lsp.TextEdits;
import dev.gimbal.terminal.Installed;
import dev.gimbal.ui.Dialogs;
import dev.gimbal.ui.FileTab;
import dev.gimbal.ui.Ui;
import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Tooltip;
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
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.eclipse.lsp4j.TextEdit;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.LineNumberFactory;
import org.fxmisc.richtext.MultiChangeBuilder;
import org.fxmisc.richtext.model.PlainTextChange;
import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.TwoDimensional.Bias;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntFunction;

/** Code-Editor fuer eine Datei. */
public final class EditorTab extends FileTab {
    /** Darueber wird nicht mehr gefaerbt, damit Tippen fluessig bleibt. */
    private static final int HIGHLIGHT_LIMIT = 1_500_000;
    private static final String EXECUTION = "execution-line";

    private final AppContext app;
    private final Language language;
    private final Highlighter highlighter;
    private final CodeArea area = new dev.gimbal.ui.PlainCodeArea();
    private final BorderPane root = new BorderPane();
    private final FindBar findBar;
    private final EditorIntelligence intelligence;
    private final VBox top = new VBox();
    private final LanguageSupportView support;
    private final ConflictBar conflicts;
    private final TypingAssist typing;
    private final VimKeys vim;
    private final Folding folding;
    /** ":q!": ohne Rueckfrage schliessen. */
    private boolean discard;
    private final Label position = Ui.label("", "muted", "small");
    private final Label encoding = Ui.label("", "muted", "small");
    /** Steht nicht im Editor, sondern in der Horizon-Leiste des Fensters. */
    private final HBox status;
    private final PauseTransition highlightDelay = new PauseTransition(Duration.millis(90));
    private final PauseTransition draftDelay = new PauseTransition(Duration.seconds(1));
    private final Runnable unsubscribe;

    private TextFile source;
    private boolean seen;
    private boolean disposed;
    /** Eine Pruefung auf der Platte laeuft schon. */
    private boolean checking;
    /** Im Profil liegt ein Entwurf dieser Datei. */
    private boolean drafted;
    private int pendingLine;
    private int pendingColumn;
    private int pendingLength;
    private long highlightRun;
    private Set<Integer> shownBreakpoints = Set.of();
    private int executionLine = -1;
    private final List<Runnable> cleanup = new ArrayList<>();
    private Map<Integer, String> gutterMarks = Map.of();
    /** Tests in dieser Datei nach Zeile (ab 0), mit Knopf im Rand. */
    private Map<Integer, TestFinder.TestCase> tests = Map.of();
    private boolean shownWithoutTests = true;
    // Das eigene Pluszeichen der Bibliothek fuer Eingeklapptes entfaellt, dafuer steht der Pfeil
    private final IntFunction<Node> lineNumbers = LineNumberFactory.get(area, digits -> "%1$" + digits + "s", folded -> false, style -> style);

    public EditorTab(AppContext app, Path file) {
        super(file, "fth-file-text");
        this.app = app;
        language = app.languages.of(file());
        highlighter = new Highlighter(language);

        area.getStyleClass().add("code-area");
        area.setEditable(false);
        VirtualizedScrollPane<CodeArea> scroll = new VirtualizedScrollPane<>(area);
        scroll.getStyleClass().add("editor-scroll");
        findBar = new FindBar(area, this::hideFind);
        intelligence = new EditorIntelligence(app, this, area, file(), language, this::highlight);
        folding = new Folding(area, language);
        area.setParagraphGraphicFactory(this::gutter);
        typing = new TypingAssist(area, language, () -> app.prefs().editor);
        vim = new VimKeys(app, this, area, typing);
        support = new LanguageSupportView(app, intelligence, top);
        conflicts = new ConflictBar(app, this, area, top);
        cleanup.add(conflicts::dispose);

        Label languageName = Ui.label(language.name(), "muted", "small");
        for (Label l : new Label[]{position, encoding, languageName}) l.setMinWidth(Label.USE_PREF_SIZE);
        status = new HBox(16, support.problems(), support.state(), position, encoding, languageName);
        encoding.managedProperty().bind(encoding.visibleProperty());
        status.setAlignment(Pos.CENTER_LEFT);
        status.getStyleClass().add("editor-status");
        root.setTop(top);
        root.setCenter("markdown".equals(language.id()) ? markdown(scroll) : scroll);
        root.setBottom(vim.line());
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
            // Nicht neu starten: Auch wer ohne Pause tippt, bekommt jede Sekunde eine Sicherung
            if (modifiedProperty().get() && draftDelay.getStatus() != Animation.Status.RUNNING) draftDelay.play();
        });
        area.plainTextChanges().subscribe(this::moveBreakpoints);
        cleanup.add(app.breakpoints.onChange(this::showBreakpoints));
        shownBreakpoints = app.breakpoints.of(file());
        ChangeListener<Debugger.Location> execution = (o, a, now) -> showExecution(now);
        app.debug.locationProperty().addListener(execution);
        cleanup.add(() -> app.debug.locationProperty().removeListener(execution));
        draftDelay.setOnFinished(e -> keepDraft());
        modifiedProperty().addListener((o, a, modified) -> {
            if (!modified) forgetDraft();
        });
        area.caretPositionProperty().addListener((o, a, b) -> {
            updatePosition();
            reveal(area.getCurrentParagraph());
        });
        highlightDelay.setOnFinished(e -> highlight());

        applySettings(null);
        unsubscribe = app.settings.onChange(this::applySettings);
        load();
    }

    /** Quelltext und Vorschau nebeneinander, mit Umschalter. */
    private Node markdown(Node source) {
        MarkdownView preview = new MarkdownView(app, file().getParent());
        PauseTransition delay = new PauseTransition(Duration.millis(200));
        delay.setOnFinished(e -> preview.show(area.getText()));
        area.plainTextChanges().subscribe(c -> delay.playFromStart());

        area.estimatedScrollYProperty().addListener((o, a, b) -> Platform.runLater(() -> follow(preview)));

        SplitPane split = new SplitPane();
        ToggleGroup group = new ToggleGroup();
        HBox modes = new HBox(2);
        modes.getStyleClass().add("mode-bar");
        modes.setAlignment(Pos.CENTER_RIGHT);
        for (MarkdownMode m : MarkdownMode.values()) {
            ToggleButton b = new ToggleButton(switch (m) {
                case SOURCE -> "Source";
                case SPLIT -> "Split";
                case PREVIEW -> "Preview";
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
        Ui.keepOneSelected(group);
        top.getChildren().add(modes);
        return split;
    }

    /** Die Vorschau zeigt dieselbe Stelle wie der Quelltext: oben angefangen, am Ende buendig unten. */
    private void follow(MarkdownView preview) {
        if (preview.getScene() == null || area.getScene() == null || area.getVisibleParagraphs().isEmpty()) return;
        int first = area.firstVisibleParToAllParIndex();
        int last = area.lastVisibleParToAllParIndex();
        int below = area.getParagraphs().size() - 1 - last;
        double share = first + below == 0 ? 0 : (double) first / (first + below);
        preview.follow(first + share * (last - first + 1), share);
    }

    private void applySettings(Settings ignored) {
        EditorStyle.apply(area, app.prefs());
        vim.setOn(app.prefs().editor.vim);
    }

    // ---------------------------------------------------------------- Laden und Speichern

    private record Loaded(TextFile file, Optional<Draft> draft) {}

    private Loaded read(boolean again) throws IOException, InterruptedException {
        if (again) return new Loaded(TextFile.load(file()), Optional.empty());
        Optional<Draft> draft = app.drafts.find(file());
        try {
            return new Loaded(TextFile.load(file()), draft);
        } catch (NoSuchFileException e) {
            if (draft.isEmpty()) throw e;
            return new Loaded(TextFile.missing(), draft); // Speichern legt sie neu an
        }
    }

    private void keepDraft() {
        if (disposed || !modifiedProperty().get() || area.getLength() > Drafts.MAX_CHARS) return;
        drafted = true;
        app.drafts.keep(file(), area.getText(), source.modified());
    }

    private void forgetDraft() {
        draftDelay.stop();
        if (drafted) app.drafts.forget(file());
        drafted = false;
    }

    private void load() {
        boolean again = source != null;
        Async.run(() -> read(again), loaded -> {
            TextFile t = loaded.file;
            // Geschlossen, oder waehrend des Nachladens getippt: Das Getippte zaehlt, beim Speichern kommt eine Rueckfrage
            if (disposed || again && modifiedProperty().get()) return;
            int caret = Math.min(area.getCaretPosition(), t.text().length());
            if (again) {
                // Nur die geaenderten Zeilen: Haltepunkte, Cursor und Ansicht bleiben, wo nichts passiert ist
                change(LineDiff.changes(area.getText(), t.text()));
                caret = area.getCaretPosition();
            } else {
                area.replaceText(t.text());
            }
            source = t;
            area.getUndoManager().forgetHistory();
            loaded.draft.ifPresent(this::restoreDraft); // rueckgaengig machen fuehrt zum Stand auf der Platte
            area.moveTo(Math.min(caret, area.getLength()));
            area.setEditable(true);
            encoding.setText(t.charset().displayName() + " · " + (t.crlf() ? "CRLF" : "LF"));
            updateModified();
            updatePosition();
            intelligence.loaded(seen);
            showExecution(app.debug.locationProperty().get());
            if (pendingLine > 0) select(pendingLine, pendingColumn, pendingLength);
            else if (caret == 0) area.showParagraphAtTop(0); // sonst bleibt die Ansicht am Textende stehen
        }, t -> {
            if (disposed) return;
            app.workspace().toast(file().getFileName() + ": " + Texts.message(t), Tone.ERROR);
            if (!again) app.workspace().closeTab(this); // sonst ist sie nur gerade gesperrt, der Text hier bleibt
        });
    }

    private void restoreDraft(Draft draft) {
        drafted = true;
        if (draft.text().equals(source.text())) {
            forgetDraft();
            return;
        }
        if (source.modified() != null) source = source.basedOn(draft.base());
        area.replaceText(draft.text());
    }

    private void updateModified() {
        modifiedProperty().set(source != null && area.getLength() != source.text().length()
                || source != null && !area.getText().equals(source.text()));
    }

    /** Liefert false, wenn nicht gespeichert wurde. */
    public boolean save() {
        if (source == null) return false;
        if (source.changedOnDisk(file()) && !app.workspace().confirm("File changed outside Gimbal",
                file().getFileName() + " has changed on disk since it was opened. Overwrite anyway?",
                "Overwrite")) {
            return false;
        }
        if (app.prefs().editor.trimTrailingWhitespace) trimTrailingWhitespace();
        try {
            source = source.save(file(), area.getText());
            encoding.setText(source.charset().displayName() + " · " + (source.crlf() ? "CRLF" : "LF"));
            updateModified();
            intelligence.saved();
            app.git.refresh();
            return true;
        } catch (IOException e) {
            app.workspace().toast("Saving failed: " + Texts.message(e), Tone.ERROR);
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

    /**
     * Aenderungen von aussen uebernehmen, aber nur, wenn hier nichts Ungespeichertes liegt. Nachgesehen wird im
     * Hintergrund: Ist ein Netzlaufwerk weg, haengt sonst das ganze Fenster.
     */
    @Override
    public void reloadIfChanged() {
        TextFile known = source;
        if (known == null || checking || modifiedProperty().get()) return;
        checking = true;
        Path f = file();
        Async.run(() -> Files.exists(f) && known.changedOnDisk(f), changed -> {
            checking = false;
            if (!changed || disposed || source != known || modifiedProperty().get()) return;
            app.activity.note("Reloaded " + Texts.name(f) + ", it changed on disk");
            load();
        }, t -> checking = false);
    }

    @Override
    public boolean confirmClose() {
        if (discard || !modifiedProperty().get()) return true;
        return switch (Dialogs.askSave(root.getScene(), Texts.name(file()))) {
            case SAVE -> save();
            case DISCARD -> true;
            case CANCEL -> false;
        };
    }

    /** Speichert und startet die Datei mit dem Befehl ihrer Sprache. */
    public void run() {
        if (language.run() == null) {
            app.workspace().toast("No run command is set up for " + language.name() + ".", Tone.INFO);
            return;
        }
        if (modifiedProperty().get() && !save()) return;
        Async.run(() -> Installed.problem(language.run()), problem -> {
            if (problem.isPresent()) {
                app.workspace().toast(problem.get(), Tone.WARNING);
                return;
            }
            app.workspace().runInTerminal(file().getParent(),
                    shell -> language.run().replace("{file}", shell.quote(file().toString())));
        });
    }

    /** Ob F5 fuer diese Sprache etwas starten kann. */
    public boolean canRun() {
        return language.run() != null;
    }

    // ---------------------------------------------------------------- Darstellung

    /** Was der Text hergibt, im Hintergrund ermittelt. */
    private record Look(StyleSpans<Collection<String>> colors, List<TestFinder.TestCase> tests, List<Conflicts.Place> conflicts) {}

    private void highlight() {
        String text = area.getText();
        if (text.isEmpty()) conflicts.update(List.of());
        if (text.length() > HIGHLIGHT_LIMIT || text.isEmpty()) return;
        long run = ++highlightRun;
        Path file = file();
        String id = language.id();
        Async.run(() -> new Look(highlighter.highlight(text), TestFinder.find(file, id, text), Conflicts.places(text)), done -> {
            // Wurde inzwischen weitergetippt, passt das Ergebnis nicht mehr zum Text.
            if (run != highlightRun || area.getLength() != text.length()) return;
            area.setStyleSpans(0, intelligence.decorate(done.colors()));
            Map<Integer, TestFinder.TestCase> found = new HashMap<>();
            for (TestFinder.TestCase t : done.tests()) found.put(t.line(), t);
            tests = found;
            conflicts.update(done.conflicts());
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
        HBox box = new HBox(mark, number, foldButton(line));
        if (!tests.isEmpty()) box.getChildren().add(1, testButton(line));
        if (debuggable()) box.getChildren().add(0, breakpointDot(line));
        // Die Bibliothek verbirgt nur den Text eingeklappter Zeilen, nicht ihre Nummer
        box.setVisible(line >= area.getParagraphs().size() || !area.isFolded(line));
        return box;
    }

    // ---------------------------------------------------------------- Tests

    /** Platz fuer den Knopf in jeder Zeile, damit die Nummern buendig bleiben; sichtbar nur neben einem Test. */
    private Node testButton(int line) {
        TestFinder.TestCase test = tests.get(line);
        Label play = new Label(test == null ? "" : test.group() ? "»" : "▶");
        play.getStyleClass().add("test-run");
        if (test == null) return play;
        play.setTooltip(Ui.tooltip(test.group() ? "Run all tests in " + test.name() : "Run test " + test.name()));
        play.setOnMousePressed(e -> {
            e.consume();
            if (e.getButton() == MouseButton.PRIMARY) runTest(test);
        });
        return play;
    }

    private void runTest(TestFinder.TestCase test) {
        if (modifiedProperty().get() && !save()) return;
        Async.run(test.command()::get, task -> app.workspace().runTask(task), t -> app.workspace().toast(Texts.message(t), Tone.WARNING));
    }

    /** Der Test, in dem der Cursor steht; sonst die Gruppe darueber, etwa die Testklasse. */
    public void runTestAtCursor() {
        int caret = area.getCurrentParagraph();
        TestFinder.TestCase best = null;
        for (TestFinder.TestCase t : tests.values()) {
            if (t.line() > caret) continue;
            if (best == null || !t.group() && (best.group() || t.line() > best.line()) || t.group() && best.group() && t.line() > best.line()) best = t;
        }
        if (best == null) {
            app.workspace().toast(tests.isEmpty() ? "Gimbal found no tests in this file." : "Put the cursor inside a test.", Tone.INFO);
            return;
        }
        runTest(best);
    }

    // ---------------------------------------------------------------- Debugger

    private boolean debuggable() {
        return Debugger.supports(language.id());
    }

    private Node breakpointDot(int line) {
        Region dot = new Region();
        dot.getStyleClass().add("breakpoint");
        String condition = app.breakpoints.condition(file(), line + 1);
        if (app.breakpoints.has(file(), line + 1)) dot.getStyleClass().add("set");
        StackPane hit = new StackPane(dot);
        if (!condition.isEmpty()) {
            dot.getStyleClass().add("conditional");
            Tooltip.install(hit, Ui.tooltip("Stops when " + condition));
        }
        hit.getStyleClass().add("breakpoint-area");
        hit.setOnMousePressed(e -> {
            e.consume();
            if (e.getButton() == MouseButton.PRIMARY) toggleBreakpoint(line);
            else if (e.getButton() == MouseButton.SECONDARY) breakpointMenu(line).show(hit, e.getScreenX(), e.getScreenY());
        });
        return hit;
    }

    private void toggleBreakpoint(int line) {
        if (debuggable()) app.breakpoints.toggle(file(), line + 1);
        else app.workspace().toast("Breakpoints work in Java, Python, JavaScript, TypeScript and Go files.", Tone.INFO);
    }

    private ContextMenu breakpointMenu(int line) {
        boolean set = app.breakpoints.has(file(), line + 1);
        ContextMenu menu = new ContextMenu(Ui.menuItem("Stop only if …", "fth-filter", () -> askCondition(line)));
        if (!app.breakpoints.condition(file(), line + 1).isEmpty()) {
            menu.getItems().add(Ui.menuItem("Always stop", "fth-circle", () -> app.breakpoints.setCondition(file(), line + 1, "")));
        }
        menu.getItems().add(Ui.menuItem(set ? "Remove breakpoint" : "Add breakpoint", set ? "fth-x" : "fth-plus", () -> toggleBreakpoint(line)));
        return menu;
    }

    private void askCondition(int line) {
        if (!debuggable()) {
            toggleBreakpoint(line); // sagt, wo Haltepunkte gehen
            return;
        }
        app.workspace().prompt("Stop only if …", "Condition, for example  i == 100", app.breakpoints.condition(file(), line + 1))
                .ifPresent(c -> app.breakpoints.setCondition(file(), line + 1, c));
    }

    private void showBreakpoints() {
        Set<Integer> now = app.breakpoints.of(file());
        now.forEach(n -> {
            // Eine andere Bedingung aendert nur, wie der Punkt aussieht
            if (shownBreakpoints.contains(n) && n <= area.getParagraphs().size()) area.recreateParagraphGraphic(n - 1);
        });
        Set<Integer> changed = new HashSet<>(now);
        changed.addAll(shownBreakpoints);
        changed.removeIf(n -> now.contains(n) && shownBreakpoints.contains(n) || n > area.getParagraphs().size());
        shownBreakpoints = now;
        changed.forEach(n -> area.recreateParagraphGraphic(n - 1));
    }

    private void moveBreakpoints(PlainTextChange c) {
        // Beim ersten Laden kommt der ganze Text auf einmal; die Haltepunkte gelten schon fuer ihn
        if (!debuggable() || !area.isEditable() || shownBreakpoints.isEmpty()) return;
        String removed = c.getRemoved();
        String inserted = c.getInserted();
        // Gleicher Anfang und gleiches Ende zaehlen nicht: Formatieren ersetzt oft den ganzen Text
        int head = 0;
        int max = Math.min(removed.length(), inserted.length());
        while (head < max && removed.charAt(head) == inserted.charAt(head)) head++;
        int tail = 0;
        while (tail < max - head && removed.charAt(removed.length() - 1 - tail) == inserted.charAt(inserted.length() - 1 - tail)) tail++;
        int gone = (int) removed.substring(head, removed.length() - tail).chars().filter(x -> x == '\n').count();
        int fresh = (int) inserted.substring(head, inserted.length() - tail).chars().filter(x -> x == '\n').count();
        if (gone == 0 && fresh == 0) return;
        var at = area.offsetToPosition(Math.min(c.getPosition() + head, area.getLength()), Bias.Forward);
        app.breakpoints.edited(file(), at.getMajor() + 1, at.getMinor() == 0, gone, fresh);
    }

    /** Hebt die Zeile hervor, an der das Programm steht. */
    private void showExecution(Debugger.Location now) {
        // Beim Tippen kann die markierte Zeile gewandert sein, deshalb alle ansehen
        for (int i = 0; executionLine >= 0 && i < area.getParagraphs().size(); i++) {
            if (area.getParagraph(i).getParagraphStyle().contains(EXECUTION)) paragraphStyle(i, false);
        }
        executionLine = now != null && now.file().equals(file()) ? now.line() - 1 : -1;
        if (executionLine >= 0 && executionLine < area.getParagraphs().size()) paragraphStyle(executionLine, true);
    }

    private void paragraphStyle(int line, boolean on) {
        List<String> styles = new ArrayList<>(area.getParagraph(line).getParagraphStyle());
        styles.remove(EXECUTION);
        if (on) styles.add(EXECUTION);
        area.setParagraphStyle(line, styles);
    }

    /** Klappt auf, was diese Zeile verbirgt, etwa vor einem Sprung zu einem Treffer. */
    void reveal(int line) {
        int opened = folding.reveal(line);
        if (opened >= 0) renumber();
    }

    private Node foldButton(int line) {
        boolean closed = line < area.getParagraphs().size() && folding.closed(line);
        Label arrow = new Label(closed ? "▸" : "▾");
        arrow.getStyleClass().addAll("fold-arrow", closed ? "closed" : "open");
        arrow.setVisible(closed || folding.starts(line));
        arrow.setOnMousePressed(e -> {
            e.consume();
            toggleFold(line);
        });
        return arrow;
    }

    private void toggleFold(int line) {
        int start = folding.toggle(line);
        if (start >= 0) renumber();
    }

    private void renumber() {
        for (int i = 0; i < area.getParagraphs().size(); i++) area.recreateParagraphGraphic(i);
    }

    private void foldAll(boolean close) {
        if (close) folding.closeAll();
        else folding.openAll();
        renumber();
    }

    /** Eine Zeile weiter, ueber einen eingeklappten Abschnitt hinweg. False, wenn dort nichts eingeklappt ist. */
    boolean stepOverFold(int by) {
        int line = folding.beyond(area.getCurrentParagraph(), by);
        if (line < 0) return false;
        area.moveTo(line, Math.min(area.getCaretColumn(), area.getParagraphLength(line)));
        area.requestFollowCaret();
        return true;
    }

    private void refreshGutter() {
        folding.update();
        Map<Integer, String> now = new HashMap<>();
        for (int i = 0; i < area.getParagraphs().size(); i++) {
            String s = intelligence.gutterStyle(i);
            boolean fold = folding.starts(i);
            TestFinder.TestCase test = tests.get(i);
            if (s != null || fold || test != null) now.put(i, s + fold + (test == null ? "" : test.name()));
        }
        // Erster oder letzter Test der Datei: Die Spalte fuer die Knoepfe kommt oder geht, also alle Zeilen neu
        if (tests.isEmpty() != shownWithoutTests) {
            shownWithoutTests = tests.isEmpty();
            gutterMarks = now;
            renumber();
            return;
        }
        Set<Integer> changed = new HashSet<>(now.keySet());
        changed.addAll(gutterMarks.keySet());
        changed.removeIf(i -> Objects.equals(now.get(i), gutterMarks.get(i)) || i >= area.getParagraphs().size());
        gutterMarks = now;
        changed.forEach(area::recreateParagraphGraphic);
    }

    // ---------------------------------------------------------------- Sprachserver

    /** Die Kuerzel lassen sich aendern, deshalb entsteht das Menue bei jedem Oeffnen neu. */
    private ContextMenu contextMenu() {
        ContextMenu m = new ContextMenu();
        m.setOnShowing(e -> m.getItems().setAll(
                item("Fixes and refactorings …", "code.actions", intelligence::actions),
                item("Rename …", "code.rename", intelligence::rename),
                item("Go to definition", "code.definition", () -> intelligence.definition(area.getCaretPosition())),
                item("Find usages", "code.references", intelligence::references),
                item("Format", "code.format", intelligence::format),
                item("Organize imports", "code.imports", intelligence::organizeImports),
                new SeparatorMenuItem(),
                item("Toggle comment", "editor.comment", typing::toggleComment),
                item("Search in project", "search.project", () -> app.commands.run("search.project")),
                new SeparatorMenuItem(),
                fixed("Cut", "Ctrl+X", area::cut),
                fixed("Copy", "Ctrl+C", area::copy),
                fixed("Paste", "Ctrl+V", area::paste)));
        m.getItems().add(new SeparatorMenuItem()); // ohne Eintrag oeffnet sich ein ContextMenu gar nicht
        return m;
    }

    private MenuItem item(String text, String command, Runnable action) {
        return fixed(text, app.commands.displayShortcut(command), action);
    }

    private static MenuItem fixed(String text, String keys, Runnable action) {
        Label l = new Label(text);
        l.setMinWidth(210);
        MenuItem i = new CustomMenuItem(new HBox(l, Ui.label(keys, "muted")), true);
        i.setOnAction(e -> action.run());
        return i;
    }

    /**
     * Fuer Tastenkuerzel, Befehlspalette und Erweiterungen: save, find, replace, line, complete, duplicate, comment, breakpoint, fold, foldAll, unfoldAll,
     * moveUp, moveDown, rename, actions, definition, references, format, imports, symbols, next, previous.
     */
    public void command(String name) {
        switch (name) {
            case "save" -> save();
            case "find" -> showFind(false);
            case "replace" -> showFind(true);
            case "line" -> askLine();
            case "complete" -> intelligence.completeNow();
            case "duplicate" -> typing.duplicateLine();
            case "comment" -> typing.toggleComment();
            case "breakpoint" -> toggleBreakpoint(area.getCurrentParagraph());
            case "condition" -> askCondition(area.getCurrentParagraph());
            case "fold" -> toggleFold(area.getCurrentParagraph());
            case "foldAll" -> foldAll(true);
            case "unfoldAll" -> foldAll(false);
            case "moveUp" -> typing.moveLines(-1);
            case "moveDown" -> typing.moveLines(1);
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
        change(TextEdits.replacements(area.getText(), edits));
    }

    /**
     * Aendert mehrere Stellen als einen Schritt, der sich zusammen rueckgaengig machen laesst.
     *
     * @param edits beliebig sortiert; mehrere an derselben Stelle aber rueckwaerts, wie {@link TextEdits#replacements}
     *              sie liefert, denn was zuletzt angewendet wird, landet davor
     */
    public void change(List<TextChange> edits) {
        if (edits.isEmpty() || !area.isEditable()) return;
        int caret = area.getCaretPosition();
        int shift = 0;
        MultiChangeBuilder<Collection<String>, String, Collection<String>> change = area.createMultiChange(edits.size());
        // Von hinten nach vorn, damit fruehere Positionen gueltig bleiben; gleiche Stellen behalten ihre Reihenfolge
        for (TextChange r : edits.stream().sorted(Comparator.comparingInt(TextChange::start).reversed()).toList()) {
            change.replaceTextAbsolutely(r.start(), r.end(), r.text());
            if (r.end() <= caret) shift += r.text().length() - (r.end() - r.start());
        }
        change.commit();
        area.moveTo(Math.max(0, Math.min(area.getLength(), caret + shift)));
    }

    /** False, solange der Inhalt noch geladen wird; bis dahin gehen Aenderungen hier verloren. */
    boolean loaded() {
        return source != null;
    }

    /** Text samt Ungespeichertem; leer, solange geladen wird. */
    public Optional<String> text() {
        return source == null ? Optional.empty() : Optional.of(area.getText());
    }

    /** Vor dem Umbenennen der Datei: alles auf die Platte, ohne Rueckfragen. */
    boolean saveForMove() {
        return !modifiedProperty().get() || save();
    }

    private void updatePosition() {
        position.setText("Line " + (area.getCurrentParagraph() + 1) + ", column " + (area.getCaretColumn() + 1));
    }

    public void goToLine(int line) {
        select(line, 0, 0);
    }

    /** Springt an eine Stelle und markiert sie, z. B. einen Treffer der Projektsuche. @param line ab 1, column ab 0 */
    public void select(int line, int column, int length) {
        if (source == null) {
            pendingLine = line;
            pendingColumn = column;
            pendingLength = length;
            return;
        }
        pendingLine = 0;
        int p = Math.max(0, Math.min(line - 1, area.getParagraphs().size() - 1));
        int lineLength = area.getParagraph(p).length();
        int from = Math.min(Math.max(0, column), lineLength);
        int to = Math.min(lineLength, from + Math.max(0, length));
        reveal(p);
        area.moveTo(p, from);
        if (to > from) area.selectRange(p, from, p, to);
        area.showParagraphAtCenter(p);
        area.requestFocus();
    }

    /** Markierter Text, z. B. als Vorschlag fuer die Projektsuche. */
    public String selectedText() {
        return area.getSelectedText();
    }

    // ---------------------------------------------------------------- Tastatur

    private void onKeyPressed(KeyEvent e) {
        boolean escape = e.getCode() == KeyCode.ESCAPE;
        // Im Vim-Modus beendet ein Esc beides: Vorschlagsliste und Einfuegen
        boolean popup = intelligence.handleKey(e);
        if (popup && !(escape && app.prefs().editor.vim)) {
            e.consume();
            return;
        }
        boolean closeFind = escape && vim.idle() && top.getChildren().contains(findBar);
        if (!closeFind && vim.pressed(e)) {
            e.consume();
            return;
        }
        // Alles mit Kuerzel laeuft ueber die Befehle (Einstellungen > Shortcuts); hier bleibt nur das Tippen selbst.
        boolean plain = !e.isControlDown() && !e.isAltDown() && !e.isShiftDown();
        if (plain && (e.getCode() == KeyCode.DOWN && stepOverFold(1) || e.getCode() == KeyCode.UP && stepOverFold(-1))) {
            e.consume();
            return;
        }
        boolean ctrl = e.isControlDown() && !e.isAltDown();
        boolean alt = e.isAltDown() && !e.isControlDown();
        KeyCode c = e.getCode();
        if (c == KeyCode.ESCAPE && top.getChildren().contains(findBar)) hideFind();
        else if (c == KeyCode.ENTER && !ctrl && !alt) typing.newLine();
        else if (c == KeyCode.TAB && !ctrl && !alt) typing.indent(e.isShiftDown());
        else if (c == KeyCode.BACK_SPACE && !ctrl && !alt && typing.deletePair()) e.consume(); // Klammerpaar entfernt
        else {
            if (c == KeyCode.BACK_SPACE) intelligence.erased();
            return;
        }
        e.consume();
    }

    private void onKeyTyped(KeyEvent e) {
        String ch = e.getCharacter();
        if (area.isEditable() && vim.typed(e)) {
            e.consume();
            return;
        }
        if (!area.isEditable() || !TypingAssist.isText(e)) return;
        if (typing.typed(e)) e.consume();
        intelligence.typed(ch.charAt(0));
    }

    /** Ob der Vim-Modus diese Taste vor Gimbals Kuerzeln bekommt. */
    public boolean vimWants(KeyEvent e) {
        return vim.wants(e);
    }

    /** Vim-Modus zum Anzeigen, leer = aus. */
    public ReadOnlyStringProperty vimState() {
        return vim.state();
    }

    /** Benennt die Klasse um, samt Verweisen und Datei. False, wenn der Sprachserver das gerade nicht kann. */
    public boolean renameType(String old, String name, Runnable done) {
        return source != null && intelligence.renameType(old, name, done);
    }

    void close(boolean withoutSaving) {
        discard = withoutSaving;
        app.workspace().closeTab(this);
        discard = false;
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
        app.workspace().prompt("Go to line", "1 to " + area.getParagraphs().size(), "").ifPresent(s -> {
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
    public Node statusBar() { return status; }

    @Override
    public void onShown() {
        seen = true;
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
        disposed = true;
        draftDelay.stop();
        if (source != null) forgetDraft(); // gespeichert oder verworfen; liess sie sich nicht laden, bleibt der Entwurf
        unsubscribe.run();
        cleanup.forEach(Runnable::run);
        intelligence.dispose();
        area.dispose();
    }
}
