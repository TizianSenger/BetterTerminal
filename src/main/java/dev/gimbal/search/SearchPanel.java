package dev.gimbal.search;

import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.files.FileTypes;
import dev.gimbal.search.ProjectSearch.FileHits;
import dev.gimbal.search.ProjectSearch.Hit;
import dev.gimbal.search.ProjectSearch.Query;
import dev.gimbal.ui.Ui;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.util.Duration;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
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
    private List<FileHits> found = List.of();
    private Path root;

    /** Eine Zeile mit allen ihren Treffern; hit ist der erste, dorthin springt ein Klick. */
    record Row(Path file, Hit hit, List<Hit> all) {}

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
        HBox title = new HBox(6, rootLabel, Ui.spacer(),
                Ui.iconButton("fth-refresh-cw", "Search again", this::searchNow),
                Ui.iconButton("fth-minus-square", "Collapse all", this::collapseAll));
        title.setAlignment(Pos.CENTER_LEFT);
        rootLabel.setMinWidth(0);
        VBox header = new VBox(6, title, queryRow, include, exclude, status);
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
            f.textProperty().addListener((o, a, b) -> delay.playFromStart());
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

    /** Fokus ins Suchfeld; ein mitgegebener Text (z. B. die Auswahl im Editor) ersetzt die Suche. */
    public void focus(String text) {
        if (text != null && !text.isBlank() && !text.contains("\n")) query.setText(text);
        query.requestFocus();
        query.selectAll();
        if (!query.getText().isBlank() && !java.util.Objects.equals(rootSource.get(), root)) searchNow();
    }

    public void searchNow() {
        delay.stop();
        long run = generation.incrementAndGet();
        root = rootSource.get();
        rootLabel.setText(root == null ? "" : "in " + root);
        String text = query.getText();
        if (root == null || text.isEmpty()) {
            show(List.of());
            status.setText("");
            return;
        }
        Query q = new Query(text, caseSensitive.isSelected(), wholeWord.isSelected(), regex.isSelected(),
                include.getText(), exclude.getText());
        try {
            ProjectSearch.compile(q);
        } catch (PatternSyntaxException e) {
            show(List.of());
            status.setText(ProjectSearch.explain(e));
            return;
        }
        status.setText("Searching …");
        app.work.tell(l -> l.searching(true));
        searchOver.playFromStart();
        Path base = root;
        Async.run(() -> ProjectSearch.run(base, q, () -> generation.get() != run), r -> {
            if (generation.get() != run) return;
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
        TextFlow flow = new TextFlow();
        int pos = 0;
        for (int[] r : ranges) {
            int from = Math.max(pos, Math.min(r[0], text.length()));
            int to = Math.min(text.length(), from + r[1]);
            if (to <= from) continue;
            flow.getChildren().add(piece(text.substring(pos, from), false, pos == 0));
            flow.getChildren().add(piece(text.substring(from, to), true, false));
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
                        : ProjectSearch.relative(root, f.file().getParent());
                Label name = Ui.label(Texts.name(f.file()));
                Label dir = Ui.label(folder, "muted", "small");
                dir.setMinWidth(0);
                Label count = Ui.label(String.valueOf(f.hits().size()), "search-count");
                count.setMinWidth(USE_PREF_SIZE);
                HBox box = new HBox(6, Ui.icon(collapsed.contains(f.file()) ? "fth-chevron-right" : "fth-chevron-down"),
                        Ui.icon(FileTypes.icon(f.file())), name, dir, Ui.spacer(), count);
                box.setAlignment(Pos.CENTER_LEFT);
                setGraphic(box);
            } else if (item instanceof Row r) {
                getStyleClass().add("search-hit");
                Hit h = r.hit();
                TextFlow flow = highlighted(h.text(), r.all().stream()
                        .map(x -> new int[]{x.column() - h.column() + h.textOffset(), x.length()}).toList());
                flow.setMaxHeight(18);
                flow.setMinWidth(0);
                Label line = Ui.label(String.valueOf(h.line()), "muted", "small", "search-line");
                line.setMinWidth(USE_PREF_SIZE);
                HBox box = new HBox(8, line, flow);
                box.setAlignment(Pos.CENTER_LEFT);
                setGraphic(box);
            }
        }
    }
}
