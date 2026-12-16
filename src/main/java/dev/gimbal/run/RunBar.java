package dev.gimbal.run;

import dev.gimbal.ext.AppContext;
import dev.gimbal.run.ProjectDetector.Project;
import dev.gimbal.run.ProjectTask.Kind;
import dev.gimbal.ui.PaletteItem;
import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.HBox;

/** Kleine Leiste rechts oben: Projekt, Starten, Bauen, Testen, Stoppen. Unsichtbar, wenn kein Projekt erkannt ist. */
public final class RunBar extends HBox {
    private final AppContext app;
    private final Runner runner;
    private final Button project = new Button();
    private final Button run;
    private final Button build;
    private final Button test;
    private final Button stop;

    public RunBar(AppContext app, Runner runner) {
        super(2);
        this.app = app;
        this.runner = runner;
        getStyleClass().add("run-bar");
        setAlignment(Pos.CENTER);
        setMinWidth(USE_PREF_SIZE);
        project.getStyleClass().addAll("flat", "run-project");
        project.setGraphic(Ui.icon("fth-box"));
        project.setMnemonicParsing(false);
        project.setOnAction(e -> menu());
        run = Ui.iconButton("fth-play", "", () -> runner.run(Kind.RUN));
        build = Ui.iconButton("fth-package", "", () -> runner.run(Kind.BUILD));
        test = Ui.iconButton("fth-check-circle", "", () -> runner.run(Kind.TEST));
        stop = Ui.iconButton("fth-square", "", runner::stop);
        stop.getStyleClass().add("run-stop");
        stop.disableProperty().bind(runner.runningProperty().not());
        getChildren().addAll(project, run, build, test, stop);

        runner.projectProperty().addListener((o, a, p) -> show(p));
        app.settings.onChange(s -> tips());
        show(runner.projectProperty().get());
        tips();
    }

    private void show(Project p) {
        setVisible(p != null);
        setManaged(p != null);
        if (p == null) return;
        project.setText(p.name());
        project.setTooltip(Ui.tooltip(p.type() + " project in " + p.root()));
        run.setDisable(p.first(Kind.RUN).isEmpty());
        build.setDisable(p.first(Kind.BUILD).isEmpty());
        test.setDisable(p.first(Kind.TEST).isEmpty());
    }

    private void tips() {
        tip(run, "Run", "run.run");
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
        if (p == null) return;
        ContextMenu menu = new ContextMenu();
        runner.lastTask().ifPresent(t -> {
            menu.getItems().add(Ui.menuItem("Again: " + t.display(), "fth-rotate-ccw", runner::again));
            menu.getItems().add(new SeparatorMenuItem());
        });
        for (PaletteItem i : runner.items(p)) {
            MenuItem m = Ui.menuItem(i.title() + "   " + i.subtitle().replaceFirst("  ·  .*$", ""), i.icon(), i.action());
            menu.getItems().add(m);
        }
        menu.show(project, Side.BOTTOM, 0, 4);
    }
}
