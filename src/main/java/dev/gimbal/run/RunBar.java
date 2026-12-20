package dev.gimbal.run;

import dev.gimbal.ext.AppContext;
import dev.gimbal.run.ProjectDetector.Project;
import dev.gimbal.run.ProjectTask.Kind;
import dev.gimbal.run.Runner.FileRun;
import dev.gimbal.ui.PaletteItem;
import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.HBox;

/**
 * Kleine Leiste rechts oben: Projekt, Starten, Bauen, Testen, Stoppen. Ohne Projekt steht dort die offene Datei,
 * wenn sie sich starten laesst; sonst ist die Leiste unsichtbar.
 */
public final class RunBar extends HBox {
    private final AppContext app;
    private final Runner runner;
    private final Button project = new Button();
    private final Button run;
    private final Button build;
    private final Button test;
    private final Button stop;
    private final Button debug;

    public RunBar(AppContext app, Runner runner) {
        super(2);
        this.app = app;
        this.runner = runner;
        getStyleClass().add("run-bar");
        setAlignment(Pos.CENTER);
        setMinWidth(USE_PREF_SIZE);
        project.getStyleClass().addAll("flat", "run-project");
        project.setMnemonicParsing(false);
        project.setOnAction(e -> menu());
        run = Ui.iconButton("fth-play", "", () -> runner.run(Kind.RUN));
        run.getStyleClass().add("run-start");
        build = Ui.iconButton("fth-package", "", () -> runner.run(Kind.BUILD));
        test = Ui.iconButton("fth-check-circle", "", () -> runner.run(Kind.TEST));
        debug = Ui.iconButton("fth-crosshair", "", () -> app.commands.run("debug.start"));
        stop = Ui.iconButton("fth-square", "", runner::stop);
        stop.getStyleClass().add("run-stop");
        stop.disableProperty().bind(runner.runningProperty().not());
        getChildren().addAll(project, run, debug, build, test, stop);

        runner.projectProperty().addListener((o, a, p) -> update());
        runner.fileProperty().addListener((o, a, f) -> update());
        app.settings.onChange(s -> update());
        update();
    }

    /** Mit genug Platz stehen Worte neben den Symbolen. */
    public void showLabels(boolean on) {
        run.setText(on ? "Run" : "");
        build.setText(on ? "Build" : "");
        test.setText(on ? "Test" : "");
        debug.setText(on ? "Debug" : "");
    }

    private void update() {
        Project p = runner.projectProperty().get();
        FileRun f = runner.fileProperty().get();
        boolean show = p != null || f != null;
        setVisible(show);
        setManaged(show);
        if (!show) return;
        boolean projectRun = p != null && p.first(Kind.RUN).isPresent();
        if (p != null) {
            project.setText(p.type()); // der Ort steht schon links daneben
            project.setGraphic(Ui.icon("fth-box"));
            project.setTooltip(Ui.tooltip(p.type() + " project “" + p.name() + "” in " + p.root() + ". Click for all tasks."));
        } else {
            project.setText(f.name());
            project.setGraphic(Ui.icon("fth-file"));
            project.setTooltip(Ui.tooltip("No project here, so the buttons work on the open file."));
        }
        for (Button b : new Button[]{build, test, stop}) {
            b.setVisible(p != null);
            b.setManaged(p != null);
        }
        // Java-Projekte als Ganzes, sonst die offene Datei (Python, JavaScript, TypeScript, Go)
        boolean debuggable = p != null && (p.type().startsWith("Maven") || p.type().startsWith("Gradle")) || f != null && app.debug.handles(f.file());
        debug.setVisible(debuggable);
        debug.setManaged(debuggable);
        tip(debug, f != null && app.debug.handles(f.file()) && !f.name().endsWith(".java") ? "Debug " + f.name() : "Debug program", "debug.start");
        run.setDisable(!projectRun && f == null);
        build.setDisable(p == null || p.first(Kind.BUILD).isEmpty());
        test.setDisable(p == null || p.first(Kind.TEST).isEmpty());
        String what = projectRun ? p.first(Kind.RUN).orElseThrow().display() : f != null ? f.name() : "";
        tip(run, "Run " + what, "run.run");
        tip(build, "Build", "run.build");
        tip(test, "Test", "run.test");
        tip(stop, "Stop", "run.stop");
    }

    private void tip(Button b, String text, String command) {
        String keys = app.commands.displayShortcut(command);
        b.setTooltip(Ui.tooltip(keys.isEmpty() ? text : text + " (" + keys + ")"));
    }

    private void menu() {
        Project p = runner.projectProperty().get();
        FileRun f = runner.fileProperty().get();
        ContextMenu menu = new ContextMenu();
        if (f != null) {
            String keys = app.commands.displayShortcut("file.run");
            menu.getItems().add(Ui.menuItem("Run " + f.name() + (keys.isEmpty() ? "" : "   " + keys), "fth-play", f.action()));
        }
        if (p != null) dev.gimbal.core.ProjectGroups.containing(p.root()).filter(g -> g.folders().size() > 1).ifPresent(g -> {
            String keys = app.commands.displayShortcut("group.runAll");
            menu.getItems().add(Ui.menuItem("Run all of " + g.name() + (keys.isEmpty() ? "" : "   " + keys), "fth-layers", () -> runner.runAll(g)));
        });
        if (p != null) {
            runner.lastTask().ifPresent(t -> menu.getItems().add(Ui.menuItem("Again: " + t.display(), "fth-rotate-ccw", runner::again)));
            if (!menu.getItems().isEmpty()) menu.getItems().add(new SeparatorMenuItem());
            for (PaletteItem i : runner.items(p)) {
                MenuItem m = Ui.menuItem(i.title() + "   " + i.subtitle().replaceFirst("  ·  .*$", ""), i.icon(), i.action());
                menu.getItems().add(m);
            }
        }
        if (!menu.getItems().isEmpty()) menu.show(project, Side.BOTTOM, 0, 4);
    }
}
