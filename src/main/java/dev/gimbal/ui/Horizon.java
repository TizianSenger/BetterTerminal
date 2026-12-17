package dev.gimbal.ui;

import dev.gimbal.ext.AppContext;
import dev.gimbal.git.GitStatus;
import javafx.geometry.Pos;
import dev.gimbal.run.RunBar;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;

import java.nio.file.Path;

/**
 * Die Leiste am unteren Fensterrand: wo man ist (Ordner oder Datei), auf welchem Branch, welches Projekt mit
 * Starten/Bauen/Testen, und rechts die Angaben des aktiven Tabs, etwa Zeile und Spalte im Editor.
 * Der Name: Ein Gimbal haelt den Horizont gerade, diese Leiste die Orientierung.
 */
final class Horizon extends StackPane {
    private final HBox bar = new HBox(4);
    private final Button handle;
    private final AppContext app;
    private final Button place = new Button();
    private final Button branch = new Button();
    private final StackPane tabStatus = new StackPane();

    /** Ab dieser Breite ist neben Ort und Editor-Angaben Platz fuer beschriftete Knoepfe. */
    private static final double LABELS = 900;

    Horizon(AppContext app, RunBar runControls) {
        this.app = app;
        bar.getStyleClass().add("horizon");
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setMinWidth(0);
        setMinWidth(0);
        handle = Ui.iconButton("fth-chevron-up", "Show the bottom bar", this::toggle);
        handle.getStyleClass().add("horizon-handle");
        handle.setMaxWidth(Double.MAX_VALUE);
        Button hide = Ui.iconButton("fth-chevron-down", "Hide this bar", this::toggle);
        hide.getStyleClass().add("horizon-hide");
        place.getStyleClass().addAll("flat", "horizon-item", "horizon-place");
        place.setMnemonicParsing(false);
        place.setMinWidth(0);
        place.setOnAction(e -> app.commands.run("palette.folders"));
        branch.getStyleClass().addAll("flat", "horizon-item", "horizon-branch");
        branch.setGraphic(Ui.icon("fth-git-branch"));
        branch.setMnemonicParsing(false);
        branch.setMinWidth(USE_PREF_SIZE);
        branch.setOnAction(e -> app.commands.run("git.panel"));
        tabStatus.setAlignment(Pos.CENTER_RIGHT);
        tabStatus.setMinWidth(0);
        widthProperty().addListener((o, a, b) -> runControls.showLabels(b.doubleValue() >= LABELS));
        bar.getChildren().addAll(place, branch, runControls, Ui.spacer(), tabStatus, hide);
        getChildren().addAll(bar, handle);
        app.settings.onChange(s -> showBar(s.window.bottomBar));
        showBar(app.prefs().window.bottomBar);
        app.git.statusProperty().addListener((o, a, s) -> showBranch(s));
        showBranch(app.git.status());
    }

    private void toggle() {
        app.commands.run("view.bottomBar");
    }

    /** Ausgeblendet bleibt ein schmaler Streifen, mit dem man sie zurueckholt. */
    private void showBar(boolean on) {
        bar.setVisible(on);
        bar.setManaged(on);
        handle.setVisible(!on);
        handle.setManaged(!on);
    }

    /** Zeigt Ort und Statusangaben des aktiven Tabs. */
    void show(GimbalTab tab, Path directory) {
        Path where = tab instanceof FileTab f ? f.file() : directory;
        place.setGraphic(Ui.icon(tab instanceof FileTab ? "fth-file" : "fth-folder"));
        place.setText(where == null ? "" : shorten(where, root()));
        place.setTooltip(Ui.tooltip(where == null ? "" : where + "\nClick to go to another folder"));
        Node status = tab == null ? null : tab.statusBar();
        if (status == null) tabStatus.getChildren().clear();
        else tabStatus.getChildren().setAll(status);
    }

    private Path root() {
        GitStatus s = app.git.status();
        return s == null ? null : s.root();
    }

    private void showBranch(GitStatus s) {
        boolean repo = s != null;
        branch.setVisible(repo);
        branch.setManaged(repo);
        if (!repo) return;
        StringBuilder text = new StringBuilder(s.branch());
        if (s.localCommits() > 0) text.append("  ↑").append(s.localCommits());
        if (s.incomingCommits() > 0) text.append("  ↓").append(s.incomingCommits());
        branch.setText(text.toString());
        branch.setTooltip(Ui.tooltip("Branch of " + s.root() + "\nClick for changes, commits and branches"));
    }

    /** Innerhalb des Repositorys ab dessen Ordner, sonst die letzten drei Teile des Pfads. */
    static String shorten(Path p, Path root) {
        if (root != null && p.startsWith(root)) {
            Path name = root.getFileName();
            Path rel = root.relativize(p);
            String head = name == null ? root.toString() : name.toString();
            return rel.toString().isEmpty() ? head : head + " › " + rel.toString().replace('\\', '/').replace("/", " › ");
        }
        int n = p.getNameCount();
        if (n <= 3) return p.toString();
        return "… › " + p.subpath(n - 3, n).toString().replace('\\', '/').replace("/", " › ");
    }
}
