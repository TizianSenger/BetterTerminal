package dev.gimbal.ui;

import dev.gimbal.core.Texts;
import dev.gimbal.git.GitStatus;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Die Leiste ganz links: oben eine Kachel je Space (Projekt), unten Werkzeuge. Die Kachel zeigt Kuerzel und Farbe des
 * Projekts, darunter den Branch. Punkte sagen, ob dort ein Befehl laeuft, der letzte Lauf fehlschlug oder Ungespeichertes
 * liegt.
 */
final class SpaceRail extends VBox {
    /** Was die Kachel ueber ihren Space verraet. */
    /**
     * @param git    null = kein Repository oder noch nicht bekannt
     * @param failed Befehl des letzten Laufs, wenn er fehlschlug; sonst leer
     */
    record State(int tabs, boolean running, boolean unsaved, GitStatus git, String failed, List<GitStatus> repos) {
        State(int tabs, boolean running, boolean unsaved, GitStatus git, String failed) {
            this(tabs, running, unsaved, git, failed, List.of());
        }
    }

    private final VBox tiles = new VBox(6);
    private final Consumer<Path> onSelect;
    private final Function<Path, ContextMenu> menu;

    SpaceRail(Consumer<Path> onSelect, Function<Path, ContextMenu> menu, Node... tools) {
        super(4);
        this.onSelect = onSelect;
        this.menu = menu;
        getStyleClass().addAll("rail", "space-rail");
        setAlignment(Pos.TOP_CENTER);
        tiles.setAlignment(Pos.TOP_CENTER);
        Region gap = new Region();
        setVgrow(gap, javafx.scene.layout.Priority.ALWAYS);
        getChildren().addAll(tiles, gap);
        getChildren().addAll(tools);
    }

    void show(List<Path> spaces, Path active, Function<Path, String> color, Function<Path, State> state) {
        tiles.getChildren().clear();
        for (Path space : spaces) {
            String c = Spaces.HOME.equals(space) ? "" : color.apply(space);
            tiles.getChildren().add(tile(space, space.equals(active), c, state.apply(space)));
        }
    }

    /** Von "feature/login" zaehlt der letzte Teil, fuer mehr ist unter der Kachel kein Platz. */
    static String shortBranch(String branch) {
        return branch.substring(branch.lastIndexOf('/') + 1);
    }

    /** Etwa "Branch main · 3 changes · 1 to push". */
    static String describe(GitStatus s) {
        StringBuilder text = new StringBuilder("Branch ").append(s.branch());
        if (!s.operation().isEmpty()) text.append(" · ").append(s.operation()).append(" in progress");
        if (!s.conflicts().isEmpty()) text.append(" · ").append(Texts.count(s.conflicts().size(), "conflict", "conflicts"));
        text.append(" · ").append(s.changes().isEmpty() ? "clean" : Texts.count(s.changes().size(), "change", "changes"));
        if (s.localCommits() > 0) text.append(" · ").append(s.localCommits()).append(" to push");
        if (s.incomingCommits() > 0) text.append(" · ").append(s.incomingCommits()).append(" to pull");
        return text.toString();
    }

    /** Unter der Kachel einer Gruppe: der gemeinsame Branch, sonst wie viele Repositorys es sind. */
    static String groupLabel(List<GitStatus> repos) {
        String first = repos.get(0).branch();
        return repos.stream().allMatch(r -> r.branch().equals(first)) ? shortBranch(first) : repos.size() + " repos";
    }

    /** Je Repository eine Zeile, etwa "frontend: Branch main · clean". */
    static String describeAll(List<GitStatus> repos) {
        StringBuilder text = new StringBuilder();
        for (GitStatus r : repos) {
            if (!text.isEmpty()) text.append("\n");
            text.append(Texts.name(r.root())).append(": ").append(describe(r));
        }
        return text.toString();
    }

    private Node tile(Path space, boolean active, String color, State s) {
        boolean home = Spaces.HOME.equals(space);
        Node face;
        if (home) {
            face = Ui.icon("fth-home", "space-home-icon");
        } else {
            Label initials = new Label(Spaces.initials(Spaces.name(space)));
            initials.getStyleClass().add("space-initials");
            initials.setStyle("-fx-text-fill: " + color + ";");
            face = initials;
        }
        StackPane box = new StackPane(face);
        box.getStyleClass().add("space-tile");
        if (!home) box.setStyle("-fx-background-color: " + color + "24;");
        if (active) {
            box.getStyleClass().add("active");
            box.setStyle(box.getStyle() + "-fx-border-color: " + (home ? "-gimbal-accent" : color) + ";");
        }
        if (s.running() || !s.failed().isEmpty()) {
            Circle dot = new Circle(3.5);
            dot.getStyleClass().add(s.running() ? "space-running" : "space-failed");
            StackPane.setAlignment(dot, Pos.TOP_RIGHT);
            box.getChildren().add(dot);
        }
        if (s.unsaved()) {
            Circle ring = new Circle(3.5);
            ring.getStyleClass().add("space-unsaved");
            StackPane.setAlignment(ring, Pos.BOTTOM_RIGHT);
            box.getChildren().add(ring);
        }
        Region marker = new Region();
        marker.getStyleClass().add("space-marker");
        marker.setVisible(active);
        StackPane row = new StackPane(box, marker);
        StackPane.setAlignment(marker, Pos.CENTER_LEFT);
        if (s.git() != null) {
            boolean group = s.repos().size() > 1;
            Label branch = Ui.label(group ? groupLabel(s.repos()) : shortBranch(s.git().branch()), "space-branch");
            branch.setEllipsisString("…");
            StackPane.setAlignment(box, Pos.TOP_CENTER);
            StackPane.setAlignment(branch, Pos.BOTTOM_CENTER);
            StackPane.setAlignment(marker, Pos.TOP_LEFT);
            StackPane.setMargin(marker, new Insets(7, 0, 0, 0));
            row.getChildren().add(branch);
            row.getStyleClass().add("with-branch");
        }
        row.getStyleClass().add("space-row");
        String tip = home ? "Home: everything outside a project" : Spaces.name(space) + "\n" + space;
        javafx.scene.control.Tooltip.install(row, Ui.tooltip(tip + "\n" + s.tabs() + (s.tabs() == 1 ? " tab" : " tabs")
                + (s.running() ? " · a command is running" : "") + (s.unsaved() ? " · unsaved changes" : "")
                + (s.git() == null ? "" : "\n" + (s.repos().size() > 1 ? describeAll(s.repos()) : describe(s.git())))
                + (s.failed().isEmpty() ? "" : "\nLast run failed: " + Texts.shorten(s.failed(), 60))));
        row.setAccessibleText(Spaces.name(space) + (s.failed().isEmpty() ? "" : ", last run failed"));
        row.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY) onSelect.accept(space);
        });
        row.setOnContextMenuRequested(e -> {
            ContextMenu m = menu.apply(space);
            if (m != null) m.show(row, e.getScreenX(), e.getScreenY());
        });
        return row;
    }
}
