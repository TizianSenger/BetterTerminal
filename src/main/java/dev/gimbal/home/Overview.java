package dev.gimbal.home;

import dev.gimbal.core.Async;
import dev.gimbal.core.PathUtil;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.git.GitService;
import dev.gimbal.git.GitStatus;
import dev.gimbal.terminal.ShellProfile;
import dev.gimbal.ui.Spaces;
import dev.gimbal.ui.Ui;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Oberer Teil der Startseite: die Projekte, an denen man zuletzt gearbeitet hat, und die letzten Dateien. Ein Klick
 * bringt einen in den Space des Projekts.
 */
final class Overview extends VBox {
    private static final int MAX_PROJECTS = 7;
    private static final int MAX_FILES = 8;
    /** Darunter stehen die Dateien unter den Projekten statt daneben. */
    private static final double TWO_COLUMNS = 800;

    /** @param status null, wenn der Ordner kein Repository ist oder git nicht antwortet */
    record Project(Path root, GitStatus status, long lastVisit) {}

    private final AppContext app;
    private final VBox projects = new VBox(2);
    private final VBox files = new VBox(1);
    private final VBox projectsColumn;
    private final VBox filesColumn;
    private final Timeline refresh = new Timeline(new KeyFrame(Duration.seconds(30), e -> load()));
    private final ChangeListener<Object> themeListener;
    private List<Project> known = List.of();
    private boolean loaded;

    Overview(AppContext app) {
        super(14);
        this.app = app;
        themeListener = (o, a, b) -> show(known);
        getStyleClass().add("overview");
        projectsColumn = new VBox(8, Ui.label("Projects", "overview-title"), projects, starters());
        filesColumn = new VBox(8, Ui.label("Recent files", "overview-title"), files);
        // Der Text der Zeilen steht auf einer Linie mit den Ueberschriften, nur die Flaeche unter der Maus ragt heraus
        setMargin(projects, new Insets(0, 0, 0, -11));
        setMargin(files, new Insets(0, 0, 0, -9));
        projectsColumn.setMinWidth(0);
        filesColumn.setMinWidth(0);
        arrange(false);
        widthProperty().addListener((o, a, b) -> {
            boolean wide = b.doubleValue() >= TWO_COLUMNS;
            if (wide != a.doubleValue() >= TWO_COLUMNS) arrange(wide);
        });
        refresh.setCycleCount(Animation.INDEFINITE);
        // Nur arbeiten, solange die Seite zu sehen ist
        sceneProperty().addListener((o, a, scene) -> {
            if (scene == null) {
                refresh.stop();
                app.themes.currentProperty().removeListener(themeListener);
            } else {
                app.themes.currentProperty().addListener(themeListener);
                load();
                refresh.play();
            }
        });
    }

    private void arrange(boolean wide) {
        Pane box;
        if (wide) {
            box = new HBox(36, projectsColumn, filesColumn);
            HBox.setHgrow(projectsColumn, Priority.ALWAYS);
            filesColumn.setPrefWidth(300);
            filesColumn.setMaxWidth(300);
        } else {
            filesColumn.setPrefWidth(USE_COMPUTED_SIZE);
            filesColumn.setMaxWidth(Double.MAX_VALUE);
            box = new VBox(20, projectsColumn, filesColumn);
        }
        getChildren().setAll(box);
    }

    /** Neues Terminal je Shell und ein Ordner nach Wahl. */
    private Node starters() {
        FlowPane row = new FlowPane(6, 6);
        row.getStyleClass().add("overview-starters");
        for (ShellProfile p : app.shells.all()) {
            row.getChildren().add(Ui.button(p.name(), "fth-plus", () -> app.workspace().openTerminal(p, null), "flat", "starter"));
        }
        row.getChildren().add(Ui.button("Open folder …", "fth-folder", () -> app.commands.run("palette.folders"), "flat", "starter"));
        return row;
    }

    private void load() {
        Async.run(this::findProjects, this::show);
        Async.run(() -> app.recentFiles.latest(MAX_FILES), this::showFiles);
    }

    private List<Project> findProjects() {
        Set<Path> roots = new LinkedHashSet<>();
        for (Path dir : app.history.latest(80)) roots.add(Spaces.rootOf(dir));
        for (Path file : app.recentFiles.latest(40)) roots.add(Spaces.rootOf(file.getParent()));
        roots.remove(Spaces.HOME);
        List<Project> found = new ArrayList<>();
        roots.stream().map(r -> new Project(r, null, Math.max(app.history.lastVisit(r), app.recentFiles.lastVisit(r))))
                .sorted(Comparator.comparingLong(Project::lastVisit).reversed()).limit(MAX_PROJECTS)
                .forEach(p -> found.add(new Project(p.root, status(p.root), p.lastVisit)));
        return found;
    }

    private static GitStatus status(Path root) {
        if (!Files.exists(root.resolve(".git"))) return null;
        try {
            return GitService.status(root);
        } catch (IOException e) {
            return null; // z. B. fremder Besitzer: dann eben ohne Stand
        }
    }

    private void show(List<Project> found) {
        if (loaded && found.equals(known) && !projects.getChildren().isEmpty()
                && projects.getProperties().get("dark") instanceof Boolean dark && dark == app.themes.current().dark()) return;
        known = found;
        loaded = true;
        projects.getProperties().put("dark", app.themes.current().dark());
        projects.getChildren().setAll(found.stream().map(this::row).toList());
        if (found.isEmpty()) {
            projects.getChildren().add(Ui.label("Nothing here yet. Open a folder with a Git repository or a project file "
                    + "such as pom.xml or package.json, and Gimbal keeps it here for you.", "muted", "wrap"));
        }
    }

    private Node row(Project p) {
        String name = Spaces.name(p.root);
        String color = app.projectColors.of(p.root, app.themes.current().dark());
        Label initials = new Label(Spaces.initials(name));
        initials.getStyleClass().add("space-initials");
        initials.setStyle("-fx-text-fill: " + color + ";");
        StackPane badge = new StackPane(initials);
        badge.getStyleClass().add("space-tile");
        boolean open = app.workspace().isProjectOpen(p.root);
        badge.setStyle("-fx-background-color: " + color + "24;" + (open ? "-fx-border-color: " + color + ";" : ""));

        Label title = Ui.label(name, "project-name");
        Label path = Ui.label(p.root.toString(), "muted", "small");
        VBox text = new VBox(1, title, path);
        text.setAlignment(Pos.CENTER_LEFT);
        for (Label l : new Label[]{title, path}) l.setMinWidth(0);
        text.setMinWidth(60);
        HBox box = new HBox(12, badge, text, Ui.spacer());
        box.setAlignment(Pos.CENTER_LEFT);
        if (p.status != null) {
            box.getChildren().addAll(Widgets.openWork(p.status));
            Label branch = Ui.label(p.status.branch(), "muted", "project-branch");
            branch.setGraphic(Ui.icon("fth-git-branch"));
            box.getChildren().add(branch);
        }
        Label when = Ui.label(p.lastVisit == 0 ? "" : GitService.ago(p.lastVisit / 1000, System.currentTimeMillis() / 1000),
                "muted", "small", "project-when");
        box.getChildren().add(when);
        box.getChildren().stream().skip(3).forEach(n -> ((Label) n).setMinWidth(USE_PREF_SIZE));

        Button b = Widgets.rowButton(box, "Project " + name, 20, () -> app.workspace().openProject(p.root));
        b.getStyleClass().add("project-row");
        b.setTooltip(Ui.tooltip(open ? "Switch to this project" : "Open a terminal in this project"));
        return b;
    }

    private void showFiles(List<Path> latest) {
        files.getChildren().setAll(latest.stream().map(f -> {
            Button b = Widgets.row(Texts.name(f), projectOf(f), () -> app.workspace().openFile(f));
            b.setTooltip(Ui.tooltip(f.toString()));
            return b;
        }).toList());
        if (latest.isEmpty()) files.getChildren().add(Ui.label("Files you open show up here.", "muted", "wrap"));
    }

    private String projectOf(Path file) {
        for (Project p : known) {
            if (file.startsWith(p.root)) return Spaces.name(p.root);
        }
        return PathUtil.parentName(file);
    }
}
