package dev.nox.editor;

import dev.nox.core.Texts;
import dev.nox.ext.AppContext;
import dev.nox.terminal.RunResult;
import dev.nox.ui.Ui;
import javafx.collections.MapChangeListener;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.DiagnosticSeverity;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Unten im Fenster: Probleme, die die Sprachserver melden, und die Fehlerstellen des letzten Laufs. */
public final class ProblemsPanel extends BorderPane {
    private static final int MAX_ROWS = 2000;

    /** @param error false = Warnung */
    private record Row(Path file, int line, String message, boolean error) {}

    private final AppContext app;
    private final ListView<Row> problems = list("Keine Probleme gefunden.");
    private final ListView<Row> run = list("Noch nichts ausgeführt. F5 startet die offene Datei.");
    private final ToggleButton problemsTab = new ToggleButton();
    private final ToggleButton runTab = new ToggleButton();
    private final Label runInfo = Ui.label("", "muted");

    public ProblemsPanel(AppContext app, Runnable onClose) {
        this.app = app;
        getStyleClass().add("problems-panel");
        ToggleGroup group = new ToggleGroup();
        problemsTab.setToggleGroup(group);
        runTab.setToggleGroup(group);
        group.selectedToggleProperty().addListener((o, before, now) -> {
            if (now == null) before.setSelected(true);
            else {
                setCenter(now == runTab ? run : problems);
                runInfo.setVisible(now == runTab);
            }
        });
        runInfo.setMinWidth(0);
        HBox head = new HBox(4, problemsTab, runTab, runInfo, Ui.spacer(), Ui.iconButton("fth-x", "Schließen", onClose));
        head.setAlignment(Pos.CENTER_LEFT);
        head.getStyleClass().add("problems-head");
        setTop(head);

        app.lsp.diagnostics().addListener((MapChangeListener<Path, List<Diagnostic>>) c -> updateProblems());
        app.lastRun.addListener((o, a, r) -> updateRun(r));
        updateProblems();
        runTab.setText("Letzter Lauf");
        problemsTab.setSelected(true);
    }

    public void showLastRun() {
        runTab.setSelected(true);
    }

    private ListView<Row> list(String empty) {
        ListView<Row> list = new ListView<>();
        list.setFixedCellSize(25);
        list.setPlaceholder(Ui.label(empty, "muted"));
        list.setCellFactory(l -> new Cell());
        list.setOnMouseClicked(e -> open(list));
        list.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) open(list);
        });
        return list;
    }

    private void open(ListView<Row> list) {
        Row r = list.getSelectionModel().getSelectedItem();
        if (r != null) app.workspace().openFile(r.file, r.line);
    }

    private void updateProblems() {
        List<Row> all = new ArrayList<>();
        app.lsp.diagnostics().forEach((file, diagnostics) -> {
            for (Diagnostic d : diagnostics) {
                DiagnosticSeverity s = EditorIntelligence.severity(d);
                if (s.getValue() > DiagnosticSeverity.Warning.getValue()) continue;
                all.add(new Row(file, d.getRange().getStart().getLine() + 1, EditorIntelligence.message(d), s == DiagnosticSeverity.Error));
            }
        });
        all.sort(Comparator.comparing((Row r) -> !r.error).thenComparing(r -> r.file.toString()).thenComparing(Row::line));
        problemsTab.setText(all.isEmpty() ? "Probleme" : "Probleme (" + all.size() + ")");
        problems.getItems().setAll(all.subList(0, Math.min(MAX_ROWS, all.size())));
    }

    private void updateRun(RunResult r) {
        boolean ok = r.exitCode() == 0 && r.locations().isEmpty();
        run.getItems().setAll(r.locations().stream().map(l -> new Row(l.file(), l.line(), l.message(), true)).toList());
        run.setPlaceholder(Ui.label(ok ? "Ohne Fehler beendet." : "Keine Stelle in deinen Dateien gefunden. Die ganze Ausgabe steht im Terminal.", "muted"));
        runTab.setText(r.locations().isEmpty() ? "Letzter Lauf" : "Letzter Lauf (" + r.locations().size() + ")");
        runInfo.setText(r.command() + (r.exitCode() == 0 ? "" : "   Code " + r.exitCode()) + "   " + Math.max(1, r.duration().toSeconds()) + " s");
    }

    private static final class Cell extends ListCell<Row> {
        private final Label mark = Ui.label("●");
        private final Label text = new Label();
        private final Label place = Ui.label("", "muted");
        private final HBox box = new HBox(10, mark, text, place);

        Cell() {
            box.setAlignment(Pos.CENTER_LEFT);
            box.setPrefWidth(0);
            mark.setMinWidth(USE_PREF_SIZE);
            place.setMinWidth(USE_PREF_SIZE);
        }

        @Override
        protected void updateItem(Row r, boolean empty) {
            super.updateItem(r, empty);
            if (empty || r == null) {
                setGraphic(null);
                return;
            }
            mark.getStyleClass().setAll("label", r.error ? "mark-error" : "mark-warning");
            text.setText(r.message.replace('\n', ' '));
            place.setText(Texts.name(r.file) + ":" + r.line);
            setGraphic(box);
        }
    }
}
