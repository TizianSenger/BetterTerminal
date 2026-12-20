package dev.gimbal.search;

import dev.gimbal.core.Async;
import dev.gimbal.core.TextChange;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.files.FileTypes;
import dev.gimbal.search.ProjectReplace.Replacement;
import dev.gimbal.search.ProjectReplace.Written;
import dev.gimbal.search.ProjectSearch.FileHits;
import dev.gimbal.search.ProjectSearch.Hit;
import dev.gimbal.search.ProjectSearch.Query;
import dev.gimbal.ui.FileTab;
import dev.gimbal.ui.GimbalTab;
import dev.gimbal.ui.Ui;
import javafx.animation.PauseTransition;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Suche im ganzen Projekt. Sucht beim Tippen, ein Klick auf einen Treffer oeffnet die Datei an der Stelle. */
public final class SearchPanel extends BorderPane {
    private final AppContext app;
    private final Supplier<Path> rootSource;
    private final TextField query = new TextField();
    private final TextField include = new TextField();
    private final TextField exclude = new TextField();
    private final ToggleButton caseSensitive = option("Aa", "Match case");
    private final ToggleButton wholeWord = option("ab", "Whole word");
    private final ToggleButton regex = option(".*", "Regular expression");
    private final Label status = Ui.label("", "muted", "small", "wrap");
    private final Label rootLabel = Ui.label("", "muted", "small");
    private final ListView<Object> results = new ListView<>();
    private final PauseTransition delay = new PauseTransition(Duration.millis(250));
    private final PauseTransition searchOver = new PauseTransition(Duration.seconds(4));
    private final AtomicLong generation = new AtomicLong();
    private final Set<Path> collapsed = new HashSet<>();
    private final TextField replacement = new TextField();
    private final ToggleButton replaceToggle = option("", "Replace");
    private final Button replaceAll = Ui.button("Replace all", null, this::replaceAll);
    private final HBox replaceRow = new HBox(6, replacement, replaceAll);
    private final Label outcome = Ui.label("", "small", "wrap");
    private final HBox outcomeRow = new HBox(8, outcome, Ui.button("Undo", "fth-rotate-ccw", this::undo));
    private final SimpleBooleanProperty busy = new SimpleBooleanProperty();
    private List<FileHits> found = List.of();
    /** Passt die Liste noch zu den Feldern darueber? Nur dann darf ersetzt werden. */
    private final SimpleBooleanProperty current = new SimpleBooleanProperty();
    private Pattern pattern;
    private boolean patternIsRegex;
    private boolean truncated;
    private Undo undo;
    private Path root;

    /** Eine Zeile mit allen ihren Treffern; hit ist der erste, dorthin springt ein Klick. */
    record Row(Path file, Hit hit, List<Hit> all) {}

    /** @param before und after: Text im Editor */
    private record Edited(Path file, String before, String after) {}

    private record Undo(List<Written> written, List<Edited> edited) {}

    /** @param rootSource liefert den Projektordner zum Zeitpunkt der Suche */
    public SearchPanel(AppContext app, Supplier<Path> rootSource) {
        this.app = app;
        this.rootSource = rootSource;
        getStyleClass().addAll("side-panel", "explorer", "search-panel");

        query.setPromptText("Search in project");
        query.getStyleClass().add("search-query");
        include.setPromptText("Files to include, e.g. *.java, src/");
        exclude.setPromptText("Files to exclude");
        HBox options = new HBox(2, caseSensitive, wholeWord, regex);
        options.setAlignment(Pos.CENTER_RIGHT);
        HBox queryRow = new HBox(4, query, options);
        queryRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(query, Priority.ALWAYS);
        replaceToggle.setGraphic(Ui.icon("fth-repeat"));
        replaceToggle.selectedProperty().addListener((o, a, on) -> {
            show(replaceRow, on);
            results.refresh();
        });
        replacement.setPromptText("Replace with");
        replacement.getStyleClass().add("search-replacement");
        replacement.textProperty().addListener((o, a, b) -> results.refresh());
        replacement.setOnAction(e -> replaceAll());
        replaceAll.setMinWidth(USE_PREF_SIZE);
        replaceAll.disableProperty().bind(current.not().or(busy).or(Bindings.isEmpty(results.getItems())));
        HBox.setHgrow(replacement, Priority.ALWAYS);
        outcomeRow.setAlignment(Pos.CENTER_LEFT);
        outcomeRow.getChildren().get(1).getStyleClass().add("search-undo");
        HBox.setHgrow(outcome, Priority.ALWAYS);
        show(replaceRow, false);
        show(outcomeRow, false);
        HBox title = new HBox(6, rootLabel, Ui.spacer(), replaceToggle,
                Ui.iconButton("fth-refresh-cw", "Search again", this::searchNow),
                Ui.iconButton("fth-minus-square", "Collapse all", this::collapseAll));
        title.setAlignment(Pos.CENTER_LEFT);
        rootLabel.setMinWidth(0);
        VBox header = new VBox(6, title, queryRow, replaceRow, include, exclude, status, outcomeRow);
        header.getStyleClass().add("panel-header");
        setTop(header);

        results.setCellFactory(l -> new ResultCell());
        results.getStyleClass().add("search-results");
        results.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY) activate(results.getSelectionModel().getSelectedItem());
        });
        results.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) activate(results.getSelectionModel().getSelectedItem());
        });
        setCenter(results);

        delay.setOnFinished(e -> searchNow());
        searchOver.setOnFinished(e -> app.work.tell(l -> l.searching(false)));
        for (TextField f : new TextField[]{query, include, exclude}) {
            f.textProperty().addListener((o, a, b) -> {
                current.set(false);
                delay.playFromStart();
            });
            f.setOnKeyPressed(e -> {
                if (e.getCode() == KeyCode.ENTER) searchNow();
                else if (e.getCode() == KeyCode.DOWN && !results.getItems().isEmpty()) {
                    results.requestFocus();
                    results.getSelectionModel().select(0);
                } else if (e.getCode() == KeyCode.ESCAPE) query.clear();
            });
        }
        for (ToggleButton t : new ToggleButton[]{caseSensitive, wholeWord, regex}) {
            t.selectedProperty().addListener((o, a, b) -> searchNow());
        }
    }

    private static ToggleButton option(String text, String tip) {
        ToggleButton b = new ToggleButton(text);
        b.setTooltip(Ui.tooltip(tip));
        b.getStyleClass().add("search-option");
        b.setFocusTraversable(false);
        return b;
    }

    private static void show(Node n, boolean on) {
        n.setVisible(on);
        n.setManaged(on);
    }

    public void showReplace(boolean on) {
        replaceToggle.setSelected(on);
    }

    /** Fokus ins Suchfeld; ein mitgegebener Text (z. B. die Auswahl im Editor) ersetzt die Suche. */
    public void focus(String text) {
        if (text != null && !text.isBlank() && !text.contains("\n")) query.setText(text);
        query.requestFocus();
        query.selectAll();
        if (!query.getText().isBlank() && !java.util.Objects.equals(rootSource.get(), root)) searchNow();
    }

    public void searchNow() {
        delay.stop();
        current.set(false);
        long run = generation.incrementAndGet();
        root = rootSource.get();
        rootLabel.setText(root == null ? "" : "in " + ProjectSearch.describeRoot(root));
        String text = query.getText();
        if (root == null || text.isEmpty()) {
            show(List.of());
            status.setText("");
            return;
        }
        Query q = new Query(text, caseSensitive.isSelected(), wholeWord.isSelected(), regex.isSelected(),
                include.getText(), exclude.getText());
        Pattern compiled;
        try {
            compiled = ProjectSearch.compile(q);
        } catch (PatternSyntaxException e) {
            show(List.of());
            status.setText(ProjectSearch.explain(e));
            return;
        }
        status.setText("Searching …");
        app.work.tell(l -> l.searching(true));
        searchOver.playFromStart();
        Path base = root;
        Map<String, String> unsaved = new HashMap<>();
        for (GimbalTab t : app.workspace().tabs()) {
            if (t instanceof FileTab f && t.modifiedProperty().get()) {
                app.workspace().editorText(f.file()).ifPresent(typed -> unsaved.put(FileTab.keyOf(f.file()), typed));
            }
        }
        Async.run(() -> ProjectSearch.run(base, q, unsaved, () -> generation.get() != run), r -> {
            if (generation.get() != run) return;
            pattern = compiled;
            patternIsRegex = q.regex();
            truncated = r.truncated();
            current.set(true);
            collapsed.clear();
            show(r.files());
            status.setText(ProjectSearch.describe(r));
        }, t -> {
            if (generation.get() == run) status.setText("Search failed: " + Texts.message(t));
        });
    }

    private void show(List<FileHits> files) {
        found = files;
        List<Object> rows = new ArrayList<>();
        for (FileHits f : files) {
            rows.add(f);
            if (collapsed.contains(f.file())) continue;
            List<Hit> line = new ArrayList<>();
            for (Hit h : f.hits()) {
                if (!line.isEmpty() && line.get(0).line() != h.line()) {
                    rows.add(new Row(f.file(), line.get(0), List.copyOf(line)));
                    line.clear();
                }
                line.add(h);
            }
            if (!line.isEmpty()) rows.add(new Row(f.file(), line.get(0), List.copyOf(line)));
        }
        results.getItems().setAll(rows);
    }

    // ---------------------------------------------------------------- Ersetzen

    private Replacement replacement() {
        return new Replacement(replacement.getText(), patternIsRegex ? pattern.namedGroups() : null);
    }

    private void replaceAll() {
        if (!current.get() || found.isEmpty()) return;
        int count = found.stream().mapToInt(f -> f.hits().size()).sum();
        String by = replacement.getText().isEmpty() ? "Delete " : "Replace ";
        String message = by + Texts.count(count, "result", "results") + " in " + Texts.count(found.size(), "file", "files")
                + (replacement.getText().isEmpty() ? "?" : " with “" + Texts.shorten(replacement.getText(), 60) + "”?")
                + (truncated ? " The search stopped early, so run it again afterwards for the rest." : "");
        if (app.workspace().confirm("Replace in project", message, "Replace all")) replace(found);
    }

    /** Offene Dateien aendern sich im Editor und bleiben dort ungespeichert, alle anderen direkt auf der Platte. */
    private void replace(List<FileHits> chosen) {
        if (!current.get() || busy.get()) return;
        Replacement by = replacement();
        List<FileHits> onDisk = new ArrayList<>();
        List<Edited> edited = new ArrayList<>();
        int[] places = {0};
        int[] changed = {0};
        for (FileHits f : chosen) {
            String before = app.workspace().editorText(f.file()).orElse(null);
            if (before == null) {
                onDisk.add(f);
            } else if (before.hashCode() == f.textHash()) {
                app.workspace().editInEditor(f.file(), by.changes(f.hits()));
                edited.add(new Edited(f.file(), before, app.workspace().editorText(f.file()).orElse(before)));
                places[0] += f.hits().size();
            } else {
                changed[0]++;
            }
        }
        busy.set(true);
        List<Written> written = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        Async.run(() -> {
            for (FileHits f : onDisk) {
                try {
                    Written w = ProjectReplace.write(f, by);
                    if (w == null) {
                        changed[0]++;
                    } else {
                        written.add(w);
                        places[0] += f.hits().size();
                    }
                } catch (IOException e) {
                    failed.add(Texts.name(f.file()) + ": " + Texts.message(e));
                }
            }
            return null;
        }, x -> {
            undo = new Undo(written, edited);
            String text = "Replaced " + places[0] + " in " + Texts.count(written.size() + edited.size(), "file", "files") + "."
                    + (edited.isEmpty() ? "" : " Files open in the editor are not saved yet.");
            finish(text, changed[0], failed, !written.isEmpty() || !edited.isEmpty());
        });
    }

    private void undo() {
        if (undo == null || busy.get()) return;
        Undo last = undo;
        undo = null;
        int[] left = {0};
        for (Edited e : last.edited) {
            String now = app.workspace().editorText(e.file).orElse(null);
            if (e.after.equals(now)) app.workspace().editInEditor(e.file, List.of(new TextChange(0, now.length(), e.before)));
            else left[0]++;
        }
        busy.set(true);
        List<String> failed = new ArrayList<>();
        Async.run(() -> {
            for (Written w : last.written) {
                try {
                    if (!w.undo()) left[0]++;
                } catch (IOException e) {
                    failed.add(Texts.name(w.file()) + ": " + Texts.message(e));
                }
            }
            return null;
        }, x -> finish("Undone.", left[0], failed, false));
    }

    private void finish(String text, int changed, List<String> failed, boolean canUndo) {
        busy.set(false);
        outcome.setText(text
                + (changed == 0 ? "" : " Left alone because they changed in the meantime: " + Texts.count(changed, "file", "files") + ".")
                + (failed.isEmpty() ? "" : " Failed: " + String.join(", ", failed.subList(0, Math.min(3, failed.size())))
                        + (failed.size() > 3 ? " and " + (failed.size() - 3) + " more" : "") + "."));
        show(outcomeRow, true);
        show(outcomeRow.getChildren().get(1), canUndo);
        app.git.refresh();
        searchNow();
    }

    private Button replaceButton(String tip, Supplier<FileHits> hits) {
        Button b = Ui.iconButton("fth-repeat", tip, () -> replace(List.of(hits.get())));
        b.getStyleClass().add("row-action");
        b.setOnMouseClicked(MouseEvent::consume); // sonst oeffnet der Klick auch den Treffer
        return b;
    }

    private void collapseAll() {
        found.forEach(f -> collapsed.add(f.file()));
        show(found);
    }

    private void activate(Object item) {
        if (item instanceof FileHits f) {
            if (!collapsed.remove(f.file())) collapsed.add(f.file());
            int index = results.getSelectionModel().getSelectedIndex();
            show(found);
            results.getSelectionModel().select(index);
        } else if (item instanceof Row r) {
            app.workspace().openFile(r.file(), r.hit().line(), r.hit().column(), r.hit().length());
        }
    }

    /** Fuer Tests und die Statuszeile. */
    public String status() {
        return status.getText();
    }

    public List<FileHits> results() {
        return found;
    }

    /** Zeile mit hervorgehobenen Stellen; ranges sind Paare aus Anfang und Laenge im Text. */
    static TextFlow highlighted(String text, List<int[]> ranges) {
        return highlighted(text, ranges, null);
    }

    /** @param replaced je Stelle der neue Text dahinter, null = nur suchen */
    private static TextFlow highlighted(String text, List<int[]> ranges, List<String> replaced) {
        TextFlow flow = new TextFlow();
        int pos = 0;
        for (int i = 0; i < ranges.size(); i++) {
            int[] r = ranges.get(i);
            int from = Math.max(pos, Math.min(r[0], text.length()));
            int to = Math.min(text.length(), from + r[1]);
            if (to <= from) continue;
            flow.getChildren().add(piece(text.substring(pos, from), false, pos == 0));
            Text match = piece(text.substring(from, to), true, false);
            flow.getChildren().add(match);
            if (replaced != null) {
                match.getStyleClass().add("search-removed");
                Text added = piece(replaced.get(i).replace('\n', '⏎'), false, false);
                added.getStyleClass().add("search-added");
                flow.getChildren().add(added);
            }
            pos = to;
        }
        flow.getChildren().add(piece(text.substring(pos), false, pos == 0));
        return flow;
    }

    private static Text piece(String s, boolean match, boolean lineStart) {
        Text t = new Text(lineStart ? s.stripLeading() : s);
        t.getStyleClass().add("search-text");
        if (match) t.getStyleClass().add("search-match");
        return t;
    }

    private final class ResultCell extends ListCell<Object> {
        ResultCell() {
            setPrefWidth(0); // sonst bestimmt die laengste Zeile die Breite, und es gibt einen Scrollbalken
        }

        @Override
        protected void updateItem(Object item, boolean empty) {
            super.updateItem(item, empty);
            setText(null);
            getStyleClass().removeAll("search-file", "search-hit");
            if (empty || item == null) {
                setGraphic(null);
                return;
            }
            if (item instanceof FileHits f) {
                getStyleClass().add("search-file");
                String folder = root == null || f.file().getParent() == null ? ""
                        : ProjectSearch.relative(ProjectSearch.base(root), f.file().getParent());
                Label name = Ui.label(Texts.name(f.file()));
                Label dir = Ui.label(folder, "muted", "small");
                dir.setMinWidth(0);
                Label count = Ui.label(String.valueOf(f.hits().size()), "search-count");
                count.setMinWidth(USE_PREF_SIZE);
                HBox box = new HBox(6, Ui.icon(collapsed.contains(f.file()) ? "fth-chevron-right" : "fth-chevron-down"),
                        Ui.icon(FileTypes.icon(f.file())), name, dir, Ui.spacer());
                if (replaceToggle.isSelected()) box.getChildren().add(replaceButton("Replace in this file", () -> f));
                box.getChildren().add(count);
                box.setAlignment(Pos.CENTER_LEFT);
                setGraphic(box);
            } else if (item instanceof Row r) {
                getStyleClass().add("search-hit");
                Hit h = r.hit();
                TextFlow flow = highlighted(h.text(), r.all().stream()
                        .map(x -> new int[]{x.column() - h.column() + h.textOffset(), x.length()}).toList(), replaceToggle.isSelected() && pattern != null ? r.all().stream().map(replacement()::of).toList() : null);
                flow.setMaxHeight(18);
                flow.setMinWidth(0);
                Label line = Ui.label(String.valueOf(h.line()), "muted", "small", "search-line");
                line.setMinWidth(USE_PREF_SIZE);
                HBox box = new HBox(8, line, flow);
                if (replaceToggle.isSelected()) {
                    HBox.setHgrow(flow, Priority.ALWAYS);
                    box.getChildren().add(replaceButton("Replace in this line", () -> new FileHits(r.file(), r.all(),
                            found.stream().filter(f -> f.file().equals(r.file())).findFirst().map(FileHits::textHash).orElse(0))));
                }
                box.setAlignment(Pos.CENTER_LEFT);
                setGraphic(box);
            }
        }
    }
}
