package dev.gimbal.home;

import dev.gimbal.core.Async;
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
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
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

/** Die Projekte, an denen man zuletzt gearbeitet hat. Ein Klick bringt einen in den Space des Projekts. */
final class ProjectsWidget extends VBox {
    private static final int MAX_PROJECTS = 8;
    /** Darunter ist neben dem Namen kein Platz fuer den letzten Besuch. */
    private static final double ROOM_FOR_TIME = 440;
    /** Darunter auch nicht fuer Branch und Aenderungen. */
    private static final double ROOM_FOR_GIT = 340;

    /** @param status null, wenn der Ordner kein Repository ist oder git nicht antwortet */
    record Project(Path root, GitStatus status, long lastVisit) {}

    private final AppContext app;
    private final VBox projects = new VBox(1);
    private final Timeline refresh = new Timeline(new KeyFrame(Duration.seconds(30), e -> load()));
    private final ChangeListener<Object> themeListener;
    private List<Project> known = List.of();
    private boolean loaded;

    ProjectsWidget(AppContext app) {
        super(6);
        this.app = app;
        themeListener = (o, a, b) -> show(known);
        getStyleClass().addAll("widget-body", "projects");
        ScrollPane scroll = new ScrollPane(projects);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        setVgrow(scroll, Priority.ALWAYS);
        // Der Text der Zeilen steht auf einer Linie mit der Ueberschrift, nur die Flaeche unter der Maus ragt heraus
        setMargin(scroll, new Insets(0, -6, 0, -8));
        getChildren().addAll(Ui.label("Projects", "widget-title"), scroll, starters());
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

    /** Neues Terminal je Shell und ein Ordner nach Wahl. */
    private Node starters() {
        FlowPane row = new FlowPane(6, 6);
        row.getStyleClass().add("starters");
        for (ShellProfile p : app.shells.all()) {
            row.getChildren().add(Ui.button(p.name(), "fth-plus", () -> app.workspace().openTerminal(p, null), "flat", "starter"));
        }
        row.getChildren().add(Ui.button("Open folder …", "fth-folder", () -> app.commands.run("palette.folders"), "flat", "starter"));
        return row;
    }

    private void load() {
        Async.run(this::findProjects, this::show);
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

    /** Zeigt eine Angabe nur, wenn das Widget breit genug ist. */
    private Label onlyFrom(double width, Label l) {
        l.visibleProperty().bind(widthProperty().greaterThan(width));
        l.managedProperty().bind(l.visibleProperty());
        return l;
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
            Widgets.openWork(p.status).forEach(l -> box.getChildren().add(onlyFrom(ROOM_FOR_GIT, l)));
            Label branch = Ui.label(p.status.branch(), "muted", "project-branch");
            branch.setGraphic(Ui.icon("fth-git-branch"));
            box.getChildren().add(onlyFrom(ROOM_FOR_GIT, branch));
        }
        Label when = Ui.label(p.lastVisit == 0 ? "" : GitService.ago(p.lastVisit / 1000, System.currentTimeMillis() / 1000),
                "muted", "small", "project-when");
        box.getChildren().add(onlyFrom(ROOM_FOR_TIME, when));
        box.getChildren().stream().skip(3).forEach(n -> ((Label) n).setMinWidth(USE_PREF_SIZE));

        Button b = Widgets.rowButton(box, "Project " + name, 20, () -> app.workspace().openProject(p.root));
        b.getStyleClass().add("project-row");
        b.setTooltip(Ui.tooltip(open ? "Switch to this project" : "Open a terminal in this project"));
        return b;
    }
}
