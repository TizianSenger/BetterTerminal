package dev.gimbal.debug;

import dev.gimbal.core.Texts;
import dev.gimbal.debug.DebugSession.Frame;
import dev.gimbal.debug.DebugSession.Stop;
import dev.gimbal.debug.Debugger.State;
import dev.gimbal.debug.Values.Variable;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ui.Ui;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Unten im Fenster: Knoepfe zum Steuern, Aufrufe und Variablen des angehaltenen Programms. */
public final class DebugPanel extends BorderPane {
    private final AppContext app;
    private final Debugger debugger;
    private final ListView<Frame> frames = new ListView<>();
    private final TreeView<Variable> variables = new TreeView<>(new TreeItem<>());
    private final Label status = Ui.label("", "muted");
    private final TextField expression = new TextField();
    private final Label result = Ui.label("", "debug-result");
    private final Button go;
    private final Button pause;
    private final List<Button> steps;
    private final Button end;
    /** Aufgeklappte Wege wie "this/gaeste", damit sie beim naechsten Schritt offen bleiben. */
    private final Set<String> opened = new HashSet<>();

    public DebugPanel(AppContext app) {
        this.app = app;
        debugger = app.debug;
        getStyleClass().add("debug-panel");
        go = button("fth-play", "Continue", "debug.continue", debugger::resume);
        pause = button("fth-pause", "Pause", "", debugger::pause);
        steps = List.of(button("fth-corner-up-right", "Step over", "debug.over", debugger::over),
                button("fth-corner-right-down", "Step into", "debug.into", debugger::into),
                button("fth-corner-left-up", "Step out", "debug.out", debugger::out));
        end = button("fth-square", "Stop", "debug.stop", debugger::stop);
        status.setMinWidth(0);
        expression.setPromptText("Value of, e.g. guest.name or list.size()");
        expression.setPrefColumnCount(26);
        expression.setOnAction(e -> evaluate());
        result.setMinWidth(0);
        HBox bar = new HBox(2, go, pause);
        bar.getChildren().addAll(steps);
        bar.getChildren().addAll(end, status, Ui.spacer(), result, expression);
        HBox.setMargin(status, new javafx.geometry.Insets(0, 0, 0, 10));
        HBox.setMargin(expression, new javafx.geometry.Insets(0, 8, 0, 10));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("debug-bar");
        setTop(bar);

        frames.setPlaceholder(Ui.label("The calls appear here when the program stops.", "muted"));
        frames.setCellFactory(l -> new FrameCell());
        frames.getSelectionModel().selectedItemProperty().addListener((o, a, f) -> {
            if (f == null || !debugger.paused()) return;
            if (f.index() != debugger.selected()) debugger.select(f);
            showVariables();
        });
        variables.setShowRoot(false);
        variables.setCellFactory(t -> new VariableCell());
        SplitPane split = new SplitPane(frames, variables);
        split.setDividerPositions(0.35);
        setCenter(split);

        debugger.stateProperty().addListener((o, a, s) -> update());
        debugger.stopProperty().addListener((o, a, s) -> show(s));
        debugger.locationProperty().addListener((o, a, l) -> syncSelection());
        update();
    }

    private Button button(String icon, String tip, String command, Runnable action) {
        String keys = command.isEmpty() ? "" : app.commands.displayShortcut(command);
        return Ui.iconButton(icon, keys.isEmpty() ? tip : tip + " (" + keys + ")", action);
    }

    private void update() {
        State s = debugger.stateProperty().get();
        boolean paused = s == State.PAUSED;
        go.setDisable(!paused);
        pause.setDisable(s != State.RUNNING);
        steps.forEach(b -> b.setDisable(!paused));
        end.setDisable(s == State.IDLE);
        expression.setDisable(!paused);
        if (!paused) result.setText("");
        status.setText(switch (s) {
            case IDLE -> "Not running";
            case STARTING -> "Starting …";
            case RUNNING -> "Running";
            case PAUSED -> status.getText();
        });
    }

    private void show(Stop stop) {
        if (stop == null) {
            frames.getItems().clear();
            variables.getRoot().getChildren().clear();
            return;
        }
        status.setText(stop.reason() + " · thread " + stop.thread());
        frames.getItems().setAll(stop.frames());
        syncSelection();
    }

    /** Der Debugger waehlt von selbst den ersten Aufruf mit eigener Quelle. */
    private void syncSelection() {
        int i = debugger.selected();
        if (i < frames.getItems().size() && frames.getSelectionModel().getSelectedIndex() != i) frames.getSelectionModel().select(i);
    }

    private void showVariables() {
        Frame shown = frames.getSelectionModel().getSelectedItem();
        debugger.variables().thenAccept(list -> Platform.runLater(() -> {
            if (frames.getSelectionModel().getSelectedItem() == shown) fill(variables.getRoot(), list, "");
        }));
    }

    private void fill(TreeItem<Variable> parent, List<Variable> list, String path) {
        parent.getChildren().setAll(list.stream().map(v -> item(v, path + "/" + v.name())).toList());
    }

    private TreeItem<Variable> item(Variable v, String path) {
        TreeItem<Variable> item = new TreeItem<>(v);
        if (v.object() == null) return item;
        item.getChildren().add(new TreeItem<>(new Variable("…", "", "", null))); // erst beim Aufklappen geholt
        item.expandedProperty().addListener((o, a, open) -> {
            if (!open) {
                opened.remove(path);
                return;
            }
            opened.add(path);
            debugger.children(v).thenAccept(list -> Platform.runLater(() -> fill(item, list, path)));
        });
        if (opened.contains(path)) item.setExpanded(true);
        return item;
    }

    private void evaluate() {
        String text = expression.getText().strip();
        if (text.isEmpty()) return;
        debugger.evaluate(text).thenAccept(v -> Platform.runLater(() -> result.setText(v.orElse("Unknown here: " + text))));
    }

    private static final class FrameCell extends ListCell<Frame> {
        @Override
        protected void updateItem(Frame f, boolean empty) {
            super.updateItem(f, empty);
            setText(null);
            if (empty || f == null) {
                setGraphic(null);
                return;
            }
            String file = f.source().substring(f.source().lastIndexOf('/') + 1);
            Label place = Ui.label(file.isEmpty() ? "" : file + ":" + f.line(), "muted");
            place.setMinWidth(USE_PREF_SIZE);
            Label name = Ui.label(f.name());
            name.setMinWidth(0);
            setGraphic(new HBox(10, name, place));
            setPrefWidth(0);
        }
    }

    private static final class VariableCell extends TreeCell<Variable> {
        @Override
        protected void updateItem(Variable v, boolean empty) {
            super.updateItem(v, empty);
            setText(null);
            if (empty || v == null) {
                setGraphic(null);
                return;
            }
            Label value = Ui.label(Texts.shorten(v.value(), 200), v.value().startsWith("\"") ? "debug-string" : "debug-value");
            setGraphic(new HBox(8, Ui.label(v.name(), "debug-name"), value, Ui.label(v.type(), "muted", "small")));
        }
    }
}
