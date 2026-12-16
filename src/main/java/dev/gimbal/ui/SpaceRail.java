package dev.gimbal.ui;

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
 * Projekts, einen Punkt, wenn dort ein Befehl laeuft, und einen Ring, wenn Ungespeichertes darin liegt.
 */
final class SpaceRail extends VBox {
    /** Was die Kachel ueber ihren Space verraet. */
    record State(int tabs, boolean running, boolean unsaved) {}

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
        if (s.running()) {
            Circle dot = new Circle(3.5);
            dot.getStyleClass().add("space-running");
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
        row.getStyleClass().add("space-row");
        String tip = home ? "Home: everything outside a project" : Spaces.name(space) + "\n" + space;
        javafx.scene.control.Tooltip.install(row, Ui.tooltip(tip + "\n" + s.tabs() + (s.tabs() == 1 ? " tab" : " tabs")
                + (s.running() ? " · a command is running" : "") + (s.unsaved() ? " · unsaved changes" : "")));
        row.setAccessibleText(Spaces.name(space));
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
